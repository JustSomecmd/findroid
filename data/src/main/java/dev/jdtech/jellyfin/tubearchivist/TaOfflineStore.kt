package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.jrwi.JrwiProgressStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import timber.log.Timber

/** What TubeArchivist knows about a downloaded video, kept for when there is no connection. */
@Serializable
data class TaOfflineEntry(
    val itemId: String,
    val video: TaVideo,
    val comments: List<TaComment> = emptyList(),
)

/** What's kept of a downloaded video but for its comments, which only its page needs. */
@Serializable private data class KeptDetails(val itemId: String, val video: TaVideo)

/**
 * Keeps TubeArchivist's details of downloaded videos (description, comments, SponsorBlock segments)
 * on the phone, and progress made without a connection until it can be sent.
 */
class TaOfflineStore(
    context: Context,
    private val taApi: TaApi,
    private val lookup: TaJellyfinLookup,
    private val database: ServerDatabaseDao,
    private val progressSync: CoordinatorProgressSync,
) {
    private val dir = File(context.filesDir, "tubearchivist")
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val flushLock = Mutex()

    // Read once each, as the lists of what's on the phone ask for every one again and again
    private val details = ConcurrentHashMap<String, KeptDetails>()

    /** The TubeArchivist video ID of a downloaded Jellyfin item, if its details were saved. */
    fun videoIdForItem(itemId: UUID): String? =
        prefs.getString(itemKey(itemId), null)?.takeIf { it.isNotEmpty() }

    suspend fun load(videoId: String): TaOfflineEntry? =
        withContext(Dispatchers.IO) {
            val file = file(videoId)
            if (!file.exists()) return@withContext null
            try {
                taApi.json.decodeFromString(TaOfflineEntry.serializer(), file.readText())
            } catch (e: Exception) {
                Timber.w(e, "Could not read saved TubeArchivist details")
                null
            }
        }

    /** The saved details of a video downloaded to the phone, if it was. */
    fun savedVideo(videoId: String): TaVideo? = keptDetails(videoId)?.video

    /** The Jellyfin item of a video downloaded to the phone, if it was. */
    fun savedItemId(videoId: String): UUID? =
        keptDetails(videoId)?.itemId?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    private fun keptDetails(videoId: String): KeptDetails? {
        details[videoId]?.let {
            return it
        }
        val file = file(videoId)
        if (!file.exists()) return null
        return try {
            taApi.json.decodeFromString(KeptDetails.serializer(), file.readText()).also {
                details[videoId] = it
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not read saved TubeArchivist details")
            null
        }
    }

    /** Every video whose details are kept. */
    fun savedVideoIds(): List<String> =
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(DETAILS_SUFFIX) }
            ?.map { it.name.removeSuffix(DETAILS_SUFFIX) }
            .orEmpty()

    /**
     * Saves TubeArchivist's details of a downloaded Jellyfin item. Items that aren't from
     * TubeArchivist are remembered as such, so they aren't looked up again.
     */
    suspend fun saveForDownload(itemId: UUID) {
        withContext(Dispatchers.IO) {
            if (!taApi.isConfigured) return@withContext
            val videoId = lookup.videoIdForItem(itemId)
            if (videoId == null) {
                prefs.edit().putString(itemKey(itemId), "").apply()
                return@withContext
            }
            val video = taApi.getVideo(videoId)
            val comments =
                try {
                    taApi.getComments(videoId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            dir.mkdirs()
            val entry =
                TaOfflineEntry(itemId = itemId.toString(), video = video, comments = comments)
            file(videoId).writeText(taApi.json.encodeToString(TaOfflineEntry.serializer(), entry))
            details[videoId] = KeptDetails(entry.itemId, video)
            prefs.edit().putString(itemKey(itemId), videoId).apply()
        }
    }

    /** Forgets a download's details when it is deleted. */
    fun delete(itemId: UUID) {
        val videoId = videoIdForItem(itemId)
        prefs.edit().remove(itemKey(itemId)).apply()
        videoId?.let {
            file(it).delete()
            details.remove(it)
        }
    }

    /** Whether any place or mark made on the phone still waits to be sent. */
    val waits: Boolean
        get() =
            prefs.all.keys.any { it.startsWith(PROGRESS_PREFIX) || it.startsWith(MARK_PREFIX) }

    /** Whether a place or mark made on the phone for [videoId] still waits to be sent. */
    fun hasPendingProgress(videoId: String): Boolean =
        prefs.contains(PROGRESS_PREFIX + videoId) || prefs.contains(MARK_PREFIX + videoId)

    /** When the place that still waits to be sent was made, as an ISO time, or null for none. */
    fun pendingProgressTime(videoId: String): String? =
        prefs.getString(PROGRESS_TIME_PREFIX + videoId, null)

    /**
     * Keeps a position that couldn't be sent, to send later with the time it was made, so the
     * coordinator can tell it from a newer save on another device.
     */
    fun addPendingProgress(videoId: String, seconds: Double) {
        val edit =
            prefs
                .edit()
                .putFloat(PROGRESS_PREFIX + videoId, seconds.toFloat())
                .putString(PROGRESS_TIME_PREFIX + videoId, JrwiProgressStore.now())
        // Played again since it was marked watched by hand
        if (prefs.getBoolean(MARK_PREFIX + videoId, false)) {
            edit.remove(MARK_PREFIX + videoId).remove(MARK_TIME_PREFIX + videoId)
        }
        edit.apply()
    }

    /**
     * Keeps a video marked [watched] or not by hand without a connection, to send later. A place
     * kept before it goes, as the video is done with, or starts over.
     */
    fun addPendingMark(videoId: String, watched: Boolean) {
        prefs
            .edit()
            .putBoolean(MARK_PREFIX + videoId, watched)
            .putString(MARK_TIME_PREFIX + videoId, JrwiProgressStore.now())
            .remove(PROGRESS_PREFIX + videoId)
            .remove(PROGRESS_TIME_PREFIX + videoId)
            .apply()
    }

    /** A video marked by hand without a connection, and when. */
    private class PendingMark(val videoId: String, val watched: Boolean, val made: String?)

    private fun pendingMarks(): List<PendingMark> =
        prefs.all
            .filterKeys { it.startsWith(MARK_PREFIX) }
            .mapNotNull { (key, value) ->
                val videoId = key.removePrefix(MARK_PREFIX)
                (value as? Boolean)?.let {
                    PendingMark(videoId, it, prefs.getString(MARK_TIME_PREFIX + videoId, null))
                }
            }

    private fun clear(mark: PendingMark) {
        // Marked otherwise while it was sent: that one goes next time
        if (prefs.getString(MARK_TIME_PREFIX + mark.videoId, null) != mark.made) return
        prefs
            .edit()
            .remove(MARK_PREFIX + mark.videoId)
            .remove(MARK_TIME_PREFIX + mark.videoId)
            .apply()
    }

    /** How far a video was played without a connection, and when. */
    private class PendingPlace(val videoId: String, val seconds: Double, val made: String?)

    private fun pendingPlaces(): List<PendingPlace> =
        prefs.all
            .filterKeys { it.startsWith(PROGRESS_PREFIX) }
            .mapNotNull { (key, value) ->
                val videoId = key.removePrefix(PROGRESS_PREFIX)
                (value as? Float)?.let {
                    PendingPlace(videoId, it.toDouble(), pendingProgressTime(videoId))
                }
            }

    private fun clear(place: PendingPlace) {
        // Played on while it was sent: that place goes next time
        if (pendingProgressTime(place.videoId) != place.made) return
        clearPendingProgress(place.videoId)
    }

    fun clearPendingProgress(videoId: String) {
        prefs
            .edit()
            .remove(PROGRESS_PREFIX + videoId)
            .remove(PROGRESS_TIME_PREFIX + videoId)
            .apply()
    }

    /**
     * Sends progress that was kept while offline, and saves the details of downloads made before
     * this existed. Does nothing when TubeArchivist can't be reached.
     */
    suspend fun sync() {
        if (!flushPendingProgress()) return
        saveEarlierDownloads()
    }

    /**
     * Sends the marks and places that were kept while offline, so TubeArchivist has the newest: to
     * TubeArchivist itself, or to the coordinator while it writes progress (phase 3), with the time
     * each was made. Returns false when it can't be reached.
     */
    suspend fun flushPendingProgress(): Boolean {
        if (!taApi.isConfigured || !taApi.isOnline) return false
        if (!progressSync.appWrites()) return flushToCoordinator()
        return flushLock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    // The marks first: a place made since then is newer
                    for (mark in pendingMarks()) {
                        val sent =
                            sent(mark.videoId, seconds = null, mark.watched) {
                                taApi.setWatched(mark.videoId, mark.watched)
                            }
                        if (sent) clear(mark)
                    }
                    for (place in pendingPlaces()) {
                        val sent =
                            sent(place.videoId, place.seconds, watched = null) {
                                taApi.postProgress(place.videoId, place.seconds)
                            }
                        if (sent) clear(place)
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    Timber.w(e, "TubeArchivist can't be reached, sending progress later")
                    false
                }
            }
        }
    }

    /**
     * Sends a place or mark to TubeArchivist with [send]. True once that's done with, also when the
     * video is gone from it; one it answers with another error stays for later.
     */
    private suspend fun sent(
        videoId: String,
        seconds: Double?,
        watched: Boolean?,
        send: suspend () -> Unit,
    ): Boolean =
        try {
            progressSync.wrote(
                CoordinatorWriteTarget.TUBEARCHIVIST,
                videoId,
                seconds,
                watched,
                write = send,
            )
            true
        } catch (e: TaApiException) {
            e.code == NOT_FOUND
        }

    private suspend fun flushToCoordinator(): Boolean = flushLock.withLock {
        withContext(Dispatchers.IO) {
            for (mark in pendingMarks()) {
                progressSync.save(
                    youtubeId = mark.videoId,
                    positionSeconds = 0.0,
                    finished = mark.watched,
                    updatedAt = mark.made,
                ) ?: return@withContext false
                clear(mark)
            }
            for (place in pendingPlaces()) {
                progressSync.save(
                    youtubeId = place.videoId,
                    positionSeconds = place.seconds,
                    updatedAt = place.made,
                ) ?: return@withContext false
                clear(place)
            }
            true
        }
    }

    private suspend fun saveEarlierDownloads() {
        withContext(Dispatchers.IO) {
            val unknown =
                database
                    .getEpisodes()
                    .filter { !prefs.contains(itemKey(it.id)) }
                    .take(BACKFILL_LIMIT)
            for (episode in unknown) {
                try {
                    saveForDownload(episode.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TaApiException) {
                    // Not in TubeArchivist (any more), so not looked up again
                    prefs.edit().putString(itemKey(episode.id), "").apply()
                } catch (e: Exception) {
                    Timber.w(e, "Could not save TubeArchivist details of a download")
                    return@withContext
                }
            }
        }
    }

    private fun file(videoId: String) = File(dir, videoId + DETAILS_SUFFIX)

    private fun itemKey(itemId: UUID) = ITEM_PREFIX + itemId

    companion object {
        private const val PREFS_NAME = "tubearchivist_offline"
        private const val DETAILS_SUFFIX = ".json"
        private const val ITEM_PREFIX = "item_"
        private const val PROGRESS_PREFIX = "progress_"
        private const val PROGRESS_TIME_PREFIX = "progresstime_"
        private const val MARK_PREFIX = "mark_"
        private const val MARK_TIME_PREFIX = "marktime_"
        private const val NOT_FOUND = 404
        // Downloads from before this was added, looked up per start
        private const val BACKFILL_LIMIT = 50
    }
}
