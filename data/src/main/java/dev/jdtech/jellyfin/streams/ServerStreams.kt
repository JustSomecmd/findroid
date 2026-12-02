package dev.jdtech.jellyfin.streams

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiFeature
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import timber.log.Timber

/**
 * The live streams of the media coordinator and the JRWI archiver, each held once for the whole app
 * while anything collects it, and let go of a few seconds after the last one stops: the
 * notifications while the app is in the foreground, and the pages that follow a server. Without a
 * server set up, in offline mode, or with a server that has no stream, nothing is held, and it's
 * looked at again every minute.
 *
 * The coordinator's stream carries on after the last event this phone handled, kept per address, so
 * what happened while the app was closed comes when it's opened again (the coordinator keeps 7
 * days). The archiver's starts from now, as its pages read what they show when they open.
 */
class ServerStreams(
    private val coordinatorApi: CoordinatorApi,
    private val jrwiApi: JrwiApi,
    /** False in offline mode. */
    private val online: () -> Boolean,
    /** The last coordinator event handled for this address, if any. */
    private val lastCoordinatorEvent: (address: String) -> Long?,
    private val saveCoordinatorEvent: (address: String, id: Long) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _coordinatorLive = MutableStateFlow(false)
    private val _archiverLive = MutableStateFlow(false)

    /** Whether the coordinator's stream is held now, rather than asked every half minute. */
    val coordinatorLive: StateFlow<Boolean> = _coordinatorLive.asStateFlow()

    /** Whether the archiver's stream is held now. */
    val archiverLive: StateFlow<Boolean> = _archiverLive.asStateFlow()

    private val coordinatorFollowed: Flow<CoordinatorUpdate> = flow { followCoordinator() }
    private val archiverFollowed: Flow<JrwiUpdate> = flow { followArchiver() }

    /** The coordinator's events, from the stream or from asking while it can't be held. */
    val coordinator: SharedFlow<CoordinatorUpdate> =
        coordinatorFollowed.shareIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS))

    /** The archiver's events, progress saves and status. */
    val archiver: SharedFlow<JrwiUpdate> =
        archiverFollowed.shareIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS))

    private suspend fun FlowCollector<CoordinatorUpdate>.followCoordinator() {
        try {
            while (true) {
                val address = coordinatorApi.baseUrl
                if (
                    address == null ||
                        !online() ||
                        !coordinatorApi.isConfigured ||
                        !coordinatorApi.has(CoordinatorFeature.STREAM, fresh = true)
                ) {
                    _coordinatorLive.value = false
                    delay(LOOK_AGAIN_MS)
                    continue
                }
                try {
                    coordinatorApi.follow(lastCoordinatorEvent(address)).collect { update ->
                        // Set up again elsewhere, or offline now: start over
                        if (coordinatorApi.baseUrl != address || !online()) throw Restart()
                        _coordinatorLive.value = update !is CoordinatorUpdate.Polling
                        emit(update)
                        when (update) {
                            is CoordinatorUpdate.Event ->
                                saveCoordinatorEvent(address, update.event.id)
                            is CoordinatorUpdate.Ready ->
                                if (lastCoordinatorEvent(address) == null) {
                                    update.lastId?.let { saveCoordinatorEvent(address, it) }
                                }
                            else -> Unit
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Restart) {
                    // Looked at again at once
                } catch (e: Exception) {
                    // A refused token, say: looked at again in a while
                    Timber.w(e, "The coordinator's stream stopped")
                    _coordinatorLive.value = false
                    delay(LOOK_AGAIN_MS)
                }
            }
        } finally {
            _coordinatorLive.value = false
        }
    }

    private suspend fun FlowCollector<JrwiUpdate>.followArchiver() {
        try {
            while (true) {
                val address = jrwiApi.baseUrl
                if (
                    address == null ||
                        !online() ||
                        !jrwiApi.isConfigured ||
                        jrwiApi.has(JrwiFeature.STREAM) != true
                ) {
                    _archiverLive.value = false
                    delay(LOOK_AGAIN_MS)
                    continue
                }
                try {
                    jrwiApi.follow().collect { update ->
                        if (jrwiApi.baseUrl != address || !online()) throw Restart()
                        _archiverLive.value = update !is JrwiUpdate.Polling
                        emit(update)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Restart) {
                    // Looked at again at once
                } catch (e: Exception) {
                    Timber.w(e, "The archiver's stream stopped")
                    _archiverLive.value = false
                    delay(LOOK_AGAIN_MS)
                }
            }
        } finally {
            _archiverLive.value = false
        }
    }

    private class Restart : Exception()

    private companion object {
        // Held a little after the last page or the foreground lets go, as across a screen turning
        const val STOP_AFTER_MS = 5_000L
        const val LOOK_AGAIN_MS = 60_000L
    }
}
