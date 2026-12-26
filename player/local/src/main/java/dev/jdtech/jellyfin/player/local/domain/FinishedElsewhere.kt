package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.jrwi.JRWI_DEVICE_NAME
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import dev.jdtech.jellyfin.progress.DownloadMarks
import dev.jdtech.jellyfin.streams.ServerStreams
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Asks about the downloads finished on another device, as [PlayedDownloads] does for those played
 * here: what was finished while the app was away as it's opened again, and while it's open as it
 * happens. [DownloadMarks] reads the servers for it.
 */
@Singleton
class FinishedElsewhere
@Inject
constructor(
    private val marks: DownloadMarks,
    private val playedDownloads: PlayedDownloads,
    private val streams: ServerStreams,
    private val coordinatorApi: CoordinatorApi,
) {
    private var readAt = 0L

    /** Hands on what the servers' marks say, whoever has them read, for as long as the app runs. */
    suspend fun follow() {
        marks.finished.collect { playedDownloads.finishedElsewhere(it) }
    }

    /** Reads what was finished meanwhile, and again as something is, while the app is open. */
    @OptIn(FlowPreview::class)
    suspend fun run(): Unit = coroutineScope {
        launch {
            // A short look at another app isn't worth asking again for
            val again = System.currentTimeMillis() - readAt > AGAIN_AFTER_MS
            readAt = System.currentTimeMillis()
            Timber.d("Reading what was finished elsewhere, again: $again")
            marks.update(again)
        }
        merge(
                streams.coordinator
                    .filter { update ->
                        val saved = (update as? CoordinatorUpdate.Progress)?.progress
                        saved?.finished == true && saved.device != coordinatorApi.deviceName()
                    }
                    .map {},
                streams.archiver
                    .filter { update ->
                        val saved = (update as? JrwiUpdate.Progress)?.saved
                        saved?.finished == true && saved.device != JRWI_DEVICE_NAME
                    }
                    .map {},
            )
            .debounce(SETTLE_MS)
            .collect {
                Timber.d("Something was finished elsewhere")
                readAt = System.currentTimeMillis()
                marks.update(again = true)
            }
    }

    private companion object {
        const val AGAIN_AFTER_MS = 30_000L
        const val SETTLE_MS = 2_000L
    }
}
