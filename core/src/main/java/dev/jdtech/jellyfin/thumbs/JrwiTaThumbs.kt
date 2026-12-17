package dev.jdtech.jellyfin.thumbs

import android.content.Context
import androidx.core.content.edit
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * TubeArchivist's thumbnail for a JRWI episode that TubeArchivist has, in place of the archive's,
 * which is the site's card-sized picture: YouTube's full-size thumbnail, as TubeArchivist keeps it.
 * Which episodes those are comes from the archive itself: an item whose video is its YouTube upload
 * (YouTube only, or handed over) and that TubeArchivist has (`size`, which the archiver reads from
 * TubeArchivist, or the hand-over, which needs TubeArchivist's copy). Each video's thumbnail
 * address is asked of TubeArchivist once and kept; one it doesn't have is asked again after a
 * while.
 */
class JrwiTaThumbs(
    context: Context,
    private val taApi: TaApi,
    private val appPreferences: AppPreferences,
) {
    private val prefs = context.getSharedPreferences("jrwi_ta_thumbs", Context.MODE_PRIVATE)
    private val known = ConcurrentHashMap<String, String>()
    // When a video TubeArchivist couldn't give was last asked about
    private val missing = ConcurrentHashMap<String, Long>()
    // A page of cards asks a few at a time
    private val asking = Semaphore(4)

    /** The YouTube video whose TubeArchivist thumbnail stands for [item], or null for none. */
    fun youtubeIdOf(item: JrwiItem): String? {
        val video = item.video ?: return null
        val id = video.youtubeId ?: video.handedOver?.youtubeId ?: return null
        return id.takeIf { video.handedOver != null || video.size != null }
    }

    /** The thumbnail's address on TubeArchivist, when it's been asked for before. */
    fun cached(youtubeId: String): String? =
        known[youtubeId] ?: prefs.getString(youtubeId, null)?.also { known[youtubeId] = it }

    /** The thumbnail's address on TubeArchivist, asked for when it isn't known yet. */
    suspend fun resolve(youtubeId: String): String? {
        cached(youtubeId)?.let {
            return it
        }
        if (!taApi.isConfigured || appPreferences.getValue(appPreferences.offlineMode)) return null
        missing[youtubeId]?.let { if (System.currentTimeMillis() - it < RETRY_MS) return null }
        return asking.withPermit {
            cached(youtubeId)
                ?: try {
                    withContext(Dispatchers.IO) { taApi.getVideo(youtubeId).thumbUrl }
                        ?.takeIf { it.isNotBlank() }
                        ?.also {
                            known[youtubeId] = it
                            prefs.edit { putString(youtubeId, it) }
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "No TubeArchivist thumbnail for %s", youtubeId)
                    missing[youtubeId] = System.currentTimeMillis()
                    null
                }
        }
    }

    private companion object {
        const val RETRY_MS = 6 * 60 * 60 * 1000L
    }
}
