package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorHistoryItem
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

/** One thing played on a day, with what the app found out about it (null when it couldn't). */
sealed interface WatchHistoryEntry {
    val firstPlayed: OffsetDateTime?
    val lastPlayed: OffsetDateTime?
    val device: String?

    /** A TubeArchivist video. */
    data class Ta(
        val youtubeId: String,
        val video: TaVideo?,
        override val firstPlayed: OffsetDateTime?,
        override val lastPlayed: OffsetDateTime?,
        override val device: String?,
    ) : WatchHistoryEntry

    /** An archived JRWI item, by its item's ID (a post ID). */
    data class Jrwi(
        val itemId: Long,
        val item: JrwiItem?,
        override val firstPlayed: OffsetDateTime?,
        override val lastPlayed: OffsetDateTime?,
        override val device: String?,
    ) : WatchHistoryEntry

    /** Jellyfin's own movie or episode. */
    data class Jellyfin(
        val itemId: String,
        val item: FindroidItem?,
        override val firstPlayed: OffsetDateTime?,
        override val lastPlayed: OffsetDateTime?,
        override val device: String?,
    ) : WatchHistoryEntry
}

data class WatchHistoryState(
    /** The day shown (`YYYY-MM-DD`, the coordinator's day), null before the first answer. */
    val date: String? = null,
    /** The days the coordinator keeps, newest first. */
    val days: List<String> = emptyList(),
    /** What was watched on [date], in the order first played. */
    val entries: List<WatchHistoryEntry> = emptyList(),
    /** Each day read so far, so swiping back to one shows it at once while it's read again. */
    val byDay: Map<String, List<WatchHistoryEntry>> = emptyMap(),
    val loading: Boolean = true,
    val error: String? = null,
    /** The coordinator isn't set up, or has no history (before 0.15.0). */
    val unavailable: Boolean = false,
)

/**
 * What was watched each day, from the coordinator's `GET /api/history` (contract v0.11), with each
 * thing looked up where it lives: TubeArchivist, the archiver or Jellyfin.
 */
@HiltViewModel
class WatchHistoryViewModel
@Inject
constructor(
    private val coordinatorApi: CoordinatorApi,
    private val taApi: TaApi,
    private val jrwiApi: JrwiApi,
    private val repository: JellyfinRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WatchHistoryState())
    val state = _state.asStateFlow()

    // What's been looked up, kept for other days; a miss is kept as null too
    private val taVideos = ConcurrentHashMap<String, Optional<TaVideo>>()
    private val jrwiItems = ConcurrentHashMap<Long, Optional<JrwiItem>>()
    private val jellyfinItems = ConcurrentHashMap<String, Optional<FindroidItem>>()
    private val lookups = Semaphore(LOOKUPS_AT_ONCE)
    private var loading: Job? = null

    init {
        load(null)
    }

    /** Shows [date] (`YYYY-MM-DD`), or today for null. */
    fun load(date: String?) {
        loading?.cancel()
        _state.update {
            val day = date ?: it.date
            // Another day's videos aren't shown under this one while it's read
            it.copy(
                loading = true,
                error = null,
                date = day,
                entries = if (day == it.date) it.entries else it.byDay[day].orEmpty(),
            )
        }
        loading = viewModelScope.launch {
            try {
                if (
                    !coordinatorApi.isConfigured || !coordinatorApi.has(CoordinatorFeature.HISTORY)
                ) {
                    _state.update { it.copy(loading = false, unavailable = true) }
                    return@launch
                }
                // With TubeArchivist's videos where the coordinator can give them (v0.14)
                val history =
                    coordinatorApi.getHistory(
                        date,
                        video = coordinatorApi.has(CoordinatorFeature.VIDEO_OBJECTS),
                    )
                val entries = coroutineScope {
                    history.items.map { async { entry(it) } }.awaitAll()
                }
                _state.update {
                    it.copy(
                        date = history.date,
                        days = history.days.ifEmpty { listOf(history.date) },
                        entries = entries,
                        byDay = it.byDay + (history.date to entries),
                        loading = false,
                        unavailable = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not read the watch history")
                _state.update { it.copy(loading = false, error = e.message ?: e.toString()) }
            }
        }
    }

    fun retry() = load(_state.value.date)

    private suspend fun entry(item: CoordinatorHistoryItem): WatchHistoryEntry {
        val first = time(item.firstPlayed)
        val last = item.lastPlayed?.let(::time)
        return when {
            item.kind == "jrwi" && item.jrwiItem != null -> {
                val id = item.jrwiItem!!
                val found =
                    jrwiItems.getOrPut(id) { Optional(lookUp { jrwiApi.getItem(id) }) }.value
                WatchHistoryEntry.Jrwi(id, found, first, last, item.device)
            }
            item.kind == "jellyfin" && item.jellyfinId != null -> {
                val id = item.jellyfinId!!
                val found =
                    jellyfinItems
                        .getOrPut(id) {
                            Optional(lookUp { repository.getItem(UUID.fromString(id.asUuid())) })
                        }
                        .value
                WatchHistoryEntry.Jellyfin(id, found, first, last, item.device)
            }
            else -> {
                val id = item.youtubeId.orEmpty()
                // The coordinator's copy when it gave one, else asked of TubeArchivist
                item.video?.let { taVideos[id] = Optional(it) }
                val found = taVideos.getOrPut(id) { Optional(lookUp { taApi.getVideo(id) }) }.value
                WatchHistoryEntry.Ta(id, found, first, last, item.device)
            }
        }
    }

    private suspend fun <T> lookUp(block: suspend () -> T?): T? = lookups.withPermit {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not look up a watch history entry")
            null
        }
    }

    private fun time(text: String): OffsetDateTime? =
        try {
            OffsetDateTime.parse(text)
        } catch (e: Exception) {
            null
        }

    /** A value or a miss, for keeping misses in a map that takes no nulls. */
    private class Optional<T>(val value: T?)

    private companion object {
        const val LOOKUPS_AT_ONCE = 6
    }
}

/** Jellyfin's IDs come with or without dashes; [UUID.fromString] needs them. */
private fun String.asUuid(): String =
    if (length == 32 && '-' !in this) {
        "${substring(0, 8)}-${substring(8, 12)}-${substring(12, 16)}-${substring(16, 20)}-${substring(20)}"
    } else {
        this
    }
