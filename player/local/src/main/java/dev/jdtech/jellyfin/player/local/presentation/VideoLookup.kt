package dev.jdtech.jellyfin.player.local.presentation

import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.player.local.domain.sponsorBlockSegments
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** The Jellyfin video playing as [mediaId], as TubeArchivist and the JRWI archive know it. */
internal data class VideoIdentity(
    val mediaId: String? = null,
    /** Its video in TubeArchivist, when it's one. */
    val videoId: String? = null,
    /** Whether TubeArchivist's video was looked up, found or not. */
    val lookedUp: Boolean = false,
    /** Its episode in the JRWI archive, when it's one, whose video and audio share one place. */
    val episode: JrwiItem? = null,
    /**
     * The JRWI episode this is the YouTube upload of, while its members-only video is archived too:
     * not its [episode], as that one's place stays with the archived video, but watched through
     * this the episode counts as watched, as playing either version does.
     */
    val uploadOf: Long? = null,
    /** The JRWI post whose transcript is timed for the video. */
    val transcriptPostId: Long? = null,
) {
    /** Whether it's known whose place this is, so it may be saved. */
    val known: Boolean
        get() = lookedUp || episode != null
}

/**
 * Finds out which video plays, as one starts: its TubeArchivist video, with the SponsorBlock
 * segments that has, and its JRWI episode, archived or on YouTube.
 */
internal class VideoLookup(
    private val scope: CoroutineScope,
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val segments: VideoSegments,
    /** TubeArchivist's part is done, found or not. */
    private val onLookedUp: (VideoIdentity) -> Unit,
    /** The JRWI episode the video [mediaId] is from, or the YouTube upload of. */
    private val onEpisode: (JrwiItem, mediaId: String) -> Unit,
) {
    private val _video = MutableStateFlow(VideoIdentity())
    val video: StateFlow<VideoIdentity> = _video.asStateFlow()

    private var looking: Job? = null

    /**
     * The Jellyfin item [itemId] starts. Nothing of the last video is left, so it can't be saved to
     * or applied to this one; the same one loaded again, as in another quality, is known already.
     */
    fun start(itemId: UUID) {
        val mediaId = itemId.toString()
        looking?.cancel()
        if (_video.value.mediaId != mediaId) {
            _video.value = VideoIdentity(mediaId)
            segments.clear()
        }
        looking = scope.launch {
            // Apart from each other, so a slow server doesn't hold the rest up
            launch { findEpisode(itemId) }
            val videoId = if (taApi.isConfigured) findTaVideo(itemId) else null
            _video.update { it.copy(videoId = videoId, lookedUp = true) }
            onLookedUp(_video.value)
            if (videoId == null) return@launch
            launch { findYoutubeEpisode(itemId, videoId) }
            if (segments.rules.usesSponsorBlock) launch { loadSponsorBlock(videoId) }
        }
    }

    private suspend fun findEpisode(itemId: UUID) {
        if (!jrwiApi.isConfigured) return
        // A video downloaded from its JRWI page kept its episode, for playing without a connection
        val item =
            jrwiProgress.itemForEpisode(itemId)
                ?: jrwiDownloads.savedVideoForEpisode(itemId.toString())?.item
                ?: return
        episodeFound(item, itemId)
    }

    private fun episodeFound(item: JrwiItem, itemId: UUID) {
        _video.update {
            it.copy(episode = item, transcriptPostId = item.transcriptPost(audio = false))
        }
        onEpisode(item, itemId.toString())
    }

    private suspend fun findTaVideo(itemId: UUID): String? =
        try {
            // Kept with a download, so this works without a connection
            taOfflineStore.videoIdForItem(itemId) ?: taJellyfinLookup.videoIdForItem(itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look $itemId up in TubeArchivist")
            null
        }

    private suspend fun loadSponsorBlock(videoId: String) {
        // Kept with a download too, until TubeArchivist answers
        taOfflineStore.load(videoId)?.let {
            segments.ofTubeArchivist = it.video.sponsorBlockSegments()
        }
        try {
            segments.ofTubeArchivist = taApi.getVideo(videoId).sponsorBlockSegments()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load the segments of $videoId")
        }
    }

    /**
     * Whether a TubeArchivist video is one of the archiver's YouTube-only videos, so its place goes
     * to the archive as well. The YouTube upload of an episode whose members-only video is archived
     * too only gets its transcript, as its place stays with that video.
     */
    private suspend fun findYoutubeEpisode(itemId: UUID, videoId: String) {
        val item = jrwiProgress.itemForYoutube(videoId)
        if (item != null) {
            // Over the copy kept with a download of TubeArchivist's video too, which can be from
            // before the episode had a transcript
            val kept = _video.value.episode
            if (kept == null || kept.id == item.id) episodeFound(item, itemId)
            return
        }
        val post = jrwiProgress.youtubePost(videoId) ?: return
        if (_video.value.episode != null) return
        val episodeId = post.itemId ?: post.id
        _video.update {
            it.copy(uploadOf = episodeId, transcriptPostId = post.id.takeIf { post.transcript })
        }
        // Its episode still asks where to next at the end, as the archived video does
        val episode =
            try {
                jrwiApi.getItem(episodeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not get the episode of YouTube video $videoId")
                return
            }
        if (_video.value.episode == null) onEpisode(episode, itemId.toString())
    }
}
