package dev.jdtech.jellyfin.held

import dev.jdtech.jellyfin.coordinator.CoordinatorEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The coordinator's word about copies this phone holds (phase 6: `held_video_handed_over` and
 * `held_transcript_changed`), from its stream while the app is open and from a push while it's
 * closed, handed to the app, which swaps the download or fetches the transcript again.
 */
object HeldEvents {
    private val _events =
        MutableSharedFlow<CoordinatorEvent>(
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val events: SharedFlow<CoordinatorEvent> = _events.asSharedFlow()

    fun told(event: CoordinatorEvent) {
        _events.tryEmit(event)
    }
}
