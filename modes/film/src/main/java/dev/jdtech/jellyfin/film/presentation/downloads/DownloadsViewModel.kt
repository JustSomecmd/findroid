package dev.jdtech.jellyfin.film.presentation.downloads

import androidx.compose.foundation.lazy.LazyListState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.progress.DownloadMarks
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.utils.DownloadInfo
import dev.jdtech.jellyfin.utils.DownloadStatus
import dev.jdtech.jellyfin.utils.Downloader
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * A download that hasn't finished. [inQueue] is true while it waits in the queue, paused or not.
 */
data class ActiveDownload(
    val item: FindroidItem,
    val info: DownloadInfo,
    val inQueue: Boolean = false,
)

/** One card on Downloads: a channel's or show's videos on the phone, or the movies there. */
data class DownloadsSection(
    /** The show's ID, or [MOVIES]: the same while other cards come and go. */
    val key: String,
    /** The show's name; null for the movies. */
    val name: String?,
    val items: List<FindroidItem>,
    /** TubeArchivist's banner of the channel, as a path on its server; null when it has none. */
    val banner: String? = null,
    /** TubeArchivist's ID of the channel; null for one of Jellyfin's own shows. */
    val channelId: String? = null,
    /** The show in Jellyfin; null for the movies. */
    val showId: UUID? = null,
) {
    companion object {
        const val MOVIES = "movies"
    }
}

data class DownloadsState(
    val sections: List<DownloadsSection> = emptyList(),
    /** Read from the phone, so a page without any really has none. */
    val loaded: Boolean = false,
)

/**
 * Which downloads a page lists: all of them, or for the app's two modes, only JRWI episodes' videos
 * or only the rest. A JRWI episode's video is one kept with its episode when it started.
 */
enum class DownloadsScope {
    ALL,
    JRWI,
    NOT_JRWI,
}

