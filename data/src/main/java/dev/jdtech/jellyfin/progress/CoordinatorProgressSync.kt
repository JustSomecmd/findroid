package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorProgress
import dev.jdtech.jellyfin.coordinator.CoordinatorProgressWrite
import dev.jdtech.jellyfin.coordinator.CoordinatorProgressWrites
import dev.jdtech.jellyfin.coordinator.CoordinatorWatchedRule
import dev.jdtech.jellyfin.jrwi.JrwiProgressStore
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * The phone's side of the coordinator's phase 3 (contract v0.4 to v0.6): who writes progress, the
 * saves the coordinator keeps, and the comparison of the phone's own writes with the coordinator's.
 *
 * - **Saves:** every place in a TubeArchivist video, and in Jellyfin's own movies and episodes,
 *   goes to the coordinator too while it lists `progress`, whatever it does with them. JRWI
 *   episodes are saved to the archiver only, as before; the coordinator copies them on.
 * - **Who writes:** the phone goes on writing to TubeArchivist and Jellyfin itself, and copying
 *   JRWI places there, until the coordinator's `progress_writes` is `on`. Then it leaves all of
 *   that to the coordinator ([appWrites] is false). Play sessions in Jellyfin are always reported,
 *   as converted streams need them.
 * - **The comparison:** while the coordinator lists `progress_compare` and isn't writing, each
 *   write the phone makes itself is reported, in batches, so the user can set the two side by side.
 */
