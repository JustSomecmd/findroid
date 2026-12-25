package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.film.presentation.tube.loadNextPage
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloader
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiLibrary
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.utils.Downloader
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** An episode's place in its show, to list it in order with the show's other downloads. */
data class JrwiEpisodeNumber(val season: Int, val episode: Int)

/** One page of a show: a tab, or one season of a tab that has more than one. */
data class JrwiShowPage(
    val tab: String,
    val tabName: String,
    val season: Int? = null,
    val seasonName: String? = null,
    /** How many items are on the page. */
    val count: Int = 0,
) {
    val key: String
        get() = if (season == null) tab else "$tab:$season"
}

/**
 * A show's pages: a page for each tab, or a page per season for a tab with more than one, as the
 * archiver's web app has (v0.13 and v0.14).
 */
fun JrwiShow.pages(): List<JrwiShowPage> = tabs.flatMap { tab ->
    // Archivers on v0.13 only give the seasons of the episodes, on the show
    val tabSeasons = tab.seasons.ifEmpty { if (tab.id == "episodes") this.seasons else emptyList() }
    if (tabSeasons.size > 1) {
        tabSeasons.map { JrwiShowPage(tab.id, tab.name, it.season, it.name, it.count) }
    } else {
        listOf(JrwiShowPage(tab.id, tab.name, count = tab.count))
    }
}

/**
 * A page of a show about to be downloaded whole, such as a season: its [items] with audio or a
 * video, oldest first, and how many have audio and a video (archived, or TubeArchivist's copy of a
 * YouTube video), for the pop-up to offer the version. An episode without the version picked comes
 * in its other one.
 */
data class JrwiPageDownload(
    val page: JrwiShowPage,
    val items: List<JrwiItem>,
    val audioCount: Int,
    val videoCount: Int,
)

/** What came of downloading a show's page, for a short note. */
sealed interface JrwiPageDownloadResult {
    /** [added] episodes went in the queue; [missing] videos weren't found in Jellyfin. */
    data class Added(val added: Int, val missing: Int) : JrwiPageDownloadResult

    /** Every episode was on the phone or downloading already. */
    data object AllThere : JrwiPageDownloadResult

    /** The page has neither audio nor videos. */
    data object NothingToDownload : JrwiPageDownloadResult

    /** It stopped, after [added] were queued: no room left, say. */
    data class Failed(val error: UiText, val added: Int) : JrwiPageDownloadResult
}

