package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.held.HeldElsewhere
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import dev.jdtech.jellyfin.tubearchivist.TaComment
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.TaVideoRemover
import dev.jdtech.jellyfin.tubearchivist.playedAs
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class TaVideoState(
    val video: TaVideo? = null,
    val error: String? = null,
    /** The Jellyfin copy, which is what plays and downloads. */
    val episode: FindroidEpisode? = null,
    val lookingUp: Boolean = true,
    /** Null while loading. */
    val comments: List<TaComment>? = null,
    val similar: List<TaVideo> = emptyList(),
    /** Shown from what was saved with the download, as TubeArchivist can't be reached. */
    val offline: Boolean = false,
    /** The JRWI item the video is an episode's YouTube version of, for a button to its page. */
    val jrwiItemId: Long? = null,
    /** The other devices with a copy, as the media coordinator knows (phase 6). */
    val heldElsewhere: List<CoordinatorHolder> = emptyList(),
)

@HiltViewModel
class TaVideoViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val repository: JellyfinRepository,
    private val taOfflineStore: TaOfflineStore,
    private val appPreferences: AppPreferences,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val progressSync: CoordinatorProgressSync,
    private val heldElsewhere: HeldElsewhere,
    private val seenVideos: TaSeenVideos,
    private val videoRemover: TaVideoRemover,
) : ViewModel() {
    private val _state = MutableStateFlow(TaVideoState())
    val state = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var videoId: String? = null

    fun load(videoId: String) {
        val firstLoad = this.videoId != videoId
        this.videoId = videoId
        // Its page is open, so it's no longer new on Channels. Only as it opens, so one marked
        // unseen here stays unseen when the page loads again
        if (firstLoad) seenVideos.markSeen(videoId)
        viewModelScope.launch {
            // In offline mode the saved copy is all there is
            if (firstLoad) {
                launch {
                    findJrwiItem(videoId)
                    // Also the JRWI episode's own downloads, once it's known to be one
                    val held = heldElsewhere.devices(videoId, jrwiItem = _state.value.jrwiItemId)
                    _state.update { it.copy(heldElsewhere = held) }
                }
            }
            if (appPreferences.getValue(appPreferences.offlineMode) && loadSaved(videoId)) {
                return@launch
            }
            // Progress made offline goes first, so the position below is the newest
            taOfflineStore.flushPendingProgress()
            val video =
                try {
                    taApi.getVideo(videoId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!loadSaved(videoId)) _state.update { it.copy(error = e.errorText()) }
                    return@launch
                }
            _state.update { it.copy(video = video, error = null, offline = false) }
            launch { findEpisode(video) }
            if (firstLoad) {
                launch { loadComments(video) }
                launch { loadSimilar(videoId) }
            }
        }
    }

    /** Loads the Jellyfin copy again, after downloading or deleting it. */
    fun reloadEpisode() {
        val video = _state.value.video ?: return
        viewModelScope.launch { findEpisode(video) }
    }

    /**
     * The download was deleted, here or elsewhere: no longer on the phone, even if Jellyfin fails.
     */
    fun downloadDeleted() {
        _state.update { state ->
            state.copy(
                episode =
                    state.episode?.let { episode ->
                        episode.copy(
                            sources = episode.sources.filter { it.type != FindroidSourceType.LOCAL }
                        )
                    }
            )
        }
        reloadEpisode()
    }

    fun toggleWatched() {
        val video = _state.value.video ?: return
        val player = video.player ?: return
        val watched = !player.watched
        _state.update {
            // Unwatched starts over, as it's saved below, so the play button says so at once
            it.copy(
                video =
                    video.copy(
                        player =
                            player.copy(
                                watched = watched,
                                progress = null,
                                position = if (watched) player.position else 0.0,
                            )
                    )
            )
        }
        viewModelScope.launch {
            if (appPreferences.getValue(appPreferences.offlineMode)) {
                markOnPhone(video, watched)
                return@launch
            }
            // The coordinator keeps the mark too (phase 3), and writes it itself once it writes
            // progress, to TubeArchivist and its copy in Jellyfin
            val appWrites = progressSync.appWrites()
            val kept =
                progressSync.save(
                    youtubeId = video.youtubeId,
                    positionSeconds = if (watched) player.position ?: 0.0 else 0.0,
                    durationSeconds = player.duration.takeIf { it > 0 },
                    finished = watched,
                )
            if (appWrites) {
                try {
                    progressSync.wrote(
                        CoordinatorWriteTarget.TUBEARCHIVIST,
                        video.youtubeId,
                        null,
                        watched,
                    ) {
                        taApi.setWatched(video.youtubeId, watched)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(video = video) }
                    _messages.send(e.errorText())
                    return@launch
                }
            } else if (kept == null) {
                _state.update { it.copy(video = video) }
                _messages.send("The media coordinator can't be reached, so the mark wasn't saved")
                return@launch
            }
            MediaChanges.watched(videoId = video.youtubeId)
            // A JRWI episode's YouTube version: the episode is watched, or not, in JRWI mode too,
            // both its versions on the archive and its archived video
            launch {
                val jrwiId =
                    _state.value.jrwiItemId ?: jrwiProgress.itemIdForYoutube(video.youtubeId)
                if (jrwiId != null) jrwiProgress.setWatchedById(jrwiId, watched)
            }
            // The coordinator writes Jellyfin, but not the phone's download of it: its mark
            // goes on the phone here, so Downloads shows it
            if (!appWrites) {
                _state.value.episode?.let { episode ->
                    repository.setPlayedOnPhone(episode.id, watched, 0L)
                }
            }
            // Keep Jellyfin in step, unless the coordinator does
            _state.value.episode
                ?.takeIf { appWrites }
                ?.let { episode ->
                    try {
                        progressSync.wrote(
                            CoordinatorWriteTarget.JELLYFIN,
                            jellyfinId(episode.id),
                            null,
                            watched,
                            played = video.youtubeId,
                        ) {
                            if (watched) repository.markAsPlayed(episode.id)
                            else repository.markAsUnplayed(episode.id)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e)
                    }
                    findEpisode(video)
                }
        }
    }

    /**
     * In offline mode the mark goes on the phone's copy, and to the servers once there's a
     * connection; to the JRWI episode the video is a version of too.
     */
    private suspend fun markOnPhone(video: TaVideo, watched: Boolean) {
        taOfflineStore.addPendingMark(video.youtubeId, watched)
        _state.value.episode?.let { episode ->
            if (watched) repository.markAsPlayed(episode.id)
            else repository.markAsUnplayed(episode.id)
        }
        MediaChanges.watched(videoId = video.youtubeId)
        val jrwiItem =
            _state.value.jrwiItemId?.let {
                withContext(Dispatchers.IO) { jrwiDownloads.savedVideo(it)?.item }
            }
        if (jrwiItem != null) jrwiProgress.setWatched(jrwiItem, watched)
        findEpisode(video)
    }

    /** Marks the video unseen again, so it counts on Channels until its page is opened anew. */
    fun markUnseen() {
        val video = _state.value.video ?: return
        seenVideos.markUnseen(video.youtubeId, video.channel?.id, video.dateDownloaded)
        viewModelScope.launch {
            // The coordinator's counts win while it gives them, so say if it can't take it back
            _messages.send(
                if (seenVideos.unseenStaysHere()) TaMessages.MARKED_UNSEEN_HERE
                else TaMessages.MARKED_UNSEEN
            )
        }
    }

    /** Tells the page the video was deleted, so it can close. */
    private val _deleted = Channel<Unit>(Channel.CONFLATED)
    val deleted = _deleted.receiveAsFlow()

    /**
     * Reindexes, downloads again or deletes the video on the server. With [ignore], a deleted video
     * isn't downloaded again.
     */
    fun runAction(action: TaVideoAction, ignore: Boolean = false) {
        val videoId = videoId ?: return
        viewModelScope.launch {
            try {
                _messages.send(taApi.runVideoAction(action, listOf(videoId), videoRemover, ignore))
                if (action == TaVideoAction.DELETE) _deleted.send(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    /** Favorites only exist in Jellyfin. */
    fun toggleFavorite() {
        val episode = _state.value.episode ?: return
        val video = _state.value.video ?: return
        viewModelScope.launch {
            try {
                if (episode.favorite) repository.unmarkAsFavorite(episode.id)
                else repository.markAsFavorite(episode.id)
                findEpisode(video)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    /** Shows what was saved when the video was downloaded. Returns false if nothing was. */
    private suspend fun loadSaved(videoId: String): Boolean {
        val saved = taOfflineStore.load(videoId) ?: return false
        val episode =
            try {
                repository.getEpisode(UUID.fromString(saved.itemId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the downloaded episode")
                null
            }
        _state.update {
            it.copy(
                // Marked and left where the phone has it, as the copy is from the download
                video = episode?.let(saved.video::playedAs) ?: saved.video,
                comments = saved.comments,
                episode = episode,
                lookingUp = false,
                offline = true,
                error = null,
            )
        }
        return true
    }

    /**
     * The JRWI episode the video is the YouTube version of, from the archive, or from what was kept
     * with the video's download when the archive can't be reached.
     */
    private suspend fun findJrwiItem(videoId: String) {
        val itemId =
            jrwiProgress.itemIdForYoutube(videoId)
                ?: withContext(Dispatchers.IO) {
                    taOfflineStore.load(videoId)?.itemId?.let {
                        jrwiDownloads.savedVideoForEpisode(it)?.item?.id
                    }
                }
        if (itemId != null) _state.update { it.copy(jrwiItemId = itemId) }
    }

    private suspend fun findEpisode(video: TaVideo) {
        try {
            // A download already knows its Jellyfin item
            val savedItemId = taOfflineStore.load(video.youtubeId)?.itemId
            val episodeId =
                savedItemId?.let { UUID.fromString(it) }
                    ?: taJellyfinLookup.findEpisodeId(
                        videoId = video.youtubeId,
                        title = video.title,
                        channelId = video.channel?.id,
                        channelName = video.channel?.name,
                    )
            val episode = episodeId?.let { repository.getEpisode(it) }
            _state.update { it.copy(episode = episode, lookingUp = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not find the video in Jellyfin")
            _state.update { it.copy(lookingUp = false) }
        }
    }

    private suspend fun loadComments(video: TaVideo) {
        val comments =
            try {
                taApi.getComments(video.youtubeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TaApiException) {
                // No comments were saved for this video
                emptyList()
            } catch (e: Exception) {
                Timber.w(e, "Could not load comments")
                taOfflineStore.load(video.youtubeId)?.comments.orEmpty()
            }
        _state.update { it.copy(comments = comments.distinctBy { c -> c.id }) }
    }

    private suspend fun loadSimilar(videoId: String) {
        try {
            val similar = taApi.getSimilar(videoId).filter { it.youtubeId != videoId }
            _state.update { it.copy(similar = similar) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load similar videos")
        }
    }
}