@HiltViewModel
class DownloadsViewModel
@Inject
constructor(
    private val repository: JellyfinRepository,
    private val downloader: Downloader,
    private val jrwiDownloads: JrwiDownloads,
    private val taOfflineStore: TaOfflineStore,
    private val downloadMarks: DownloadMarks,
) : ViewModel() {
    /**
     * Where the list is scrolled to, kept here so coming back from an item's page finds it where it
     * was left.
     */
    val listState = LazyListState()

    private val _state = MutableStateFlow(DownloadsState())
    val state = _state.asStateFlow()

    private val _activeDownloads = MutableStateFlow<List<ActiveDownload>>(emptyList())
    val activeDownloads = _activeDownloads.asStateFlow()

    private var activeDownloadsJob: Job? = null
    private var activeDownloadIds: Set<UUID>? = null
    private var startNowJob: Job? = null
    private var loadJob: Job? = null
    private var scope = DownloadsScope.ALL

    /** Lists only the downloads of [scope], from the next load. */
    fun setScope(scope: DownloadsScope) {
        this.scope = scope
    }

    init {
        // A download deleted on an item's page, finished, or watched in the player shows here
        // straight away, also while this page stays open under another
        viewModelScope.launch {
            MediaChanges.changes.collectLatest {
                // Changes often come in a burst, such as a stop reported to both servers
                delay(CHANGE_SETTLE_MS)
                if (_state.value.loaded) loadItems()
            }
        }
    }

    /** Loads the downloads, keeping what's shown until the new list is ready. */
    fun loadItems() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val downloaded = repository.getDownloadedEpisodes()
                val jrwiIds =
                    jrwiDownloads.savedVideoEpisodeIds(
                        // TubeArchivist's downloads of JRWI episodes show in both Downloads
                        withTubeArchivist = scope == DownloadsScope.JRWI
                    )
                val episodes = downloaded.filter {
                    scope == DownloadsScope.ALL ||
                        (it.id.toString() in jrwiIds) == (scope == DownloadsScope.JRWI)
                }
                val movies =
                    if (scope == DownloadsScope.JRWI) emptyList()
                    else repository.getDownloads().filterIsInstance<FindroidMovie>()

                // Unfinished downloads are listed separately at the top
                observeActiveDownloads(movies + episodes)
                _state.value =
                    DownloadsState(
                        sections =
                            withContext(Dispatchers.IO) {
                                sections(
                                    movies.filter { !it.isDownloading() },
                                    episodes.filter { !it.isDownloading() },
                                )
                            },
                        loaded = true,
                    )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the downloads")
                _state.update { it.copy(loaded = true) }
            }
        }
        // Marks changed elsewhere since show here once they're on the phone, as any change does
        viewModelScope.launch {
            try {
                downloadMarks.followCoordinator()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not compare the downloads' marks with the coordinator")
            }
        }
    }

    /** Takes [item]'s download off the phone. The list is read again as that's told. */
    fun delete(item: FindroidItem) {
        viewModelScope.launch { downloader.deleteDownload(item.id) }
    }

    /**
     * Saves the order the user dragged the downloads into. The list includes the running download.
     * When a waiting download is put above it and stays there for two seconds, it starts, and the
     * running one continues right after it.
     */
    fun reorderQueue(itemIds: List<UUID>) {
        startNowJob?.cancel()
        val running =
            _activeDownloads.value.filter {
                it.info.status == DownloadStatus.RUNNING || it.info.status == DownloadStatus.PENDING
            }
        val runningIds = running.map { it.item.id }.toSet()
        val first = itemIds.firstOrNull()

        if (running.isEmpty() || first == null || first in runningIds) {
            val byId = _activeDownloads.value.associate { it.item.id to it.item }
            viewModelScope.launch {
                downloader.reorderQueue(
                    itemIds.filter { it !in runningIds }.mapNotNull { byId[it] }
                )
            }
            return
        }

        // Nothing is saved yet, so the list keeps showing the new order while waiting. Moving
        // things again before the two seconds are up cancels this.
        val next = _activeDownloads.value.firstOrNull { it.item.id == first }?.item ?: return
        startNowJob = viewModelScope.launch {
            delay(START_NOW_DELAY_MS)
            downloader.startNow(next, interrupted = running.first().item, order = itemIds)
        }
    }

    /** Follows the progress of every unfinished download, running ones first, then the queue. */
    private fun observeActiveDownloads(items: List<FindroidItem>) {
        val unfinished = items.filter { it.isDownloading() }
        // Followed already, so a reorder in progress isn't disturbed
        val ids = unfinished.map { it.id }.toSet()
        if (ids == activeDownloadIds && activeDownloadsJob?.isActive == true) return
        activeDownloadIds = ids
        activeDownloadsJob?.cancel()
        if (unfinished.isEmpty()) {
            _activeDownloads.value = emptyList()
            return
        }
        activeDownloadsJob = viewModelScope.launch {
            combine(
                    unfinished.map { item ->
                        downloader.observeDownload(item.id).map { ActiveDownload(item, it) }
                    }
                ) {
                    it.toList()
                }
                .collect { downloads ->
                    val queue = downloader.queuedItemIds()
                    _activeDownloads.value =
                        downloads
                            .filter {
                                it.info.status != DownloadStatus.NONE &&
                                    it.info.status != DownloadStatus.SUCCESSFUL
                            }
                            .map { download ->
                                // Every paused download can be moved, also one that
                                // isn't in the queue yet
                                val waiting =
                                    (download.item.id in queue &&
                                        download.info.status == DownloadStatus.QUEUED) ||
                                        download.info.status == DownloadStatus.PAUSED
                                download.copy(inQueue = waiting)
                            }
                            .sortedWith(
                                compareBy(
                                    { sortGroup(it) },
                                    {
                                        queue.indexOf(it.item.id).let { index ->
                                            if (index == -1) Int.MAX_VALUE else index
                                        }
                                    },
                                )
                            )
                }
        }
    }

    /**
     * Running first, then the queue in its own order with paused downloads in their place, then
     * downloads outside the queue.
     */
    private fun sortGroup(download: ActiveDownload): Int =
        when {
            download.info.status == DownloadStatus.RUNNING -> 0
            download.info.status == DownloadStatus.PENDING -> 1
            download.inQueue -> 2
            download.info.status == DownloadStatus.PAUSED -> 3
            download.info.status == DownloadStatus.FAILED -> 4
            else -> 5
        }

    /** The movies, then a section per channel or show by name, its videos in episode order. */
    private fun sections(
        movies: List<FindroidMovie>,
        episodes: List<FindroidEpisode>,
    ): List<DownloadsSection> {
        val shows =
            episodes
                .groupBy { it.seriesId }
                .map { (seriesId, videos) ->
                    val channels = videos.mapNotNull { video ->
                        taOfflineStore
                            .videoIdForItem(video.id)
                            ?.let { taOfflineStore.savedVideo(it) }
                            ?.channel
                    }
                    DownloadsSection(
                        key = seriesId.toString(),
                        name = videos.first().seriesName,
                        items =
                            videos.sortedWith(
                                compareBy<FindroidEpisode>(
                                    { it.parentIndexNumber },
                                    { it.indexNumber },
                                )
                            ),
                        banner = channels.firstNotNullOfOrNull { it.bannerUrl },
                        channelId = channels.firstOrNull()?.id,
                        showId = seriesId,
                    )
                }
                .sortedBy { it.name?.lowercase() }
        return if (movies.isEmpty()) shows
        else listOf(DownloadsSection(DownloadsSection.MOVIES, null, movies)) + shows
    }
}

// How long a download must stay above the running one before it takes over
private const val START_NOW_DELAY_MS = 2_000L

// How long to wait for more changes before loading the downloads again
private const val CHANGE_SETTLE_MS = 300L
