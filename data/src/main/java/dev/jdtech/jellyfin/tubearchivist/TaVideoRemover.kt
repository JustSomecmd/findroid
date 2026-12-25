package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import timber.log.Timber

/** How many deleted videos are on TubeArchivist's ignore list now, and how many aren't yet. */
data class TaIgnored(val added: Int, val missing: Int)

/**
 * Deletes videos from TubeArchivist, and has them ignored when they're not to be downloaded again.
 *
 * It isn't tied to the page that asks: leaving it once dropped what was still to be asked for. And
 * as TubeArchivist puts a video on its ignore list in the background, and only once YouTube gives
 * it the video's details, this looks whether it's there. One that isn't is asked for again, also
 * the next times the app starts.
 */
class TaVideoRemover(context: Context, private val taApi: TaApi) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The videos that aren't known to be ignored yet, with how often the app started since
    private val waiting = context.getSharedPreferences("ta_ignore", Context.MODE_PRIVATE)

    private val _ignored = Channel<TaIgnored>(Channel.BUFFERED)
    /** What came of ignoring deleted videos, for the app to say wherever it is by then. */
    val ignored = _ignored.receiveAsFlow()

    init {
        val earlier = waiting.all.keys.toList()
        if (earlier.isNotEmpty()) {
            scope.launch {
                delay(START_DELAY)
                askAgain(earlier)
            }
        }
    }

    /**
     * Deletes the videos, and with [ignore] keeps them from being downloaded again. Returns once
     * they're deleted; [ignored] tells about the rest. Throws at the first that can't be deleted.
     */
    suspend fun delete(videoIds: Collection<String>, ignore: Boolean) {
        scope
            .async {
                val deleted = mutableListOf<String>()
                try {
                    for (videoId in videoIds) {
                        if (ignore) waiting.edit().putInt(videoId, 0).commit()
                        delete(videoId, ignore)
                        deleted += videoId
                    }
                } finally {
                    if (ignore && deleted.isNotEmpty()) scope.launch { ignore(deleted) }
                }
            }
            .await()
    }

    private suspend fun delete(videoId: String, ignore: Boolean) {
        try {
            taApi.deleteVideo(videoId, ignore)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // An answer that didn't come in time can still have deleted it
            val gone = e is IOException && isGone(videoId)
            if (!gone) {
                forget(videoId)
                throw e
            }
        }
        if (ignore) ask(videoId)
    }

    private suspend fun isGone(videoId: String): Boolean =
        try {
            taApi.getVideo(videoId)
            false
        } catch (e: TaApiException) {
            e.code == NOT_FOUND
        } catch (_: IOException) {
            false
        }

    /** Asks for the video to be ignored. When it doesn't get through, it's asked again later. */
    private suspend fun ask(videoId: String) {
        try {
            taApi.ignoreVideo(videoId)
        } catch (e: IOException) {
            Timber.w(e, "Could not ask TubeArchivist to ignore $videoId")
        }
    }

    private suspend fun ignore(videoIds: List<String>) {
        var left = taApi.waitUntilIgnored(videoIds)
        if (left.isNotEmpty()) {
            left.forEach { ask(it) }
            left = taApi.waitUntilIgnored(left)
        }
        (videoIds - left).forEach(::forget)
        _ignored.send(TaIgnored(videoIds.size - left.size, left.size))
    }

    /** For videos deleted before the app was last closed. */
    private suspend fun askAgain(videoIds: List<String>) {
        if (!taApi.isConfigured || !taApi.isOnline) return
        val missing = mutableListOf<String>()
        for (videoId in videoIds) {
            val starts = waiting.getInt(videoId, 0) + 1
            try {
                when {
                    // Ignored by now, or wanted after all
                    taApi.getDownload(videoId) != null || !isMissing(videoId) -> forget(videoId)
                    starts > MOST_STARTS -> forget(videoId)
                    else -> {
                        waiting.edit().putInt(videoId, starts).apply()
                        ask(videoId)
                        missing += videoId
                    }
                }
            } catch (e: IOException) {
                Timber.w(e, "Could not look for $videoId on the ignore list")
            }
        }
        if (missing.isEmpty()) return
        (missing - taApi.waitUntilIgnored(missing, takeFromQueue = false)).forEach(::forget)
    }

    private suspend fun isMissing(videoId: String): Boolean =
        try {
            taApi.getVideo(videoId)
            false
        } catch (e: TaApiException) {
            if (e.code != NOT_FOUND) throw e
            true
        }

    private fun forget(videoId: String) = waiting.edit().remove(videoId).apply()

    private companion object {
        val START_DELAY = 20.seconds
        const val MOST_STARTS = 10
        const val NOT_FOUND = 404
    }
}
