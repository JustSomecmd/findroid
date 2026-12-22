package dev.jdtech.jellyfin.thumbs

import android.content.Context
import androidx.core.content.edit
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
 * address is asked for once and kept: of the media coordinator's link table first (contract v0.18),
 * the cards drawn together in one request, then of TubeArchivist for those it doesn't know. One
 * neither has is asked again after a while.
 */
class JrwiTaThumbs(
    context: Context,
    private val taApi: TaApi,
    private val coordinatorApi: CoordinatorApi,
    private val appPreferences: AppPreferences,
) {
    private val prefs = context.getSharedPreferences("jrwi_ta_thumbs", Context.MODE_PRIVATE)
    private val known = ConcurrentHashMap<String, String>()
    // When a video TubeArchivist couldn't give was last asked about
    private val missing = ConcurrentHashMap<String, Long>()
    // A page of cards asks a few at a time
    private val asking = Semaphore(4)

    // The videos waiting to be asked of the coordinator together, and the gathering under way
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val waiting = mutableMapOf<String, CompletableDeferred<String?>>()
    private var gathering: Job? = null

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
        fromCoordinator(youtubeId)?.let {
            keep(youtubeId, it)
            return it
        }
        return asking.withPermit {
            cached(youtubeId)
                ?: try {
                    withContext(Dispatchers.IO) { taApi.getVideo(youtubeId).thumbUrl }
                        ?.takeIf { it.isNotBlank() }
                        ?.also { keep(youtubeId, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "No TubeArchivist thumbnail for %s", youtubeId)
                    missing[youtubeId] = System.currentTimeMillis()
                    null
                }
        }
    }

    private fun keep(youtubeId: String, path: String) {
        known[youtubeId] = path
        prefs.edit { putString(youtubeId, path) }
    }

    /**
     * The thumbnail's path as the coordinator's link table has it, or null when it can't say. The
     * cards that ask within a moment of each other go in one request.
     */
    private suspend fun fromCoordinator(youtubeId: String): String? {
        if (!coordinatorApi.isConfigured) return null
        val answer =
            synchronized(waiting) {
                waiting.getOrPut(youtubeId) {
                    CompletableDeferred<String?>().also {
                        if (gathering == null) {
                            gathering = scope.launch {
                                delay(GATHER_MS)
                                askCoordinator()
                            }
                        }
                    }
                }
            }
        return answer.await()
    }

    private suspend fun askCoordinator() {
        val asked =
            synchronized(waiting) {
                gathering = null
                waiting.toMap().also { waiting.clear() }
            }
        val found =
            try {
                if (coordinatorApi.has(CoordinatorFeature.LINKS)) {
                    coordinatorApi
                        .getLinks(youtubeIds = asked.keys.toList())
                        .links
                        .mapNotNull { link ->
                            val id = link.asked.youtubeId ?: return@mapNotNull null
                            link.tubearchivist
                                ?.thumbUrl
                                ?.takeIf { it.isNotBlank() }
                                ?.let { id to it }
                        }
                        .toMap()
                } else {
                    emptyMap()
                }
            } catch (e: CancellationException) {
                asked.values.forEach { it.complete(null) }
                throw e
            } catch (e: Exception) {
                Timber.d(e, "The coordinator couldn't give the thumbnails")
                emptyMap()
            }
        asked.forEach { (id, answer) -> answer.complete(found[id]) }
    }

    private companion object {
        // How long the cards drawn together have to ask before the coordinator is asked
        const val GATHER_MS = 60L
        const val RETRY_MS = 6 * 60 * 60 * 1000L
    }
}
