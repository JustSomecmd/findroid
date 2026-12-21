package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.coordinator.CoordinatorWatchedRule
import dev.jdtech.jellyfin.jrwi.JrwiApi
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * When something played counts as watched, for asking whether to delete its download, while the
 * coordinator keeps the places.
 *
 * A JRWI episode by the archive's rule, which decides it: at most `watched_left` seconds left, or
 * the last 5% of something shorter. Everything else by the coordinator's own rule for TubeArchivist
 * videos (v0.15), which can be changed from the app or the coordinator's Settings page, or by the
 * archive's with a coordinator older than 0.20.0. Without a coordinator, the app's own rule, 90% of
 * the way through.
 */
object PlayedRule {
    private const val OWN_PART = 0.9

    // The archive's last rule read, for when the archiver can't be reached
    @Volatile private var lastArchive: CoordinatorWatchedRule? = null

    /** The two rules, read as a player starts something. */
    data class Rules(val ta: CoordinatorWatchedRule?, val jrwi: CoordinatorWatchedRule?) {
        /** Whether [positionMs] of [durationMs] counts as watched, for a JRWI episode or not. */
        fun watched(positionMs: Long, durationMs: Long, jrwi: Boolean): Boolean =
            PlayedRule.watched(positionMs, durationMs, if (jrwi) this.jrwi else ta)
    }

    /** Before anything's read: the app's own rule. */
    val OWN = Rules(ta = null, jrwi = null)

    suspend fun read(progressSync: CoordinatorProgressSync, jrwiApi: JrwiApi): Rules {
        val coordinated =
            try {
                progressSync.takesSaves()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!coordinated) return OWN
        val archive = archiveRule(jrwiApi)
        return Rules(ta = progressSync.watchedRule() ?: archive, jrwi = archive)
    }

    /**
     * Whether [positionMs] of [durationMs] counts as watched by [rule], or by the app's own 90%
     * without one.
     */
    fun watched(positionMs: Long, durationMs: Long, rule: CoordinatorWatchedRule?): Boolean {
        if (durationMs <= 0) return false
        if (rule == null) return positionMs >= durationMs * OWN_PART
        return rule.isWatched(positionMs, durationMs)
    }

    // The archive's `watched_left` and 5%, as the archive decides; its default before any is read
    private suspend fun archiveRule(jrwiApi: JrwiApi): CoordinatorWatchedRule {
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
        read?.let { lastArchive = CoordinatorWatchedRule(leftSeconds = it) }
        return lastArchive ?: CoordinatorWatchedRule()
    }
}
