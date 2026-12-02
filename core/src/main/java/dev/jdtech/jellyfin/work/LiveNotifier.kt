package dev.jdtech.jellyfin.work

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorEvent
import dev.jdtech.jellyfin.coordinator.CoordinatorEventType
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Notifications from the media coordinator's events while the app is in the foreground, so they
 * come as they happen rather than at the next check every 15 minutes: YouTube's bot detection
 * stopping a TubeArchivist task (`ta_blocked`), and new episodes and movies in Jellyfin
 * (`jellyfin_item_added`). Each shares its list of what was told with its check, so nothing is told
 * twice, and each follows its switch in Settings. While the app is closed the checks go on as
 * before, until the coordinator can push to the phone.
 *
 * Events from more than a day ago, which come when the app opens after a while, are only
 * remembered.
 */
class LiveNotifier(
    private val context: Context,
    private val streams: ServerStreams,
    private val appPreferences: AppPreferences,
    private val taApi: TaApi,
) {
    private val lock = Mutex()
    private val waiting = mutableListOf<Pair<String, NewItem>>()

    /** Follows the coordinator until cancelled, as the app leaves the foreground. */
    suspend fun run(): Unit = coroutineScope {
        var telling: Job? = null
        streams.coordinator.collect { update ->
            val event = (update as? CoordinatorUpdate.Event)?.event ?: return@collect
            val waits =
                withContext(Dispatchers.IO) {
                    when (event.type) {
                        CoordinatorEventType.TA_BLOCKED -> {
                            botStopped(event)
                            false
                        }
                        CoordinatorEventType.JELLYFIN_ITEM_ADDED -> itemAdded(event)
                        else -> false
                    }
                }
            // A season or a batch of downloads comes as many events: told as one
            if (waits && telling?.isActive != true) {
                telling = launch {
                    // Until nothing is left, so one that came while telling isn't left waiting
                    do {
                        delay(GATHER_MS)
                        withContext(Dispatchers.IO) { tellWaiting() }
                    } while (lock.withLock { waiting.isNotEmpty() })
                }
            }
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

    /** True when the item waits to be told. */
    private suspend fun itemAdded(event: CoordinatorEvent): Boolean {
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
        lock.withLock {
            waiting +=
                id to
                    NewItem(
                        episode = episode,
                        name = item.name.orEmpty(),
                        seriesName = item.series,
                        seasonNumber = item.season,
                        episodeNumber = item.episode,
                    )
        }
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
