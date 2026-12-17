package dev.jdtech.jellyfin.work

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorEvent
import dev.jdtech.jellyfin.coordinator.CoordinatorEventType
import dev.jdtech.jellyfin.coordinator.CoordinatorPushMessage
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.held.HeldEvents
import dev.jdtech.jellyfin.push.PushTestNotice
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Notifications from the media coordinator's events, as they happen rather than at the next check
 * every 15 minutes: YouTube's bot detection stopping a TubeArchivist task (`ta_blocked`), new
 * episodes and movies in Jellyfin (`jellyfin_item_added`), and TubeArchivist videos found removed
 * from YouTube (`video_removed`, with no check of its own). The events come from the stream while
 * the app is in the foreground ([run]) and from UnifiedPush while it isn't ([pushed]); an event
 * that comes both ways is told once. Each shares its list of what was told with its check, so
 * nothing is told twice, and each follows its switch in Settings.
 *
 * Events from more than a day ago, which come when the app opens after a while, are only
 * remembered.
 */
class LiveNotifier(
    private val context: Context,
    private val streams: ServerStreams,
    private val appPreferences: AppPreferences,
    private val taApi: TaApi,
    private val coordinatorApi: CoordinatorApi,
) {
    private val lock = Mutex()
    private val waiting = mutableListOf<Pair<String, NewItem>>()
    // The events handled lately, by ID, as the stream and a push can bring the same one
    private val handled = ArrayDeque<Long>()
    // Outlives the stream's collection, so items gathered as the app closes are still told
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var telling: Job? = null

    /** Follows the coordinator's stream until cancelled, as the app leaves the foreground. */
    suspend fun run() {
        streams.coordinator.collect { update ->
            val event = (update as? CoordinatorUpdate.Event)?.event ?: return@collect
            withContext(Dispatchers.IO) { handle(event) }
        }
    }

    /** A push message's decrypted content, from the push service. */
    fun pushed(content: ByteArray) {
        when (val message = coordinatorApi.readPushMessage(content)) {
            is CoordinatorPushMessage.Test -> scope.launch { PushTestNotice.show(context) }
            is CoordinatorPushMessage.Event -> scope.launch { handle(whole(message.event)) }
            null -> Unit
        }
    }

    // A pushed event cut to fit in a message, read whole from the coordinator when it can be
    private suspend fun whole(event: CoordinatorEvent): CoordinatorEvent {
        if (!event.cut) return event
        return try {
            coordinatorApi.getEvents(after = event.id - 1, limit = 1).events.firstOrNull {
                it.id == event.id
            } ?: event
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            event
        }
    }

    private suspend fun handle(event: CoordinatorEvent) {
        val waits = lock.withLock {
            if (event.id in handled) return
            handled.addLast(event.id)
            if (handled.size > HANDLED_KEPT) handled.removeFirst()
            when (event.type) {
                CoordinatorEventType.TA_BLOCKED -> {
                    botStopped(event)
                    false
                }
                CoordinatorEventType.JELLYFIN_ITEM_ADDED -> itemAdded(event)
                CoordinatorEventType.VIDEO_REMOVED -> {
                    videoRemoved(event)
                    false
                }
                // A copy this phone holds changed: the app swaps it or fetches it again
                CoordinatorEventType.HELD_VIDEO_HANDED_OVER,
                CoordinatorEventType.HELD_TRANSCRIPT_CHANGED -> {
                    HeldEvents.told(event)
                    false
                }
                else -> false
            }
        }
        // A season or a batch of downloads comes as many events: told as one
        if (waits) startTelling()
    }

    private suspend fun startTelling() = lock.withLock {
        if (telling?.isActive == true) return@withLock
        telling = scope.launch {
            // Until nothing is left, so one that came while telling isn't left waiting
            do {
                delay(GATHER_MS)
                tellWaiting()
            } while (lock.withLock { waiting.isNotEmpty() })
        }
    }

    private fun botStopped(event: CoordinatorEvent) {
        val stop = event.taBlocked ?: return
        // The same list as the check's, kept by TubeArchivist's address
        val key = taApi.baseUrl ?: return
        if (stop.taskId in TaBotNotice.seen(context, key)) return
        TaBotNotice.remember(context, key, listOf(stop.taskId))
        if (!appPreferences.getValue(appPreferences.tubeArchivistBotNotifications)) return
        if (isOld(event.at)) return
        TaBotNotice.show(
            context,
            stop.label ?: TaBotNotice.taskLabel(context, stop.name),
            TaBotNotice.finishedAt(stop.dateDone),
        )
    }

    private fun videoRemoved(event: CoordinatorEvent) {
        val video = event.removed ?: return
        if (!appPreferences.getValue(appPreferences.taRemovedNotifications)) return
        if (isOld(event.at)) return
        RemovedVideoNotice.show(context, video)
    }

    /** True when the item waits to be told. */
    private fun itemAdded(event: CoordinatorEvent): Boolean {
        val item = event.jellyfinItem ?: return false
        val episode =
            when (item.type) {
                "Episode" -> true
                "Movie" -> false
                // The check tells of episodes and movies only
                else -> return false
            }
        val id = uuidForm(item.jellyfinId)
        if (NewItemNotice.isKnown(context, id)) return false
        NewItemNotice.remember(context, listOf(id))
        if (!appPreferences.getValue(appPreferences.newItemNotifications)) return false
        if (appPreferences.getValue(appPreferences.offlineMode)) return false
        if (isOld(event.at)) return false
        // Called under the lock
        waiting +=
            id to
                NewItem(
                    episode = episode,
                    name = item.name.orEmpty(),
                    seriesName = item.series,
                    seasonNumber = item.season,
                    episodeNumber = item.episode,
                )
        return true
    }

    private suspend fun tellWaiting() {
        val items = lock.withLock { waiting.toList().also { waiting.clear() } }
        if (items.isEmpty()) return
        // Newest first, as the check lists them
        NewItemNotice.show(context, appPreferences, items.map { it.second }.reversed())
    }

    private fun isOld(at: String?): Boolean {
        at ?: return false
        return try {
            OffsetDateTime.parse(at).toInstant().toEpochMilli() <
                System.currentTimeMillis() - OLD_MS
        } catch (_: DateTimeParseException) {
            false
        }
    }

    private companion object {
        // Gathering events that come together into one notification
        const val GATHER_MS = 10_000L
        const val OLD_MS = 24L * 60 * 60 * 1000
        const val HANDLED_KEPT = 500

        /**
         * Jellyfin's item ID as the Kotlin SDK writes it, with dashes, the way the check keeps
         * them; its REST API gives them without.
         */
        fun uuidForm(id: String): String {
            val hex = id.replace("-", "").lowercase()
            if (hex.length != 32) return id
            return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
                "${hex.substring(16, 20)}-${hex.substring(20)}"
        }
    }
}