/** A show's page: its tabs, and a list for each that loads as it's scrolled. */
@HiltViewModel
class JrwiShowViewModel
@Inject
constructor(
    private val jrwiApi: JrwiApi,
    private val library: JrwiLibrary,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val jrwiDownloader: JrwiDownloader,
    private val repository: JellyfinRepository,
    private val downloader: Downloader,
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
) : ViewModel() {
    private val _show = MutableStateFlow<JrwiShow?>(null)
    val show = _show.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    /** The names of the shows, for posts that the site's tags place here from another show. */
    private val _showNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val showNames = _showNames.asStateFlow()

    private val lists = mutableMapOf<String, MutableStateFlow<TaListState<JrwiItem>>>()

    private var showId: String? = null

    init {
        // Marks what's been played since the lists were loaded
        viewModelScope.launch {
            jrwiProgress.changes.collect { change ->
                lists.values.forEach { list ->
                    list.update { it.copy(items = it.items.withProgress(change)) }
                }
            }
        }
    }

    fun load(showId: String) {
        if (this.showId == showId && _show.value != null) return
        this.showId = showId
        viewModelScope.launch {
            try {
                _error.value = null
                _show.value = library.show(showId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.errorText()
                return@launch
            }
            try {
                _showNames.value = library.shows().associate { it.id to it.name }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Posts from other shows are then shown without their show's name
            }
        }
    }

    /** The list of one page, such as the episodes or one season of them. */
    fun items(page: JrwiShowPage): MutableStateFlow<TaListState<JrwiItem>> =
        lists.getOrPut(page.key) { MutableStateFlow(TaListState()) }

    fun loadMore(page: JrwiShowPage) {
        val showId = showId ?: return
        viewModelScope.launch {
            items(page).loadNextPage(key = { it.id.toString() }) { number ->
                // Episodes go by number, newest first, as on the site
                library.showItems(showId, page.tab, season = page.season, page = number).asTaPage()
            }
        }
    }

    private val _pageDownload = MutableStateFlow<JrwiPageDownload?>(null)

    /** A page about to be downloaded, for its pop-up, once its episodes are in. */
    val pageDownload = _pageDownload.asStateFlow()

    private val _queueing = MutableStateFlow<String?>(null)

    /** The key of the page whose episodes are being read or queued, for its button. */
    val queueing = _queueing.asStateFlow()

    private val _downloadResults = Channel<JrwiPageDownloadResult>(Channel.BUFFERED)
    val downloadResults = _downloadResults.receiveAsFlow()

    /** Reads every episode of [page], oldest first, for the pop-up to ask how to download them. */
    fun prepareDownload(page: JrwiShowPage) {
        val showId = showId ?: return
        if (_queueing.value != null) return
        _queueing.value = page.key
        viewModelScope.launch {
            try {
                val items = mutableListOf<JrwiItem>()
                for (number in 1..DOWNLOAD_MAX_PAGES) {
                    val result =
                        jrwiApi.getShowItems(
                            showId,
                            page.tab,
                            season = page.season,
                            page = number,
                            order = "asc",
                            pageSize = DOWNLOAD_PAGE_SIZE,
                        )
                    items += result.items
                    if (!result.hasMore) break
                }
                // Posts without audio or a video, such as notes tagged as episodes, are left out
                val unique =
                    items
                        .distinctBy { it.id }
                        .filter { !it.locked && (it.audio != null || it.video != null) }
                val audio = unique.count { it.audio != null }
                val video = unique.count { it.video != null }
                if (audio == 0 && video == 0) {
                    _downloadResults.send(JrwiPageDownloadResult.NothingToDownload)
                } else {
                    _pageDownload.value = JrwiPageDownload(page, unique, audio, video)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _downloadResults.send(
                    JrwiPageDownloadResult.Failed(UiText.DynamicString(e.errorText()), 0)
                )
            } finally {
                _queueing.value = null
            }
        }
    }

    fun cancelDownload() {
        _pageDownload.value = null
    }

    /**
     * Puts every episode of the page in the download queue: its audio, or with [video] its video
     * through Jellyfin to the storage [storageIndex] (the archived video, or TubeArchivist's copy
     * of one on YouTube), each with its post's files when [withFiles], as an episode's own download
     * button does. An episode without the version picked comes in its other one. Those on the phone
     * or on their way already are left as they are.
     */
    fun download(video: Boolean, withFiles: Boolean, storageIndex: Int = 0) {
        val download = _pageDownload.value ?: return
        _pageDownload.value = null
        _queueing.value = download.page.key
        viewModelScope.launch {
            try {
                val items = download.items
                val asVideo = items.filter { it.video != null && (video || it.audio == null) }
                val asAudio = items.filter { it.audio != null && it !in asVideo }
                val audioAdded = queueAudio(asAudio, withFiles)
                val videos = queueVideos(asVideo, withFiles, storageIndex)
                val added = audioAdded + videos.added
                val result =
                    when {
                        videos.error != null -> JrwiPageDownloadResult.Failed(videos.error, added)
                        added > 0 || videos.missing > 0 ->
                            JrwiPageDownloadResult.Added(added, videos.missing)
                        else -> JrwiPageDownloadResult.AllThere
                    }
                _downloadResults.send(result)
            } finally {
                _queueing.value = null
            }
        }
    }

    /** Queues each item's audio; returns how many went in the queue. */
    private fun queueAudio(items: List<JrwiItem>, withFiles: Boolean): Int {
        var added = 0
        items.forEach { item ->
            val existing = jrwiDownloads.get(item.id)
            // On the phone or on its way; a failed one is tried again
            if (existing != null && !existing.failed) return@forEach
            // The page's show, unless the post is from another show
            val showName = _show.value?.takeIf { it.id == item.show }?.name
            jrwiDownloader.download(item, withFiles, showName)
            added++
        }
        return added
    }

    /** How queueing the videos went: [missing] weren't found in Jellyfin; [error] stopped it. */
    private class VideosQueued(val added: Int, val missing: Int, val error: UiText? = null)

    private suspend fun queueVideos(
        items: List<JrwiItem>,
        withFiles: Boolean,
        storageIndex: Int,
    ): VideosQueued {
        var added = 0
        var missing = 0
        for (item in items) {
            val youtubeId = item.video?.takeIf { it.isYoutube }?.youtubeId
            val episodeId =
                if (youtubeId != null) youtubeEpisodeId(youtubeId) else jrwiProgress.episodeId(item)
            val episode = episodeId?.let {
                try {
                    repository.getEpisode(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "Episode $it of ${item.id} could not be loaded")
                    null
                }
            }
            val source = episode?.sources?.firstOrNull()
            if (episodeId == null || episode == null || source == null) {
                missing++
                continue
            }
            if (episode.isDownloaded() || episode.isDownloading()) continue
            // The whole item is kept with the download, for its page without a connection
            val full =
                try {
                    jrwiApi.getItem(item.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    item
                }
            if (youtubeId == null) {
                jrwiDownloads.saveVideo(full, episodeId.toString(), withFiles)
            } else {
                // TubeArchivist's copy, kept with the episode and listed under its show
                jrwiDownloads.saveVideo(
                    item = full,
                    episodeId = episodeId.toString(),
                    withFiles = withFiles,
                    youtubeId = youtubeId,
                    showName = _show.value?.takeIf { it.id == item.show }?.name,
                )
            }
            if (jrwiDownloads.videoKeepsFiles(item.id) || full.transcript) {
                jrwiDownloader.keepFilesForVideo(item.id)
            }
            val error = downloader.downloadItem(episode, source.id, storageIndex)
            if (error != null) {
                jrwiDownloads.deleteVideo(item.id)
                return VideosQueued(added, missing, error)
            }
            added++
        }
        return VideosQueued(added, missing)
    }

    /** TubeArchivist's copy in Jellyfin of the YouTube video [youtubeId], if it has one. */
    private suspend fun youtubeEpisodeId(youtubeId: String): UUID? {
        taOfflineStore
            .load(youtubeId)
            ?.itemId
            ?.let { id -> runCatching { UUID.fromString(id) }.getOrNull() }
            ?.let {
                return it
            }
        return try {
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
            Timber.d(e, "TubeArchivist's copy of $youtubeId could not be found")
            null
        }
    }

    private companion object {
        // Reading a page's episodes to download them: pages of 200, oldest first
        const val DOWNLOAD_PAGE_SIZE = 200
        const val DOWNLOAD_MAX_PAGES = 20
    }
}
