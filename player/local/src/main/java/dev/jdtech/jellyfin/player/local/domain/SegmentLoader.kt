package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaMarkedSegments
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import timber.log.Timber

/** Gets the segments a [SegmentSkipper] skips or offers to skip, for both players. */
class SegmentLoader
@Inject
constructor(
    private val repository: JellyfinRepository,
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val markedSegments: TaMarkedSegments,
) {
    /** Jellyfin's media segments of [itemId]; none when it can't be asked. */
    suspend fun ofJellyfin(itemId: UUID): List<FindroidSegment> =
        try {
            repository.getSegments(itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load the media segments of $itemId")
            emptyList()
        }

    /**
     * The SponsorBlock segments of the TubeArchivist video [videoId]: those kept with a download
     * first, until TubeArchivist answers.
     */
    fun ofTubeArchivist(videoId: String): Flow<List<FindroidSegment>> = flow {
        taOfflineStore.savedVideo(videoId)?.let { emit(it.sponsorBlockSegments()) }
        val video =
            try {
                taApi.getVideo(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the segments of $videoId")
                return@flow
            }
        emit(video.sponsorBlockSegments())
    }

    /** The segments marked by hand in [videoId], for as long as it's followed. */
    fun marked(videoId: String): Flow<List<CoordinatorSegment>> = markedSegments.of(videoId)
}
