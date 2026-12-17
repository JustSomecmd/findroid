package dev.jdtech.jellyfin.held

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * Which other devices have downloaded something (phase 6), as the media coordinator knows from
 * their lists, for a page's "Also downloaded on" line. Empty without a coordinator that keeps the
 * lists, offline, or when it can't be asked.
 */
class HeldElsewhere(
    private val coordinatorApi: CoordinatorApi,
    private val appPreferences: AppPreferences,
) {
    suspend fun devices(
        youtubeId: String? = null,
        jellyfinId: String? = null,
        jrwiItem: Long? = null,
    ): List<CoordinatorHolder> {
        if (youtubeId == null && jellyfinId == null && jrwiItem == null) return emptyList()
        return try {
            if (
                appPreferences.getValue(appPreferences.offlineMode) ||
                    !coordinatorApi.isConfigured ||
                    !coordinatorApi.has(CoordinatorFeature.HOLDINGS)
            ) {
                return emptyList()
            }
            coordinatorApi
                .getHeldElsewhere(
                    youtubeIds = listOfNotNull(youtubeId),
                    jellyfinIds = listOfNotNull(jellyfinId),
                    jrwiItems = listOfNotNull(jrwiItem),
                )
                .flatMap { it.devices }
                // One device can hold the same episode as a JRWI item and as a YouTube video
                .groupBy { it.device }
                .map { (device, held) ->
                    CoordinatorHolder(device, held.flatMap { it.kinds }.distinct())
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not ask where else this is downloaded")
            emptyList()
        }
    }
}
