package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorSeenChange
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.streams.ServerStreams
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Which TubeArchivist videos have been seen: those whose video page was opened, or that were marked
 * seen on their channel's page.
 *
 * With a media coordinator that keeps seen videos (`seen_videos`), the account's list is the
 * coordinator's: each mark is sent to it (queued while it can't be reached), and every channel's
 * unseen count comes from it in one request, as [unseenCounts], kept up to date by its
 * `seen_changed` events. A video marked unseen is sent too (`seen_unmark`), queued the same way.
 * Without one, the phone keeps its own list, where a video downloaded before this was first used
 * counts as seen, so a channel starts with nothing new rather than every video it ever had.
 */
class TaSeenVideos(
    context: Context,
    private val coordinatorApi: CoordinatorApi,
    streams: ServerStreams,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Mutex()

    /** When this was first used, in seconds since 1970: videos downloaded before it are seen. */
    val since: Long =
        prefs.getLong(KEY_SINCE, 0L).takeIf { it > 0L }
            ?: (System.currentTimeMillis() / 1000).also {
                prefs.edit().putLong(KEY_SINCE, it).apply()
            }

    // Oldest first, so the oldest go when there are too many
    private var order: List<String> = readList(KEY_IDS)

    // Marked seen but not yet told to the coordinator
    private var pending: List<String> = readList(KEY_PENDING)

    // Marked unseen but not yet told to the coordinator
    private var pendingUnseen: List<String> = readList(KEY_PENDING_UNSEEN)

    // Videos marked unseen by hand that were downloaded before [since], by ID, with their channel,
    // so they count as their channel's though they're older than the phone's own list
    private var markedUnseen: Map<String, String> =
        readList(KEY_MARKED_UNSEEN)
            .mapNotNull { line ->
                line.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }
            .toMap()

    private val _markedUnseenFlow = MutableStateFlow(markedUnseen)

    /**
     * Videos downloaded before [since] that were marked unseen by hand, by ID, with their channel's
     * ID, counted with that channel's recent videos on the phone.
     */
    val markedUnseenVideos: StateFlow<Map<String, String>> = _markedUnseenFlow.asStateFlow()

    private val _seen = MutableStateFlow(order.toSet())

    /** The IDs of the videos marked seen on this phone, by opening their page or by hand. */
    val seen: StateFlow<Set<String>> = _seen.asStateFlow()

    private val _unseenCounts = MutableStateFlow<Map<String, Int>?>(null)

    /**
     * Each channel's unseen count from the coordinator, by channel ID (channels with none left
     * out), or null while it hasn't given them: then [seen] and [since] count on the phone.
     */
    val unseenCounts: StateFlow<Map<String, Int>?> = _unseenCounts.asStateFlow()

    /** The coordinator's `seen_changed` events, applied to [unseenCounts] while collected. */
    val changes: Flow<CoordinatorSeenChange> =
        streams.coordinator
            .mapNotNull { (it as? CoordinatorUpdate.Event)?.event?.seenChange }
            .onEach { change ->
                val changed = change.channels.associate { it.channelId to it.unseen }
                _unseenCounts.update { counts ->
                    counts?.let { (it + changed).filterValues { unseen -> unseen > 0 } }
                }
            }

    /**
     * Marks these videos seen, here and on the coordinator: one whose page was opened, or those
     * picked on their channel's page.
     */
    fun markSeen(youtubeIds: Collection<String>) {
        val ids = youtubeIds.toSet()
        if (ids.isEmpty()) return
        synchronized(this) {
            order = (order + (ids - _seen.value)).takeLast(MAX_IDS)
            pending = (pending + (ids - pending.toSet())).takeLast(MAX_IDS)
            pendingUnseen = pendingUnseen - ids
            markedUnseen = markedUnseen - ids
            keep()
        }
        scope.launch { if (send()) refreshCounts() }
    }

    /**
     * Marks [videos] unseen again, so they count on their channel until their page is opened anew
     * (here and, through [CoordinatorFeature.SEEN_VIDEOS]'s coordinator when it can take it back).
     */
    fun markUnseen(videos: Collection<TaVideo>) {
        val ids = videos.map { it.youtubeId }.toSet()
        if (ids.isEmpty()) return
        synchronized(this) {
            order = order - ids
            pending = pending - ids
            pendingUnseen = (pendingUnseen + (ids - pendingUnseen.toSet())).takeLast(MAX_IDS)
            // One older than [since] is placed on its channel, where its date alone has it seen
            markedUnseen =
                markedUnseen +
                    videos
                        .filter { (it.dateDownloaded ?: 0L) <= since }
                        .mapNotNull { video -> video.channel?.id?.let { video.youtubeId to it } }
            keep()
        }
        scope.launch { if (send()) refreshCounts() }
    }

    /** Keeps the lists on the phone, and tells of them. Called with the lock held. */
    private fun keep() {
        prefs
            .edit()
            .putString(KEY_IDS, order.joinToString("\n"))
            .putString(KEY_PENDING, pending.joinToString("\n"))
            .putString(KEY_PENDING_UNSEEN, pendingUnseen.joinToString("\n"))
            .putString(
                KEY_MARKED_UNSEEN,
                markedUnseen.entries.joinToString("\n") { "${it.key}|${it.value}" },
            )
            .apply()
        _seen.value = order.toSet()
        _markedUnseenFlow.value = markedUnseen
    }

    /**
     * Which of [videos] are seen, by ID: as the coordinator has it, with what it wasn't told yet,
     * or else by the phone's own list.
     */
    suspend fun seenAmong(videos: List<TaVideo>): Set<String> {
        val ids = videos.map { it.youtubeId }
        val kept =
            try {
                if (!coordinatorApi.isConfigured || !coordinatorApi.has(SEEN)) null
                else coordinatorApi.getSeen(ids).seen.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "The coordinator couldn't say which videos were seen")
                null
            }
        return synchronized(this) {
            if (kept != null) {
                kept + pending.filter(ids.toSet()::contains) - pendingUnseen.toSet()
            } else {
                val seen = _seen.value
                videos
                    .filter {
                        it.youtubeId in seen ||
                            (it.dateDownloaded ?: 0L) <= since && it.youtubeId !in markedUnseen
                    }
                    .map { it.youtubeId }
                    .toSet()
            }
        }
    }

    /**
     * Whether each of [videos] was seen, by ID, as more of the list comes in and as videos are
     * opened or marked, here or elsewhere. One that isn't in it hasn't been asked about yet.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun seenOf(videos: Flow<List<TaVideo>>): Flow<Map<String, Boolean>> {
        var last = emptyMap<String, Boolean>()
        return combine(
                videos
                    .map { shown -> shown.distinctBy { it.youtubeId } }
                    .distinctUntilChanged { old, new ->
                        old.map { it.youtubeId } == new.map { it.youtubeId }
                    },
                seen,
                markedUnseenVideos,
                unseenCounts,
            ) { shown, _, _, _ ->
                shown
            }
            .filter { it.isNotEmpty() }
            .transformLatest { shown ->
                val ids = shown.map { it.youtubeId }.toSet()
                // What was marked here a moment ago, without waiting for the coordinator
                val marked =
                    synchronized(this@TaSeenVideos) {
                        pending.associateWith { true } + pendingUnseen.associateWith { false }
                    }
                emit(last + marked.filterKeys(ids::contains))
                val seen = seenAmong(shown)
                last = ids.associateWith { it in seen }
                emit(last)
            }
    }

    /**
     * Whether the coordinator gives the badges but can't take a seen mark back, so a video marked
     * unseen here still counts as seen there.
     */
    suspend fun unseenStaysHere(): Boolean =
        try {
            coordinatorApi.isConfigured &&
                coordinatorApi.has(SEEN) &&
                !coordinatorApi.has(CoordinatorFeature.SEEN_UNMARK)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    /**
     * Asks the coordinator for every channel's unseen count, sending what's waiting first. Returns
     * false when it can't give them, and [unseenCounts] is then null.
     */
    suspend fun refreshCounts(): Boolean {
        val counts =
            try {
                if (!coordinatorApi.isConfigured || !coordinatorApi.has(SEEN)) {
                    null
                } else {
                    send()
                    coordinatorApi.getSeenChannels().channels.associate {
                        it.channelId to it.unseen
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "The coordinator couldn't give the unseen counts")
                null
            }
        _unseenCounts.value = counts?.filterValues { it > 0 }
        return counts != null
    }

    /**
     * Sends the marks not yet told to the coordinator, and, the first time it has seen videos,
     * every video this phone marked before, so none are lost. True when it's all there.
     */
    private suspend fun send(): Boolean = sendLock.withLock {
        try {
            if (!coordinatorApi.isConfigured || !coordinatorApi.has(SEEN)) {
                return@withLock false
            }
            val first = !prefs.getBoolean(KEY_SENT_ALL, false)
            val opened = synchronized(this) { if (first) order + pending else pending }
            if (opened.isNotEmpty()) {
                coordinatorApi.markSeen(opened)
                synchronized(this) {
                    pending = pending - opened.toSet()
                    keep()
                }
            }
            if (first) prefs.edit().putBoolean(KEY_SENT_ALL, true).apply()
            // Those marked unseen wait for a coordinator that can take a seen mark back
            val unseen = synchronized(this) { pendingUnseen }
            if (unseen.isNotEmpty() && coordinatorApi.has(CoordinatorFeature.SEEN_UNMARK)) {
                coordinatorApi.markUnseen(unseen)
                synchronized(this) {
                    pendingUnseen = pendingUnseen - unseen.toSet()
                    keep()
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not tell the coordinator which videos were seen")
            false
        }
    }

    private fun readList(key: String): List<String> =
        prefs.getString(key, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    private companion object {
        const val PREFS_NAME = "ta_seen_videos"
        const val KEY_SINCE = "since"
        const val KEY_IDS = "ids"
        const val KEY_PENDING = "pending"
        const val KEY_SENT_ALL = "sent_all"
        const val KEY_MARKED_UNSEEN = "marked_unseen"
        const val KEY_PENDING_UNSEEN = "pending_unseen"
        const val MAX_IDS = 5000
        const val SEEN = CoordinatorFeature.SEEN_VIDEOS
    }
}
