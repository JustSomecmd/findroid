package dev.jdtech.jellyfin.film.presentation.jrwi

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.film.presentation.tube.loadNextPage
import dev.jdtech.jellyfin.held.HeldElsewhere
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiApiException
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiDownloader
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPdfSource
import dev.jdtech.jellyfin.jrwi.JrwiPhoneLibrary
import dev.jdtech.jellyfin.jrwi.JrwiPostFile
import dev.jdtech.jellyfin.jrwi.JrwiPreview
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptTimes
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class JrwiItemState(
    val item: JrwiItem? = null,
    val error: String? = null,
    /**
     * Where the episode was left, in the video's timeline and in the audio's. The archiver keeps
     * one record for both and gives it in either.
     */
    val videoPosition: Double = 0.0,
    val audioPosition: Double = 0.0,
    val finished: Boolean = false,
    /** Jellyfin's copy of the video, once looked up. */
    val episodeId: java.util.UUID? = null,
    val lookingUp: Boolean = false,
    /** The audio is picked, rather than the video. */
    val playsAudio: Boolean = false,
    /** What the picked version's post says for itself. */
    val content: JrwiItemContent = JrwiItemContent(),
    /** The archiver can't be reached, so this is the copy kept with the audio's download. */
    val offline: Boolean = false,
    /** Jellyfin's episode of the archived video, for downloading it, once looked up. */
    val jellyfinEpisode: FindroidEpisode? = null,
    /**
     * The show the episode is from, for its link; without a connection only its name, from the
     * audio's download, when there is one.
     */
    val show: JrwiShow? = null,
    /**
     * The other devices with a copy of either version, as the media coordinator knows (phase 6).
     */
    val heldElsewhere: List<CoordinatorHolder> = emptyList(),
) {
    /** Where a version of it was left, in its own timeline; null at its start or once finished. */
    fun placeIn(audio: Boolean): Double? =
        (if (audio) audioPosition else videoPosition).takeIf { !finished && it > 0 }
}

/** A line of a transcript and the [part] of it, by their places; see [JrwiFoundLine]. */
data class JrwiLinePlace(val line: Int, val part: Int?)

/**
 * One post's own text, pictures, files and comments. For an episode with both a video and an audio
 * version, each version's post has its own; otherwise it's the whole item.
 */
data class JrwiItemContent(
    val post: JrwiItem? = null,
    val error: String? = null,
    val comments: TaListState<JrwiComment> = TaListState(),
    /** False when the archiver can't be reached and they weren't kept with a download either. */
    val commentsKept: Boolean = true,
    /**
     * Every file the post carries, for the file inspector (archiver 0.9.0 and newer), or null
     * before they're in or from older archivers, which show the post's attachments and documents.
     */
    val files: List<JrwiPostFile>? = null,
)

/** What the item page asks the screen to do. */
sealed interface JrwiItemEvent {
    /**
     * [positionSeconds] is where the archive says the episode was left, in the video. [videoId] is
     * the TubeArchivist video of an episode on YouTube, which plays through TubeArchivist. With
     * [leftAtSeconds] it starts at a moment that was picked, and the way back to there is offered,
     * unless it's 0 for one that hadn't started.
     */
    data class PlayVideo(
        val episodeId: java.util.UUID,
        val fromStart: Boolean,
        val positionSeconds: Double?,
        val videoId: String? = null,
        val leftAtSeconds: Double? = null,
    ) : JrwiItemEvent

    data class PlayAudio(val postId: Long, val fromStart: Boolean) : JrwiItemEvent

    /** From a moment picked in the transcript. [leftAtSeconds] as with [PlayVideo]. */
    data class PlayAudioAt(
        val postId: Long,
        val startSeconds: Double,
        val leftAtSeconds: Double,
    ) : JrwiItemEvent

    data class Message(val message: JrwiMessage) : JrwiItemEvent
}

/**
 * One post: its text, pictures, files and comments, and its video and audio, which share one
 * position and one watched state.
 */
