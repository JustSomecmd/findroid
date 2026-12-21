package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.jrwi.JrwiApi
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import timber.log.Timber

/**
 * When something played counts as watched for asking whether to delete its download.
 *
 * While the coordinator keeps the places, its rule: watched with at most `watched_left` seconds
 * left, or the last 5% of something shorter, and only the last second when `watched_left` is 0.
 * The coordinator takes `watched_left` from the archiver's settings and doesn't give it out yet, so
 * it's read from the archiver too, as each player opens: a change there counts from the next video
 * or episode opened. Without a coordinator, the app's own rule, 90% of the way through.
 */
object PlayedRule {
    // The archive's default, which the coordinator also goes by until it has read the archiver
    private const val DEFAULT_WATCHED_LEFT = 120.0

    private const val OWN_PART = 0.9

    // The last rule read, for when the archiver can't be reached
    @Volatile private var lastWatchedLeft: Double? = null

    /**
     * The seconds left at which something counts as watched, or null for the app's own 90% when no
     * coordinator keeps the places.
     */
    suspend fun watchedLeft(progressSync: CoordinatorProgressSync, jrwiApi: JrwiApi): Double? {
        val coordinated =
            try {
                progressSync.takesSaves()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!coordinated) return null
        val read =
            if (jrwiApi.isConfigured) {
                try {
                    jrwiApi.getPing().watchedLeft?.takeIf { it >= 0 }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not read the archive's watched rule")
                    null
                }
            } else {
                null
            }
        read?.let { lastWatchedLeft = it }
        return read ?: lastWatchedLeft ?: DEFAULT_WATCHED_LEFT
    }

    /** Whether [positionMs] of [durationMs] counts as watched by [watchedLeft]'s rule. */
    fun watched(positionMs: Long, durationMs: Long, watchedLeft: Double?): Boolean {
        if (durationMs <= 0) return false
        if (watchedLeft == null) return positionMs >= durationMs * OWN_PART
        val leftSeconds = (durationMs - positionMs) / 1000.0
        val lengthSeconds = durationMs / 1000.0
        val window = if (watchedLeft <= 0) 1.0 else min(watchedLeft, lengthSeconds * 0.05)
        return leftSeconds <= window
    }
}
