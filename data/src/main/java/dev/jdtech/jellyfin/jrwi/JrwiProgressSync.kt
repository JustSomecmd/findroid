package dev.jdtech.jellyfin.jrwi

import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.links.ServerLinks
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import timber.log.Timber

/** An episode's progress as just saved, for the item [itemId] in lists. */
data class JrwiProgressChange(val itemId: Long, val progress: JrwiProgress)

/**
 * Keeps the video and the audio of a JRWI episode on one position and one watched state, the way
 * the app keeps TubeArchivist and Jellyfin in step. The archiver keeps one record per episode and
 * reads and saves it through either version's post, each in its own timeline. The video's progress
 * also lives in Jellyfin (or in TubeArchivist, for videos only on YouTube), so playing the audio
 * hands its position on to there, moved by the offset between the two.
 *
 * Every save is also kept on the phone. One made without a connection waits there, and [sendLater]
 * arranges for it to be sent with the time it was made once the archiver can be reached.
 */
class JrwiProgressSync(
    private val jrwiApi: JrwiApi,
    private val lookup: JrwiJellyfinLookup,
    private val links: ServerLinks,
    private val progressSync: CoordinatorProgressSync,
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val store: JrwiProgressStore,
    private val sendLater: () -> Unit,
    private val repository: () -> JellyfinRepository,
) {
    private val showNames = ConcurrentHashMap<String, String>()

    private val _changes = MutableSharedFlow<JrwiProgressChange>(extraBufferCapacity = 16)

    /** Progress as it's saved from this app, so lists can update their marks. */
    val changes = _changes.asSharedFlow()

    /**
     * How far the episode was played, in the timeline of its video or, with [audio], its audio.
     * When the archiver can't be reached, what was last saved from this phone. Null without that
     * version, or when neither has anything.
     */
    suspend fun progress(item: JrwiItem, audio: Boolean): JrwiProgress? {
        val postId = (if (audio) item.audio?.postId else item.video?.postId) ?: return null
        return try {
            // A save that's still waiting goes first, so it isn't read over
            sendWaiting(item.id)
            jrwiApi.getProgress(postId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not get the progress of $postId")
            savedProgress(item, postId)
        }
    }

    /** What was last saved from this phone, moved to the timeline of the post [postId]. */
    private fun savedProgress(item: JrwiItem, postId: Long): JrwiProgress? {
        val saved = store.last(item.id) ?: return null
        if (saved.postId == postId) return saved
        val toAudio = postId == item.audio?.postId
        val position =
            when {
                saved.finished -> 0.0
                toAudio -> item.audioSeconds(saved.position)
                else -> item.videoSeconds(saved.position)
            }
        val duration = if (toAudio) item.audio?.duration else item.video?.duration
        return saved.copy(postId = postId, position = position, duration = duration)
    }

    /**
     * Sends the saves made without a connection, each with the time it was made, so the archiver
     * keeps whichever is newer. False when the archiver still can't be reached, to try again later.
     */
    suspend fun sendPending(): Boolean {
        if (!jrwiApi.isConfigured) return true
        // The one played last goes last, as lists put each first when it's saved
        val waiting = store.pending().entries.sortedBy { it.value.updatedAt.orEmpty() }
        for ((itemId, progress) in waiting) {
            try {
                send(itemId, progress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: JrwiApiException) {
                // The archiver won't take it, which another try won't change
                Timber.w(e, "The archiver refused saved progress of $itemId")
                store.clearPending(itemId, progress)
            } catch (e: IOException) {
                Timber.w(e, "Could not send saved progress of $itemId")
                return false
            }
        }
        return true
    }

    private suspend fun sendWaiting(itemId: Long) {
        val waiting = store.pending(itemId) ?: return
        try {
            send(itemId, waiting)
        } catch (e: JrwiApiException) {
            Timber.w(e, "The archiver refused saved progress of $itemId")
            store.clearPending(itemId, waiting)
        }
    }

    private suspend fun send(itemId: Long, progress: JrwiProgress) {
        val postId = progress.postId ?: return store.clearPending(itemId, progress)
        val saved =
            jrwiApi.setProgress(
                postId,
                progress.position,
                progress.duration,
                finishedToSend(progress.finished, progress.position, progress.duration),
                updatedAt = progress.updatedAt,
                device = JRWI_DEVICE_NAME,
                player = progress.player,
            )
        store.clearPending(itemId, progress)
        _changes.tryEmit(JrwiProgressChange(itemId, saved))
    }

    /**
     * The archiver's item of a TubeArchivist video, when it's one of its YouTube-only videos. An
     * item whose own video is archived plays from Jellyfin instead, so it isn't one.
     */
    suspend fun itemForYoutube(youtubeId: String): JrwiItem? {
        if (!jrwiApi.isConfigured) return null
        if (notTheArchives(youtubeId)) return null
        return try {
            // Older archivers ignore the filter and list their newest items, which this skips
            val items = jrwiApi.search(youtubeId = youtubeId, pageSize = 5).items
            items.firstOrNull { it.video?.youtubeId == youtubeId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not get the JRWI item of YouTube video $youtubeId")
            null
        }
    }

    /**
     * The post whose transcript lines to show for a TubeArchivist video that's the YouTube upload
     * of an episode whose members-only video is archived too, as [itemForYoutube] leaves those out:
     * its progress stays with the archived video, but its lines can follow the YouTube upload. Null
     * when the episode has no transcript, or the video isn't one of the archive's.
     */
    suspend fun transcriptPostForYoutube(youtubeId: String): Long? =
        youtubePost(youtubeId)?.takeIf { it.transcript }?.id

    /**
     * The archive's post of the YouTube video [youtubeId] itself: an episode's YouTube version,
     * whether the episode is only on YouTube, handed over, or has its members-only video archived
     * too. Null when the video isn't one of the archive's, or the archive can't be reached.
     */
    suspend fun youtubePost(youtubeId: String): JrwiItem? {
        if (!jrwiApi.isConfigured) return null
        if (notTheArchives(youtubeId)) return null
        return try {
            // Older archivers ignore the filter, which this skips
            jrwiApi.getPosts(youtubeId = youtubeId, pageSize = 5).items.firstOrNull {
                it.video?.youtubeId == youtubeId
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not get the JRWI post of YouTube video $youtubeId")
            null
        }
    }

    /**
     * The item a TubeArchivist video is the YouTube version of: an episode only on YouTube, handed
     * over, or uploaded there while its members-only video is archived too. Null when the video
     * isn't one of the archive's, or the archive can't be reached.
     */
    suspend fun itemIdForYoutube(youtubeId: String): Long? =
        youtubePost(youtubeId)?.let { it.itemId ?: it.id }

    /**
     * Whether the coordinator, having read the archive whole, says this YouTube video isn't one of
     * its episodes, so most TubeArchivist videos don't need asking the archiver about each play.
     */
    private suspend fun notTheArchives(youtubeId: String): Boolean {
        val link = links.youtube(youtubeId) ?: return false
        return link.jrwiKnown && link.link.jrwi == null
    }

    /** Jellyfin's copy of the item's archived video, or null when Jellyfin doesn't have it. */
    suspend fun episodeId(item: JrwiItem): UUID? {
        val video = item.video?.takeIf { !it.isYoutube } ?: return null
        return try {
            lookup.findEpisodeId(video.postId, showName(item.show))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look up ${video.postId} in Jellyfin")
            null
        }
    }

    /** The archiver's item of a Jellyfin episode, when that episode is one of its videos. */
    suspend fun itemForEpisode(itemId: UUID): JrwiItem? {
        if (!jrwiApi.isConfigured) return null
        return try {
            val postId = lookup.postIdForItem(itemId) ?: return null
            jrwiApi.getItem(postId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not get the JRWI item of $itemId")
            null
        }
    }

    /**
     * The video was played to [videoSeconds]. Saved on the archiver under the video's own post,
     * which also moves the audio, if there is one, to the same moment. [durationSeconds] is the
     * player's length of the video, for when the archiver doesn't know it.
     */
    suspend fun videoPlayed(
        item: JrwiItem,
        videoSeconds: Double,
        finished: Boolean,
        durationSeconds: Double?,
        player: String? = null,
    ) {
        val video = item.video ?: return
        val saved =
            save(
                item,
                video.postId,
                if (finished) 0.0 else videoSeconds,
                video.duration ?: durationSeconds,
                finished,
                player = player,
            )
        // Watched through the archived video, its YouTube upload in TubeArchivist is too
        if ((finished || saved.finished) && !video.isYoutube) markUpload(item, true)
    }

    /**
     * The audio was played to [audioSeconds]. Saved on the archiver every time; [handOff] also
     * moves the video to the same moment, which happens when it's paused or left rather than every
     * few seconds.
     */
    suspend fun audioPlayed(
        item: JrwiItem,
        audioSeconds: Double,
        finished: Boolean,
        handOff: Boolean,
        durationSeconds: Double?,
        player: String? = null,
    ) {
        val audio = item.audio ?: return
        val saved =
            save(
                item,
                audio.postId,
                if (finished) 0.0 else audioSeconds,
                audio.duration ?: durationSeconds,
                finished,
                player = player,
            )
        // Watched as the archive decided, from where the audio is (v0.22)
        @Suppress("NAME_SHADOWING") val finished = finished || saved.finished
        if (!handOff && !finished) return
        // The coordinator copies the archive's saves to the video's servers itself (phase 3)
        if (!progressSync.appWrites()) return
        val video = item.video ?: return
        val videoSeconds = item.videoSeconds(audioSeconds)
        val played = audio.postId.toString()
        if (video.isYoutube) {
            val youtubeId = video.youtubeId ?: return
            if (!taApi.isConfigured) return
            progressSync.wrote(
                CoordinatorWriteTarget.TUBEARCHIVIST,
                youtubeId,
                if (finished) null else videoSeconds,
                watched = if (finished) true else null,
                player = player,
                played = played,
            ) {
                if (finished) taApi.setWatched(youtubeId, true)
                else taApi.postProgress(youtubeId, videoSeconds)
            }
            return
        }
        if (finished) markUpload(item, true)
        val episodeId = episodeId(item) ?: return
        progressSync.wrote(
            CoordinatorWriteTarget.JELLYFIN,
            jellyfinId(episodeId),
            if (finished) null else videoSeconds,
            watched = if (finished) true else null,
            player = player,
            played = played,
        ) {
            if (finished) {
                repository().markAsPlayed(episodeId)
            } else {
                val length = video.duration ?: item.duration
                val percent =
                    length?.takeIf { it > 0 }?.let { (videoSeconds / it * 100).toInt() } ?: 0
                val ticks = (videoSeconds * TICKS_PER_SECOND).toLong()
                repository().postPlaybackStop(episodeId, ticks, percent)
            }
        }
    }

    /**
     * Keeps where the audio is on the phone only, as a save still to be sent: with the next save
     * that's sent, which then has nothing more to say, or later with the time it was made. For the
     * regular saves while an episode on the phone plays with nothing showing it, so the phone's
     * radio can rest between the saves that go to the archiver.
     */
    fun audioKept(
        item: JrwiItem,
        audioSeconds: Double,
        durationSeconds: Double?,
        player: String? = null,
    ) {
        val audio = item.audio ?: return
        val made =
            JrwiProgress(
                audio.postId,
                audioSeconds,
                audio.duration ?: durationSeconds,
                false,
                JrwiProgressStore.now(),
                device = JRWI_DEVICE_NAME,
                player = player,
            )
        store.remember(item.id, made)
        store.setPending(item.id, made)
    }

    /** Marks both the video and the audio watched, or both not watched. */
    suspend fun setWatched(item: JrwiItem, watched: Boolean) {
        // The archiver's one record covers both versions, so either post will do
        val video = item.video
        val audio = item.audio
        when {
            video != null -> save(item, video.postId, 0.0, video.duration, watched, outright = true)
            audio != null -> save(item, audio.postId, 0.0, audio.duration, watched, outright = true)
        }
        if (video == null) return
        if (!jrwiApi.isOnline) {
            markOnPhone(item, video, watched)
            return
        }
        // The coordinator copies the archive's mark to the video's servers itself (phase 3)
        if (!progressSync.appWrites()) return
        if (video.isYoutube) {
            val youtubeId = video.youtubeId ?: return
            if (taApi.isConfigured) {
                progressSync.wrote(
                    CoordinatorWriteTarget.TUBEARCHIVIST,
                    youtubeId,
                    null,
                    watched,
                    played = video.postId.toString(),
                ) {
                    taApi.setWatched(youtubeId, watched)
                }
                MediaChanges.watched(videoId = youtubeId)
            }
            return
        }
        // The archived video, and its YouTube upload in TubeArchivist when there's one
        markUpload(item, watched)
        val episodeId = episodeId(item) ?: return
        progressSync.wrote(
            CoordinatorWriteTarget.JELLYFIN,
            jellyfinId(episodeId),
            null,
            watched,
            played = video.postId.toString(),
        ) {
            if (watched) repository().markAsPlayed(episodeId)
            else repository().markAsUnplayed(episodeId)
        }
    }

    /**
     * In offline mode: marks the phone's copy of the video, and TubeArchivist's or Jellyfin's once
     * there's a connection.
     */
    private suspend fun markOnPhone(item: JrwiItem, video: JrwiVideo, watched: Boolean) {
        val youtubeId = video.youtubeId?.takeIf { video.isYoutube }
        youtubeId?.let { taOfflineStore.addPendingMark(it, watched) }
        val copy = if (youtubeId != null) taOfflineStore.savedItemId(youtubeId) else episodeId(item)
        if (copy != null) {
            if (watched) repository().markAsPlayed(copy) else repository().markAsUnplayed(copy)
        }
        youtubeId?.let { MediaChanges.watched(videoId = it) }
    }

    /**
     * Marks the episode [itemId] watched, or not, as its page's button does: both versions on the
     * archive, and its videos in Jellyfin and TubeArchivist. For a TubeArchivist video that's one
     * of its YouTube versions, marked on its own page or watched through. False when the archive
     * couldn't be told.
     */
    suspend fun setWatchedById(itemId: Long, watched: Boolean): Boolean =
        try {
            setWatched(jrwiApi.getItem(itemId), watched)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not mark the JRWI episode $itemId")
            false
        }

    // The YouTube upload of each archived episode once looked up, "" for none, and the episodes
    // whose upload was marked watched since the app started, so it's marked once
    private val uploads = ConcurrentHashMap<Long, String>()
    private val uploadsMarked = ConcurrentHashMap.newKeySet<Long>()

    /**
     * Marks the YouTube upload of an episode whose members-only video is archived too (Riptide's,
     * until they're handed over) watched in TubeArchivist, or not, as the episode is. It's found
     * through the episode's YouTube version, whose post names the video.
     */
    private suspend fun markUpload(item: JrwiItem, watched: Boolean) {
        if (!taApi.isConfigured) return
        // The coordinator writes the YouTube post's place and mark itself (phase 3)
        if (!progressSync.appWrites()) return
        if (watched && !uploadsMarked.add(item.id)) return
        if (!watched) uploadsMarked.remove(item.id)
        try {
            val youtubeId = youtubeUploadOf(item) ?: return
            progressSync.wrote(
                CoordinatorWriteTarget.TUBEARCHIVIST,
                youtubeId,
                null,
                watched,
                played = item.video?.postId?.toString(),
            ) {
                taApi.setWatched(youtubeId, watched)
            }
            MediaChanges.watched(videoId = youtubeId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not mark the YouTube upload of ${item.id}")
            if (watched) uploadsMarked.remove(item.id)
        }
    }

    private suspend fun youtubeUploadOf(item: JrwiItem): String? {
        uploads[item.id]?.let {
            return it.ifEmpty { null }
        }
        // Items in lists come without their versions
        val versions = item.versions.ifEmpty { jrwiApi.getItem(item.id).versions }
        val youtubeId =
            versions
                .firstOrNull { it.version == "youtube" }
                ?.let { jrwiApi.getPost(it.postId).video?.youtubeId }
        uploads[item.id] = youtubeId.orEmpty()
        return youtubeId
    }

    /**
     * Saves progress on the archiver and on the phone, and tells the lists showing [item]. Without
     * a connection, it waits on the phone to be sent later. Returns what the archive holds after
     * it, or what's kept on the phone.
     *
     * [finished] true is the end of the episode, or a watched button with [outright]; false is
     * played this far, which the archive marks watched or not by its own rule (v0.22), or with
     * [outright] marks not watched. [player] says which player saved it (v0.33).
     */
    private suspend fun save(
        item: JrwiItem,
        postId: Long,
        position: Double,
        duration: Double?,
        finished: Boolean,
        outright: Boolean = false,
        player: String? = null,
    ): JrwiProgress {
        val made =
            JrwiProgress(
                postId,
                position,
                duration,
                finished,
                JrwiProgressStore.now(),
                device = JRWI_DEVICE_NAME,
                player = player,
            )
        store.remember(item.id, made)
        val saved =
            try {
                jrwiApi.setProgress(
                    postId,
                    position,
                    duration,
                    if (outright) finished else finishedToSend(finished, position, duration),
                    device = JRWI_DEVICE_NAME,
                    player = player,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: JrwiApiException) {
                throw e
            } catch (e: IOException) {
                Timber.w(e, "No connection to the archiver, so progress of ${item.id} waits")
                store.setPending(item.id, made)
                sendLater()
                made
            }
        // Saved now, so an older one still waiting has nothing more to say
        if (saved !== made) store.clearPending(item.id)
        _changes.tryEmit(JrwiProgressChange(item.id, saved))
        return saved
    }

    /**
     * What a save says of watched: true at the end; otherwise nothing, for the archive to decide
     * from the position by its own rule (v0.22, `watched_left`), which the web app and Winchivist
     * leave to it too. An archiver older than 0.11.0, or one whose features can't be read, is told
     * watched past [OLD_WATCHED_PART], as before.
     */
    private suspend fun finishedToSend(
        finished: Boolean,
        position: Double,
        duration: Double?,
    ): Boolean? {
        if (finished) return true
        if (jrwiApi.has(JrwiFeature.WATCHED) == true) return null
        return duration != null && duration > 0 && position >= duration * OLD_WATCHED_PART
    }

    /**
     * Episodes to continue, as the archiver's web app has them: from the archiver when it lists
     * them, or else those started and not finished on this phone, the one played most recently
     * first, without those the archive has as finished since.
     */
    suspend fun continueWatching(limit: Int = CONTINUE_LIMIT): List<JrwiContinue> {
        // Asked of the archiver unless it lists its features without this one
        if (jrwiApi.has(JrwiFeature.CONTINUE) != false) {
            try {
                val entries = jrwiApi.getContinue(limit)
                // For offline mode, which goes by what the phone has: played last on another
                // device, an episode is first there too, at the place it was left
                entries.forEach { store.follow(it.item.id, it.progress) }
                return entries
            } catch (e: JrwiApiException) {
                if (e.code != NOT_FOUND) throw e
            }
        }
        val started = store.started().take(limit)
        return coroutineScope {
            started
                .map { (itemId, progress) ->
                    async {
                        try {
                            jrwiApi
                                .getItem(itemId)
                                .takeIf { it.progress?.finished != true }
                                ?.let { JrwiContinue(it, progress) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
        }
    }

    /** The name of a show, or null when the archiver can't be reached. */
    suspend fun showNameOrNull(showId: String): String? =
        try {
            showName(showId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    /** The name of a show, which is also the name of its folder in Jellyfin. */
    private suspend fun showName(showId: String): String =
        showNames[showId] ?: jrwiApi.getShow(showId).name.also { showNames[showId] = it }

    private companion object {
        const val NOT_FOUND = 404
        const val CONTINUE_LIMIT = 12
        // How far through an episode counted as watched for archivers that don't decide it
        const val OLD_WATCHED_PART = 0.9
    }
}

/** This phone, as the archive names the device a save came from (v0.33). */
val JRWI_DEVICE_NAME: String = (android.os.Build.MODEL ?: "Android").take(64)