@HiltViewModel
class JrwiItemViewModel
@Inject
constructor(
    private val jrwiApi: JrwiApi,
    private val phone: JrwiPhoneLibrary,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val jrwiDownloader: JrwiDownloader,
    // Online or offline, as it is at the time
    private val repository: JellyfinRepository,
    // For an episode on YouTube, played through TubeArchivist's copy in Jellyfin
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val heldElsewhere: HeldElsewhere,
    private val transcripts: JrwiTranscripts,
) : ViewModel() {
    private val _state = MutableStateFlow(JrwiItemState())
    val state = _state.asStateFlow()

    private val _events = Channel<JrwiItemEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** The episode's audio on the phone or on its way there, or the post without either version. */
    val download: StateFlow<JrwiDownloadEntry?> =
        combine(
                _state.map { it.item?.id }.distinctUntilChanged(),
                jrwiDownloads.downloads,
                jrwiDownloads.progress,
            ) { itemId, downloads, progress ->
                downloads
                    .firstOrNull { it.itemId == itemId }
                    ?.let { JrwiDownloadEntry(it, progress[it.itemId]) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Each post's own content and comments, kept for switching back, by post ID
    private val contents = mutableMapOf<Long, MutableStateFlow<JrwiItemContent>>()
    private val commentLists = mutableMapOf<Long, MutableStateFlow<TaListState<JrwiComment>>>()
    private val postsLoading = mutableSetOf<Long>()
    private var contentJob: Job? = null

    private var postId: Long? = null

    // Set when the page was opened to watch the video, which plays once the position is in
    private var videoOnLoad = false

    // Set when Home's hero opened the page to carry on with the audio
    private var audioOnLoad = false

    // Set when a line found in the search opened the page, to play from it
    private var lineOnLoad: JrwiLinePlace? = null

    /**
     * Loads the item, or loads its position again when it's in already. With [startVideo], as from
     * the audio player, the video is picked and plays from where the episode was left. With
     * [startLine] the version [postId] is plays from that line of the transcript.
     */
    fun load(
        postId: Long,
        startVideo: Boolean = false,
        startAudio: Boolean = false,
        startLine: JrwiLinePlace? = null,
    ) {
        if (startVideo) videoOnLoad = true
        if (startAudio) audioOnLoad = true
        if (startLine != null) lineOnLoad = startLine
        if (this.postId != postId) {
            this.postId = postId
            _state.value = JrwiItemState()
            contents.clear()
            commentLists.clear()
        }
        viewModelScope.launch {
            try {
                val shown = _state.value
                // A saved copy is tried for the archiver again, in case it can be reached now
                val item = shown.item?.takeIf { !shown.offline } ?: loadItem(postId)
                val offline = _state.value.offline
                if (shown.item == null || shown.offline != offline) {
                    contents.clear()
                    commentLists.clear()
                    val audio =
                        if (shown.item == null) opensOnAudio(item, postId, offline)
                        else shown.playsAudio
                    _state.update { it.copy(item = item, error = null, playsAudio = audio) }
                }
                // Also tries again what didn't load before
                showContent(item, _state.value.playsAudio)
                loadShow(item)
                if (shown.item == null) loadHeldElsewhere(item)
                // A download from before the post's files were kept with it gets them now
                if (!_state.value.offline && jrwiDownloads.savedFiles(item.id) == null) {
                    jrwiDownloader.refresh(item.id)
                    // Also a video's download whose files couldn't be kept when it started
                    if (jrwiDownloads.videoKeepsFiles(item.id)) {
                        jrwiDownloader.keepFilesForVideo(item.id)
                    }
                }
                refreshProgress(item)
                if (videoOnLoad) {
                    videoOnLoad = false
                    if (!_state.value.offline || videoOnPhone(item)) playVideo()
                }
                if (audioOnLoad) {
                    audioOnLoad = false
                    if (item.audio != null) {
                        if (!_state.value.playsAudio) choose(audio = true)
                        playAudio()
                    }
                }
                lineOnLoad?.let { place ->
                    lineOnLoad = null
                    playLine(item, place)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.errorText()) }
            }
        }
    }

    /**
     * Whether the page opens on the audio: when it was opened with that version, as from Continue
     * watching or the audio player, or there's no video. Without a connection, the version that's
     * on the phone comes first, when only one is.
     */
    private fun opensOnAudio(item: JrwiItem, postId: Long, offline: Boolean): Boolean {
        if (!item.hasBoth) return item.audio != null
        val asked = !videoOnLoad && postId == item.audio?.postId
        val audioOnPhone = jrwiDownloads.get(item.id)?.done == true
        return if (offline && audioOnPhone != videoOnPhone(item)) audioOnPhone else asked
    }

    private fun videoOnPhone(item: JrwiItem): Boolean = jrwiDownloads.savedVideo(item.id) != null

    // The other devices with the episode, as the archive's item or TubeArchivist's copy
    private fun loadHeldElsewhere(item: JrwiItem) {
        viewModelScope.launch {
            val youtubeId = item.video?.let { it.youtubeId ?: it.handedOver?.youtubeId }
            val held = heldElsewhere.devices(youtubeId = youtubeId, jrwiItem = item.id)
            _state.update { it.copy(heldElsewhere = held) }
        }
    }

    private var showJob: Job? = null

    /** The show the episode is from, for the link to its page under the episode's title. */
    private fun loadShow(item: JrwiItem) {
        val shown = _state.value.show
        if (shown?.id == item.show && shown.itemCount > 0) return
        if (showJob?.isActive == true) return
        showJob = viewModelScope.launch {
            val show =
                try {
                    jrwiApi.getShow(item.show)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Without a connection, as it's kept with the download
                    phone.showOrNull(item.show)
                }
            if (show != null && _state.value.item?.id == item.id) {
                _state.update { it.copy(show = show) }
            }
        }
    }

    /** From the archiver, or the copy kept with a download when the archiver can't be reached. */
    private suspend fun loadItem(postId: Long): JrwiItem =
        try {
            jrwiApi.getItem(postId).also { _state.update { it.copy(offline = false) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (e is JrwiApiException) throw e
            val saved =
                jrwiDownloads.forPost(postId)?.let { jrwiDownloads.savedItem(it.itemId) }
                    ?: jrwiDownloads.savedVideo(postId)?.item
                    ?: throw e
            _state.update { it.copy(offline = true) }
            saved
        }

    private var episodeJob: Job? = null

    /**
     * Looks up Jellyfin's episode of the video, for its download, which goes through Jellyfin like
     * its other downloads: the archived video, or for one on YouTube only TubeArchivist's copy of
     * it, which is kept with the episode as a download made on TubeArchivist's side is.
     */
    private fun lookUpEpisode(item: JrwiItem) {
        val video = item.video ?: return
        if (_state.value.jellyfinEpisode != null || episodeJob?.isActive == true) return
        val youtubeId = video.youtubeId?.takeIf { video.isYoutube }
        episodeJob = viewModelScope.launch {
            val episodeId =
                (if (youtubeId != null) youtubeEpisodeId(item, youtubeId) else episodeIdOf(item))
                    ?: return@launch
            val episode =
                try {
                    repository.getEpisode(episodeId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            _state.update {
                // The episode ID stays the archived video's, which the player and progress use
                if (youtubeId != null) it.copy(jellyfinEpisode = episode)
                else it.copy(episodeId = episodeId, jellyfinEpisode = episode)
            }
            // A download made elsewhere, such as on the Jellyfin episode's page, gets it too
            if (episode?.isDownloaded() == true) keepVideoAs(item, episodeId, youtubeId, null)
        }
    }

    /**
     * Keeps the episode [item] with the download of Jellyfin's [episodeId]: the archived video, or
     * TubeArchivist's copy of the YouTube video [youtubeId], listed under the episode's show.
     */
    private fun keepVideoAs(
        item: JrwiItem,
        episodeId: UUID,
        youtubeId: String?,
        withFiles: Boolean?,
    ) {
        if (youtubeId == null) {
            jrwiDownloads.saveVideo(item, episodeId.toString(), withFiles)
        } else {
            jrwiDownloads.saveVideo(
                item = item,
                episodeId = episodeId.toString(),
                withFiles = withFiles,
                youtubeId = youtubeId,
                showName = _state.value.show?.takeIf { it.id == item.show }?.name,
            )
        }
    }

    /**
     * Jellyfin's copy of the video: as looked up before, from Jellyfin, or kept with a download.
     */
    private suspend fun episodeIdOf(item: JrwiItem): UUID? =
        _state.value.episodeId
            ?: jrwiProgress.episodeId(item)
            ?: jrwiDownloads
                .savedVideo(item.id)
                ?.takeIf { it.youtubeId == null }
                ?.episodeId
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    // Jellyfin's copy of the episode's TubeArchivist video, once looked up
    private var youtubeEpisode: Pair<String, UUID>? = null

    /**
     * Jellyfin's copy of TubeArchivist's video [youtubeId]: a download's, which also plays without
     * a connection, or else looked up by its title and channel, as its TubeArchivist page does.
     */
    private suspend fun youtubeEpisodeId(item: JrwiItem, youtubeId: String): UUID? {
        youtubeEpisode
            ?.takeIf { it.first == youtubeId }
            ?.let {
                return it.second
            }
        val downloaded =
            (taOfflineStore.load(youtubeId)?.itemId
                    ?: jrwiDownloads
                        .savedVideo(item.id)
                        ?.takeIf { it.youtubeId == youtubeId }
                        ?.episodeId)
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val episodeId =
            downloaded
                ?: try {
                    val video = taApi.getVideo(youtubeId)
                    taJellyfinLookup.findEpisodeId(
                        videoId = youtubeId,
                        title = video.title,
                        channelId = video.channel?.id,
                        channelName = video.channel?.name,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not find TubeArchivist video $youtubeId in Jellyfin")
                    null
                }
        if (episodeId != null) youtubeEpisode = youtubeId to episodeId
        return episodeId
    }

    /** Looks at the episode again, once its download has finished or been removed. */
    fun reloadEpisode() {
        val item = _state.value.item ?: return
        episodeJob?.cancel()
        _state.update { it.copy(jellyfinEpisode = null) }
        lookUpEpisode(item)
    }

    /**
     * What goes with an [action] on the video's download, which the app's downloader carries out:
     * the episode is kept with one that starts, with the post's files if asked, and goes with one
     * that's removed.
     */
    fun onVideoDownload(action: DownloaderAction, withFiles: Boolean? = null) {
        when (action) {
            is DownloaderAction.Download -> keepVideo(withFiles)
            is DownloaderAction.DeleteDownload,
            is DownloaderAction.CancelDownload -> forgetVideo()
            is DownloaderAction.PauseDownload,
            is DownloaderAction.ResumeDownload -> Unit
        }
    }

    /**
     * The video's download starts: the episode is kept with it, so the video's progress goes to the
     * archive and its page opens without a connection, and with [withFiles] the post's files too.
     * Null, as when a download is tried again, keeps what was asked for when it started.
     */
    private fun keepVideo(withFiles: Boolean?) {
        val state = _state.value
        val item = state.item ?: return
        val video = item.video ?: return
        val youtubeId = video.youtubeId?.takeIf { video.isYoutube }
        val episodeId =
            (if (youtubeId != null) {
                youtubeEpisode?.takeIf { it.first == youtubeId }?.second
                    ?: state.jellyfinEpisode?.id
            } else {
                state.episodeId
            }) ?: return
        keepVideoAs(item, episodeId, youtubeId, withFiles)
        // With its transcript too, to follow along without a connection
        if (jrwiDownloads.videoKeepsFiles(item.id) || item.transcript) {
            jrwiDownloader.keepFilesForVideo(item.id)
        }
    }

    /** The video's download is removed, and what was kept with it goes too. */
    private fun forgetVideo() {
        _state.value.item?.let { jrwiDownloader.forgetVideo(it.id) }
    }

    /**
     * Downloads the audio, to listen to without a connection, and the post's files if asked; or a
     * post without a video or audio, to read, whose files are part of it.
     */
    fun startDownload(withFiles: Boolean = true) {
        _state.value.item?.let { item ->
            // The show may not have loaded yet: the downloader then finds its name itself
            val showName = _state.value.show?.takeIf { it.id == item.show }?.name
            jrwiDownloader.download(item, withFiles, showName)
        }
    }

    /** Stops the audio's or the post's download, or takes it off the phone. */
    fun removeDownload() {
        _state.value.item?.let { jrwiDownloader.remove(it.id) }
    }

    /** Picks the video or the audio, and shows that version's own text and comments. */
    fun choose(audio: Boolean) {
        val item = _state.value.item ?: return
        if (_state.value.playsAudio == audio) return
        showContent(item, audio)
    }

    /** The post whose content shows: the picked version's, when there are both. */
    private fun contentPostId(item: JrwiItem, audio: Boolean): Long {
        if (!item.hasBoth) return item.id
        return (if (audio) item.audio?.postId else item.video?.postId) ?: item.id
    }

    private fun showContent(item: JrwiItem, audio: Boolean) {
        if (!audio) lookUpEpisode(item)
        val postId = contentPostId(item, audio)
        val content = contents.getOrPut(postId) { MutableStateFlow(JrwiItemContent()) }
        // In one go, so the page never shows one version's comments under the other's switch
        _state.update { it.copy(playsAudio = audio, content = content.value) }
        contentJob?.cancel()
        contentJob = viewModelScope.launch {
            content.collect { loaded -> _state.update { it.copy(content = loaded) } }
        }
        if (content.value.post == null) loadPost(item, postId, content)
        if (content.value.files == null) loadFiles(item, postId, content)
        if (content.value.comments.page == 0) loadMoreComments()
    }

    private val filesLoading = mutableSetOf<Long>()

    /**
     * The shown version's files, or all the item's with one version. Without a connection, those
     * kept with the audio's download, for all the item's versions.
     */
    private fun loadFiles(
        item: JrwiItem,
        postId: Long,
        content: MutableStateFlow<JrwiItemContent>,
    ) {
        if (_state.value.offline) {
            val saved = jrwiDownloads.savedFiles(item.id)?.takeIf { it.isNotEmpty() }
            content.update { it.copy(files = saved) }
            return
        }
        if (!filesLoading.add(postId)) return
        viewModelScope.launch {
            try {
                val files =
                    if (item.hasBoth) jrwiApi.getPostFiles(postId)
                    else jrwiApi.getItemFiles(item.id)
                content.update { it.copy(files = files) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Archivers older than 0.9.0 have no file lists
                Timber.d(e, "No files for post $postId")
            } finally {
                filesLoading.remove(postId)
            }
        }
    }

    /** What's inside a file: as kept with the download when there's one, or from the archiver. */
    suspend fun preview(file: JrwiPostFile): JrwiPreview {
        _state.value.item?.id?.let { itemId ->
            jrwiDownloads.savedPreview(itemId, file.path)?.let {
                return it
            }
        }
        val address = file.preview ?: throw IOException("This file has no preview")
        return jrwiApi.getPreview(address)
    }

    /**
     * The file on the phone, for drawing a PDF there: the copy kept with the download, or one
     * fetched now into the cache.
     */
    suspend fun fileOnPhone(file: JrwiPostFile): File =
        localCopy(file) ?: jrwiCachedCopy(jrwiApi, jrwiDownloads, file)

    /**
     * Where the picture viewer gets a PDF's pages: drawn on the phone from the copy kept with the
     * download, or the archiver's pictures of them, or else drawn from a copy fetched now when the
     * archiver can't draw them.
     */
    suspend fun pdfSource(file: JrwiPostFile): JrwiPdfSource {
        localCopy(file)?.let {
            return JrwiPdfSource.Phone(it)
        }
        val preview =
            try {
                preview(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "No page pictures for ${file.name}")
                null
            }
        return jrwiPdfSource(preview) ?: JrwiPdfSource.Phone(fileOnPhone(file))
    }

    /** The copy of a file kept with the episode's download, if there's one. */
    fun localCopy(file: JrwiPostFile): File? =
        _state.value.item?.id?.let { jrwiDownloads.localFile(it, file.path) }

    /** Where to show a file from: the phone's copy when there's one, or the archiver. */
    fun showFrom(file: JrwiPostFile): String? =
        localCopy(file)?.let { Uri.fromFile(it).toString() } ?: file.url

    private fun loadPost(
        item: JrwiItem,
        postId: Long,
        content: MutableStateFlow<JrwiItemContent>,
    ) {
        // With one version, the whole item is that post, with anything else that belongs to it
        if (!item.hasBoth) {
            content.update { it.copy(post = item, error = null) }
            return
        }
        // Without a connection, what was kept with that version's download
        if (_state.value.offline) {
            val saved = jrwiDownloads.keptPost(item, video = postId != item.audio?.postId)?.post
            content.update { it.copy(post = saved ?: item, error = null) }
            return
        }
        if (!postsLoading.add(postId)) return
        viewModelScope.launch {
            try {
                val post = jrwiApi.getPost(postId)
                content.update { it.copy(post = post, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.update { it.copy(error = e.errorText()) }
            } finally {
                postsLoading.remove(postId)
            }
        }
    }

    /** Reads the episode's one record in both versions' timelines, so the switch needs no wait. */
    private suspend fun refreshProgress(item: JrwiItem) = coroutineScope {
        val video = async { jrwiProgress.progress(item, audio = false) }
        val audio = async { jrwiProgress.progress(item, audio = true) }
        val videoProgress = video.await()
        val audioProgress = audio.await()
        val finished = (videoProgress ?: audioProgress)?.finished ?: return@coroutineScope
        _state.update {
            it.copy(
                videoPosition = videoProgress?.position ?: 0.0,
                audioPosition = audioProgress?.position ?: 0.0,
                finished = finished,
            )
        }
    }

    /** The next page of the picked version's comments, or the whole item's with one version. */
    fun loadMoreComments() {
        val item = _state.value.item ?: return
        val postId = contentPostId(item, _state.value.playsAudio)
        val content = contents[postId] ?: return
        if (_state.value.offline) {
            // Kept with the download of the version shown, or with the one version there is
            val audio = jrwiDownloads.keptPost(item, video = false)
            val video = jrwiDownloads.keptPost(item, video = true)
            val saved =
                when {
                    !item.hasBoth -> audio ?: video
                    postId == item.audio?.postId -> audio
                    else -> video
                }
            val comments =
                TaListState(
                    items = mostLikedFirst(saved?.comments.orEmpty()),
                    page = 1,
                    hasMore = false,
                )
            content.update { it.copy(comments = comments, commentsKept = saved != null) }
            return
        }
        val list = commentLists.getOrPut(postId) { MutableStateFlow(TaListState()) }
        viewModelScope.launch {
            // All of them, as the archive pages them newest first and they're shown most liked
            // first, which a page at a time would get wrong
            repeat(MAX_COMMENT_PAGES) {
                list.loadNextPage(key = { it.id }) { page ->
                    if (item.hasBoth) jrwiApi.getPostComments(postId, page).asTaPage()
                    else jrwiApi.getComments(postId, page).asTaPage()
                }
                val loaded = list.value
                content.update {
                    it.copy(comments = loaded.copy(items = mostLikedFirst(loaded.items)))
                }
                if (!loaded.hasMore || loaded.error != null) return@launch
            }
        }
    }

    /** Most liked first; equal ones keep the archive's order. Replies keep theirs. */
    private fun mostLikedFirst(comments: List<JrwiComment>): List<JrwiComment> =
        comments.sortedByDescending {
            it.likeCount ?: 0
        }

    /**
     * Plays the video: from Jellyfin, or from TubeArchivist when it's only on YouTube. With
     * [freshPosition] the position is read again first, as after the audio was just played.
     */
    fun playVideo(fromStart: Boolean = false, freshPosition: Boolean = false) {
        val item = _state.value.item ?: return
        if (item.video == null) return
        viewModelScope.launch {
            val copy = findVideo(item, freshPosition) ?: return@launch
            // The archive has the newest position, as both versions save to it while playing
            val position = _state.value.placeIn(audio = false).takeIf { !fromStart }
            _events.send(
                JrwiItemEvent.PlayVideo(copy.episodeId, fromStart, position, copy.youtubeId)
            )
        }
    }

    /** Jellyfin's copy of a video, and the video's ID when that's TubeArchivist's from YouTube. */
    private class VideoCopy(val episodeId: UUID, val youtubeId: String?)

    /** What to play [item]'s video from. Null, and said so, when Jellyfin doesn't have it. */
    private suspend fun findVideo(item: JrwiItem, freshPosition: Boolean = false): VideoCopy? {
        // On YouTube, it plays here too, through TubeArchivist's copy in Jellyfin
        val youtubeId = item.video?.let { video -> video.youtubeId?.takeIf { video.isYoutube } }
        _state.update { it.copy(lookingUp = true) }
        if (freshPosition) refreshProgress(item)
        val episodeId =
            if (youtubeId != null) youtubeEpisodeId(item, youtubeId) else episodeIdOf(item)
        _state.update {
            it.copy(
                lookingUp = false,
                episodeId = if (youtubeId == null) episodeId else it.episodeId,
            )
        }
        if (episodeId == null) {
            _events.send(JrwiItemEvent.Message(JrwiNotice.NOT_IN_JELLYFIN))
            return null
        }
        return VideoCopy(episodeId, youtubeId)
    }

    fun playAudio(fromStart: Boolean = false) {
        val audio = _state.value.item?.audio ?: return
        viewModelScope.launch { _events.send(JrwiItemEvent.PlayAudio(audio.postId, fromStart)) }
    }

    /**
     * Plays the version that's picked from just before [place] in the transcript, which was found
     * in the search. Each version has times of its own, so they're read from its own lines; the
     * lines and parts are numbered alike in both.
     */
    private suspend fun playLine(item: JrwiItem, place: JrwiLinePlace) {
        val audio = _state.value.playsAudio
        val start = item.transcriptPost(audio)?.let { timeOf(place, it) }
        if (start == null) {
            _events.send(JrwiItemEvent.Message(JrwiNotice.LINE_NOT_TIMED))
            return
        }
        val from = (start - BEFORE_LINE_SECONDS).coerceAtLeast(FIRST_SECONDS)
        val leftAt = _state.value.placeIn(audio) ?: 0.0
        if (audio) {
            val postId = item.audio?.postId ?: return
            _events.send(JrwiItemEvent.PlayAudioAt(postId, from, leftAt))
        } else {
            val copy = findVideo(item) ?: return
            _events.send(
                JrwiItemEvent.PlayVideo(
                    episodeId = copy.episodeId,
                    fromStart = false,
                    positionSeconds = from,
                    videoId = copy.youtubeId,
                    leftAtSeconds = leftAt,
                )
            )
        }
    }

    /** When [place] is said in the post [postId], or null when its lines aren't timed or here. */
    private suspend fun timeOf(place: JrwiLinePlace, postId: Long): Double? {
        val transcript =
            try {
                transcripts.get(postId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not read the transcript of $postId for a line of it")
                null
            }
        val line =
            transcript?.takeIf { it.aligned }?.lines?.getOrNull(place.line) ?: return null
        return place.part?.let { JrwiTranscriptTimes.parts(line).getOrNull(it)?.start }
            ?: line.start
    }

    /** Full address of a file, with the token for the browser or another app. */
    fun fileUrl(path: String?): String? = jrwiApi.fileUrlWithToken(path)

    /** Marks the video and the audio watched, or both not watched. */
    fun setWatched(watched: Boolean) {
        val item = _state.value.item ?: return
        viewModelScope.launch {
            try {
                jrwiProgress.setWatched(item, watched)
                _state.update {
                    it.copy(finished = watched, videoPosition = 0.0, audioPosition = 0.0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(JrwiItemEvent.Message(e.asJrwiMessage()))
            }
        }
    }
}

/** The archiver's pictures of a PDF's pages, when its preview has them. */
internal fun jrwiPdfSource(preview: JrwiPreview?): JrwiPdfSource.Archiver? {
    val pageUrl = preview?.pageUrl ?: return null
    val pages = preview.pages ?: 0
    return if (pages > 0) JrwiPdfSource.Archiver(pageUrl, pages) else null
}

/**
 * A copy of one of the archive's files in the app's cache, fetched now unless it's there already,
 * for drawing a PDF on the phone or handing a file to another app.
 */
internal suspend fun jrwiCachedCopy(
    jrwiApi: JrwiApi,
    jrwiDownloads: JrwiDownloads,
    file: JrwiPostFile,
): File =
    withContext(Dispatchers.IO) {
        val url = file.url ?: throw IOException("This file isn't in the archive")
        val target = jrwiDownloads.cacheFileFor(file.path ?: url)
        if (!target.isFile || (file.size != null && target.length() != file.size)) {
            jrwiApi.openFile(url).use { response ->
                if (!response.isSuccessful) {
                    throw JrwiApiException(response.code, "The archiver answered ${response.code}")
                }
                target.parentFile?.mkdirs()
                val temp = File(target.path + ".part")
                temp.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                if (!temp.renameTo(target)) throw IOException("Could not keep ${file.name}")
            }
        }
        target
    }

// The most pages of comments read for one post, to sort them by likes
private const val MAX_COMMENT_PAGES = 30

// How long before a line that was found it starts, to hear what leads up to it
private const val BEFORE_LINE_SECONDS = 3.0
// As good as the start, which 0 isn't: the players take that for where it was left
private const val FIRST_SECONDS = 0.001
