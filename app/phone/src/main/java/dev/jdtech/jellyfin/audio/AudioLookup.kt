package dev.jdtech.jellyfin.audio

import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.player.local.domain.SegmentLoader
import dev.jdtech.jellyfin.player.local.domain.SegmentSkipper
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.io.File
import java.util.UUID
import javax.inject.Provider
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * What the audio player looks up about a video whose sound it plays: which TubeArchivist video and
 * JRWI episode it is, its segments, and whether it's on the phone.
 */
internal class AudioLookup(
    private val taOfflineStore: TaOfflineStore,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val segmentLoader: SegmentLoader,
    private val repositories: Provider<JellyfinRepository>,
) {
    /** The video's TubeArchivist ID: kept with its download, or looked up in Jellyfin. */
    suspend fun videoId(itemId: UUID): String? =
        taOfflineStore.videoIdForItem(itemId)
            ?: try {
                taJellyfinLookup.videoIdForItem(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not find the TubeArchivist video of $itemId")
                null
            }

    /** The JRWI episode a video is of, if it is, and the post whose transcript goes with it. */
    class Episode(val item: JrwiItem?, val transcriptPostId: Long?)

    /**
     * The archiver's item when the video is a JRWI episode's, as the video player looks it up. Null
     * when the archive couldn't say.
     */
    suspend fun episode(itemId: UUID, videoId: String?): Episode? =
        try {
            val item =
                jrwiProgress.itemForEpisode(itemId)
                    // Before the copy kept with a download, which can be from before the episode
                    // had a transcript; that copy is for when the archive can't be reached
                    ?: videoId?.let { jrwiProgress.itemForYoutube(it) }
                    ?: jrwiDownloads.savedVideoForEpisode(itemId.toString())?.item?.takeIf {
                        jrwiApi.isConfigured
                    }
            // The YouTube upload of an episode whose members-only video is archived too: only its
            // lines, as its progress stays with that video
            val transcriptPost =
                item?.transcriptPost(audio = false)
                    ?: if (item == null) videoId?.let { jrwiProgress.transcriptPostForYoutube(it) }
                    else null
            Episode(item, transcriptPost)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look $itemId up in the JRWI archive")
            null
        }

    /**
     * Gives [skipper] the segments of a video to skip, as far as the video player's settings ask
     * for them, while it [plays] still. [onFound] is told each time there are some.
     */
    suspend fun segments(
        itemId: UUID,
        videoId: String?,
        skipper: SegmentSkipper,
        plays: () -> Boolean,
        onFound: () -> Unit,
    ) {
        if (skipper.rules.usesMediaSegments) {
            val found = segmentLoader.ofJellyfin(itemId)
            if (!plays()) return
            skipper.ofJellyfin = found
            if (!skipper.isEmpty) onFound()
        }
        if (videoId == null || !skipper.rules.usesSponsorBlock) return
        segmentLoader.ofTubeArchivist(videoId).collect {
            if (!plays()) return@collect
            skipper.ofTubeArchivist = it
            if (!skipper.isEmpty) onFound()
        }
    }

    /** Whether the Jellyfin episode [episodeId] is downloaded, its file still there. */
    suspend fun isOnPhone(episodeId: UUID): Boolean =
        try {
            repositories.get().getEpisode(episodeId).sources.any {
                it.type == FindroidSourceType.LOCAL &&
                    !it.path.endsWith(".download") &&
                    File(it.path).isFile
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not look up the episode $episodeId")
            false
        }
}
