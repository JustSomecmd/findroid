package dev.jdtech.jellyfin.film.presentation.downloads

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.core.Constants
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.utils.DownloadInfo
import dev.jdtech.jellyfin.utils.DownloadStatus
import dev.jdtech.jellyfin.utils.Downloader
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
    private val appPreferences: AppPreferences,
    private val downloader: Downloader,
    private val jrwiDownloads: JrwiDownloads,
    private val taOfflineStore: TaOfflineStore,
    private val coordinatorApi: CoordinatorApi,
    private val progressSync: CoordinatorProgressSync,
) : ViewModel() {
    private val gridStates = mutableMapOf<String, LazyGridState>()

    /**
     * Where the downloads list of [key] (its scope) is scrolled to, kept here so coming back from
     * an item's page finds it where it was left.
     */
    fun gridState(key: String): LazyGridState = gridStates.getOrPut(key) { LazyGridState() }

    // When the downloads' marks were last compared with the coordinator's
    private var marksCheckedAt = 0L

    private val _channelBanners = MutableStateFlow<Map<Int, String>>(emptyMap())

    /**
     * TubeArchivist's banner of each section's channel, by section ID, from the details kept with
     * its downloaded videos: a path on the TubeArchivist server.
     */
    val channelBanners: StateFlow<Map<Int, String>> = _channelBanners.asStateFlow()

    private val _state = MutableStateFlow(CollectionState())
    val state = _state.asStateFlow()

    private val _activeDownloads = MutableStateFlow<List<ActiveDownload>>(emptyList())
    val activeDownloads = _activeDownloads.asStateFlow()

    private var activeDownloadsJob: Job? = null
    private var activeDownloadIds: Set<UUID>? = null
    private var startNowJob: Job? = null
    private var loadJob: Job? = null
    private var loaded = false
    private var scope = DownloadsScope.ALL

    /** Lists only the downloads of [scope], from the next load. */
    fun setScope(scope: DownloadsScope) {
        this.scope = scope
    }

    /** Whether [item] belongs on this page, with [jrwiEpisodes] and the shows they're in. */
    private fun inScope(
        item: FindroidItem,
        jrwiEpisodes: Set<UUID>,
        jrwiShows: Set<UUID>,
    ): Boolean {
        val jrwi =
            when (item) {
                is FindroidEpisode -> item.id in jrwiEpisodes
                is FindroidShow -> item.id in jrwiShows
                is FindroidSeason -> item.seriesId in jrwiShows
                else -> false
            }
        return when (scope) {
            DownloadsScope.ALL -> true
            DownloadsScope.JRWI -> jrwi
            DownloadsScope.NOT_JRWI -> !jrwi
        }
    }

    init {
        // A download deleted on an item's page, finished, or watched in the player shows here
        // straight away, also while this page stays open under another
        viewModelScope.launch {
            MediaChanges.changes.collectLatest {
                // Changes often come in a burst, such as a stop reported to both servers
                delay(CHANGE_SETTLE_MS)
                if (loaded) loadItems(quietly = true)
            }
        }
    }

    /**
     * Brings the watched marks and places of downloaded TubeArchivist videos on the phone in step
     * with the media coordinator's, while it writes progress (`progress_writes` `on`). A mark
     * changed on a video's page, on another device or in Jellyfin then only reached the
     * coordinator, which writes it to TubeArchivist and Jellyfin but not to the phone's copy, so
     * Downloads kept showing the old one (reported by the user on 2026-12-17). A place made on the
     * phone that still waits to be sent is left as it is. True when anything changed.
     */
    private suspend fun followCoordinatorMarks(episodes: List<FindroidEpisode>): Boolean {
        val now = System.currentTimeMillis()
        if (now - marksCheckedAt < MARKS_EVERY_MS) return false
        marksCheckedAt = now
        return try {
            if (
                appPreferences.getValue(appPreferences.offlineMode) ||
                    !coordinatorApi.isConfigured ||
                    progressSync.appWrites() ||
                    coordinatorApi.has(CoordinatorFeature.PROGRESS) != true
            ) {
                return false
            }
            val byVideo =
                withContext(Dispatchers.IO) {
                    episodes
                        .mapNotNull { episode ->
                            taOfflineStore
                                .videoIdForItem(episode.id)
                                ?.takeIf { !taOfflineStore.hasPendingProgress(it) }
                                ?.let { it to episode }
                        }
                        .toMap()
                }
            if (byVideo.isEmpty()) return false
            var changed = false
            coordinatorApi.getProgress(youtubeIds = byVideo.keys.toList()).forEach { saved ->
                val episode = saved.youtubeId?.let { byVideo[it] } ?: return@forEach
                val ticks =
                    if (saved.finished) 0L
                    else ((saved.position ?: 0.0) * TICKS_PER_SECOND).toLong()
                val moved =
                    abs(ticks - episode.playbackPositionTicks) >
                        PLACE_SLACK_SECONDS * TICKS_PER_SECOND
                if (saved.finished != episode.played || moved) {
                    repository.setPlayedOnPhone(episode.id, saved.finished, ticks)
                    changed = true
                }
            }
            changed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not compare the downloads' marks with the coordinator")
            false
        }
    }

    /** Loads the downloads. [quietly] keeps what's shown until the new list is ready. */
    fun loadItems(quietly: Boolean = false) {
        loaded = true
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (!quietly) _state.emit(_state.value.copy(isLoading = true, error = null))

            try {
                val downloadedEpisodes = repository.getDownloadedEpisodes()
                // TubeArchivist's downloads of JRWI episodes show in both Downloads
                val jrwiIds =
                    jrwiDownloads.savedVideoEpisodeIds(
                        withTubeArchivist = scope == DownloadsScope.JRWI
                    )
                val jrwiEpisodes =
                    downloadedEpisodes.filter { it.id.toString() in jrwiIds }.map { it.id }.toSet()
                val jrwiShows =
                    downloadedEpisodes.filter { it.id in jrwiEpisodes }.map { it.seriesId }.toSet()
                val allItems =
                    repository.getDownloads().filter { inScope(it, jrwiEpisodes, jrwiShows) }
                val allEpisodes = downloadedEpisodes.filter { inScope(it, jrwiEpisodes, jrwiShows) }
                val showEpisodes = appPreferences.getValue(appPreferences.downloadsShowEpisodes)

                observeActiveDownloads(allItems.filterIsInstance<FindroidMovie>() + allEpisodes)

                // Unfinished downloads are listed separately at the top
                val items = allItems.filter { it !is FindroidMovie || !it.isDownloading() }
                val episodes = allEpisodes.filter { !it.isDownloading() }

                val sections = mutableListOf<CollectionSection>()

                withContext(Dispatchers.Default) {
                    CollectionSection(
                            Constants.FAVORITE_TYPE_MOVIES,
                            UiText.StringResource(CoreR.string.movies_label),
                            items.filterIsInstance<FindroidMovie>(),
                        )
                        .let {
                            if (it.items.isNotEmpty()) {
                                sections.add(it)
                            }
                        }
                    // JRWI mode's are always by show, to go with the audio of the same shows
                    if (showEpisodes || scope == DownloadsScope.JRWI) {
                        sections.addAll(episodeSections(episodes))
                    } else {
                        CollectionSection(
                                Constants.FAVORITE_TYPE_SHOWS,
                                UiText.StringResource(CoreR.string.shows_label),
                                items.filterIsInstance<FindroidShow>(),
                            )
                            .let {
                                if (it.items.isNotEmpty()) {
                                    sections.add(it)
                                }
                            }
                    }
                }

                _state.emit(_state.value.copy(isLoading = false, sections = sections))
                // Marks changed elsewhere since: shown again once they're on the phone
                if (followCoordinatorMarks(downloadedEpisodes)) {
                    loadItems(quietly = true)
                    return@launch
                }
                _channelBanners.value =
                    withContext(Dispatchers.IO) {
                        sections
                            .mapNotNull { section ->
                                section.items
                                    .firstNotNullOfOrNull { item ->
                                        taOfflineStore
                                            .videoIdForItem(item.id)
                                            ?.let { taOfflineStore.savedVideo(it) }
                                            ?.channel
                                            ?.bannerUrl
                                    }
                                    ?.let { section.id to it }
                            }
                            .toMap()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.emit(_state.value.copy(isLoading = false, error = e))
            }
        }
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

    /** One section per show, named after the show, with its episodes in season/episode order. */
    private fun episodeSections(episodes: List<FindroidEpisode>): List<CollectionSection> =
        episodes
            .groupBy { it.seriesId }
            .values
            .sortedBy { it.first().seriesName.lowercase() }
            .mapIndexed { index, showEpisodes ->
                CollectionSection(
                    id = EPISODE_SECTION_ID_START + index,
                    name = UiText.DynamicString(showEpisodes.first().seriesName),
                    items =
                        showEpisodes.sortedWith(
                            compareBy<FindroidEpisode>(
                                { it.parentIndexNumber },
                                { it.indexNumber },
                            )
                        ),
                )
            }

    companion object {
        // Keeps per-show section ids apart from the fixed movie/show section ids
        private const val EPISODE_SECTION_ID_START = 1000
        // How often the downloads' marks are compared with the coordinator's, at most
        private const val MARKS_EVERY_MS = 30_000L
        private const val TICKS_PER_SECOND = 10_000_000L
        // A place this close to the phone's isn't worth changing
        private const val PLACE_SLACK_SECONDS = 15L
    }
}

// How long a download must stay above the running one before it takes over
private const val START_NOW_DELAY_MS = 2_000L

// How long to wait for more changes before loading the downloads again
private const val CHANGE_SETTLE_MS = 300L