class CoordinatorProgressSync(private val coordinatorApi: CoordinatorApi) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val waiting = mutableListOf<CoordinatorProgressWrite>()
    private var flushing: Job? = null

    /**
     * Whether the phone writes progress to TubeArchivist and Jellyfin itself: always, unless the
     * coordinator says it does (`progress_writes` `on`). Read with the coordinator's ping; a player
     * asks with [fresh] as it opens, and the coordinator's stream changes it at once.
     */
    suspend fun appWrites(fresh: Boolean = false): Boolean =
        !coordinatorApi.isConfigured || !coordinatorApi.writesProgress(fresh)

    /** Whether the coordinator takes saves (`progress`). */
    suspend fun takesSaves(): Boolean =
        coordinatorApi.isConfigured && coordinatorApi.has(CoordinatorFeature.PROGRESS)

    /**
     * The coordinator's own rule for when TubeArchivist videos count as watched (v0.15), or null
     * when it isn't set up, has none (older than 0.20.0) or can't be reached. From the kept ping,
     * which a `watched_rule_changed` event on the stream changes at once.
     */
    suspend fun watchedRule(fresh: Boolean = false): CoordinatorWatchedRule? =
        if (!coordinatorApi.isConfigured) {
            null
        } else {
            try {
                coordinatorApi.watchedRule(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

    /** The rule with who changed it last and when, asked of the coordinator (v0.15). */
    suspend fun getWatchedRule(): CoordinatorWatchedRule = coordinatorApi.getWatchedRule()

    /** Changes the coordinator's watched rule for TubeArchivist videos (v0.15). */
    suspend fun setWatchedRule(
        leftSeconds: Double?,
        shortPercent: Double?,
    ): CoordinatorWatchedRule = coordinatorApi.setWatchedRule(leftSeconds, shortPercent)

    /**
     * Sends a place in a TubeArchivist video ([youtubeId]) or in one of Jellyfin's own items
     * ([jellyfinItem]) to the coordinator. Null when it doesn't take saves or can't be reached; it
     * never throws, as the phone's own writes and queues carry on regardless.
     */
    suspend fun save(
        youtubeId: String? = null,
        jellyfinItem: UUID? = null,
        positionSeconds: Double,
        durationSeconds: Double? = null,
        player: String? = null,
        finished: Boolean? = null,
        updatedAt: String? = null,
    ): CoordinatorProgress? {
        if (!takesSaves()) return null
        return try {
            coordinatorApi.saveProgress(
                youtubeId = youtubeId,
                jellyfinId = if (youtubeId == null) jellyfinItem?.let(::jellyfinId) else null,
                position = positionSeconds.coerceAtLeast(0.0),
                duration = durationSeconds?.takeIf { it > 0 },
                player = player,
                updatedAt = updatedAt,
                finished = finished,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not save the place with the coordinator")
            null
        }
    }

    /** [save], without waiting for it. */
    fun saveLater(
        youtubeId: String? = null,
        jellyfinItem: UUID? = null,
        positionSeconds: Double,
        durationSeconds: Double? = null,
        player: String? = null,
        finished: Boolean? = null,
    ) {
        scope.launch {
            save(youtubeId, jellyfinItem, positionSeconds, durationSeconds, player, finished)
        }
    }

    /**
     * The places the coordinator keeps for a TubeArchivist video or a Jellyfin item, with the
     * device and player that saved them; null when it doesn't take saves or can't be reached.
     */
    suspend fun kept(youtubeId: String? = null, jellyfinItem: UUID? = null): CoordinatorProgress? {
        if (!takesSaves()) return null
        return try {
            coordinatorApi
                .getProgress(
                    youtubeIds = listOfNotNull(youtubeId),
                    jellyfinIds =
                        if (youtubeId == null) listOfNotNull(jellyfinItem?.let(::jellyfinId))
                        else emptyList(),
                )
                .firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the coordinator for the place")
            null
        }
    }

    /**
     * The coordinator's Continue watching, last played first, while it writes progress (phase 3),
     * or null for TubeArchivist's own list. Only videos that aren't finished are in it. Each has
     * TubeArchivist's video when the coordinator gives it (`video_objects`, contract v0.14), so
     * only the others are asked of TubeArchivist.
     */
    suspend fun continueOrder(): List<ContinueVideo>? {
        if (!coordinatorApi.isConfigured || !coordinatorApi.writesProgress()) return null
        return try {
            val withVideos = coordinatorApi.has(CoordinatorFeature.VIDEO_OBJECTS)
            val entries = coordinatorApi.getContinue(limit = CONTINUE_MAX, video = withVideos)
            entries.mapNotNull { entry ->
                entry.youtubeId?.let { ContinueVideo(it, playedAt(entry.updatedAt), entry.video) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not get Continue watching from the coordinator")
            null
        }
    }

    private fun playedAt(updatedAt: String?): Long? =
        try {
            updatedAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
        } catch (_: DateTimeParseException) {
            null
        }

    /**
     * Makes a write of the phone's own with [write], and notes it for the comparison: [target] is a
     * `CoordinatorWriteTarget` name, [id] what it writes to, [played] what was playing when that's
     * something else (a JRWI post whose place is copied, say). A write that fails is noted with the
     * server's answer, and its exception is thrown on.
     */
    suspend fun <T> wrote(
        target: String,
        id: String,
        positionSeconds: Double?,
        watched: Boolean?,
        player: String? = null,
        played: String? = null,
        write: suspend () -> T,
    ): T {
        val at = JrwiProgressStore.now()
        try {
            val result = write()
            note(CoordinatorProgressWrite(target, id, at, positionSeconds, watched, player, played))
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            note(
                CoordinatorProgressWrite(
                    target,
                    id,
                    at,
                    positionSeconds,
                    watched,
                    player,
                    played,
                    ok = false,
                    error = (e.message ?: e.javaClass.simpleName).take(ERROR_MAX),
                )
            )
            throw e
        }
    }

    private fun note(write: CoordinatorProgressWrite) {
        scope.launch {
            val now = lock.withLock {
                if (waiting.size >= KEPT_MAX) waiting.removeAt(0)
                waiting += write
                waiting.size >= SEND_AT
            }
            if (now) flush() else flushSoon()
        }
    }

    private fun flushSoon() {
        if (flushing?.isActive == true) return
        flushing = scope.launch {
            delay(FLUSH_AFTER_MS)
            flush()
        }
    }

    /** Sends the writes noted so far, when the coordinator compares; kept for later if it can't. */
    suspend fun flush() {
        val batch = lock.withLock { waiting.toList() }
        if (batch.isEmpty()) return
        val compares =
            try {
                coordinatorApi.isConfigured &&
                    coordinatorApi.has(CoordinatorFeature.PROGRESS_COMPARE) &&
                    coordinatorApi.progressWrites() != CoordinatorProgressWrites.ON
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!compares) {
            // Nothing to compare with: not kept
            lock.withLock { waiting.removeAll(batch.toSet()) }
            return
        }
        try {
            coordinatorApi.reportWrites(batch)
            lock.withLock { waiting.removeAll(batch.toSet()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Sent with the next ones; at most KEPT_MAX are held
            Timber.w(e, "Could not report the phone's progress writes")
        }
    }

    private companion object {
        const val SEND_AT = 50
        const val KEPT_MAX = 1000
        const val FLUSH_AFTER_MS = 60_000L
        const val ERROR_MAX = 300
        const val CONTINUE_MAX = 50
    }
}

/** A video on the coordinator's Continue watching, last played at [playedAt] in milliseconds. */
data class ContinueVideo(val videoId: String, val playedAt: Long?, val video: TaVideo?)
