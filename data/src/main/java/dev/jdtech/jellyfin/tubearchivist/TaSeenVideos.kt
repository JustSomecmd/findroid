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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Which TubeArchivist videos have been seen: those whose video page was opened.
 *
 * With a media coordinator that keeps seen videos (`seen_videos`), the account's list is the
 * coordinator's: each opened page is sent to it (queued while it can't be reached), and every
 * channel's unseen count comes from it in one request, as [unseenCounts], kept up to date by its
 * `seen_changed` events. Without one, the phone keeps its own list, where a video downloaded before
 * this was first used counts as seen, so a channel starts with nothing new rather than every video
 * it ever had.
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

    // Opened but not yet told to the coordinator
    private var pending: List<String> = readList(KEY_PENDING)

    private val _seen = MutableStateFlow(order.toSet())

    /** The IDs of the videos whose page was opened on this phone. */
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

    /** Notes that [youtubeId]'s video page was opened, here and on the coordinator. */
    fun markSeen(youtubeId: String) {
        synchronized(this) {
            if (youtubeId !in _seen.value) {
                order = (order + youtubeId).takeLast(MAX_IDS)
                prefs.edit().putString(KEY_IDS, order.joinToString("\n")).apply()
                _seen.value = order.toSet()
            }
            if (youtubeId !in pending) {
                pending = (pending + youtubeId).takeLast(MAX_IDS)
                prefs.edit().putString(KEY_PENDING, pending.joinToString("\n")).apply()
            }
        }
        scope.launch { if (send()) refreshCounts() }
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
     * Sends the videos opened but not yet told to the coordinator, and, the first time it has seen
     * videos, every video this phone marked before, so none are lost. True when it's all there.
     */
    private suspend fun send(): Boolean = sendLock.withLock {
        try {
            if (!coordinatorApi.isConfigured || !coordinatorApi.has(SEEN)) {
                return@withLock false
            }
            val first = !prefs.getBoolean(KEY_SENT_ALL, false)
            val waiting = synchronized(this) { if (first) order + pending else pending }
            if (waiting.isNotEmpty()) coordinatorApi.markSeen(waiting)
            synchronized(this) {
                pending = pending - waiting.toSet()
                prefs
                    .edit()
                    .putString(KEY_PENDING, pending.joinToString("\n"))
                    .putBoolean(KEY_SENT_ALL, true)
                    .apply()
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
        const val MAX_IDS = 5000
        const val SEEN = CoordinatorFeature.SEEN_VIDEOS
    }
}
