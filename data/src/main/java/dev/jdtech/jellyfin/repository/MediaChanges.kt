package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.tubearchivist.TaChannel
import java.util.UUID
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Tells pages when something they show was changed somewhere else in the app. Pages that stay open,
 * such as the main pages under the others, then show a deleted download or a video watched in the
 * player straight away, instead of keeping the copy they loaded until they load again.
 */
object MediaChanges {
    sealed interface Change

    /** Downloads on this phone changed: one was added, finished, cancelled or deleted. */
    data object Downloads : Change

    /**
     * Whether something was watched, or how far, changed. [itemId] is the Jellyfin item and
     * [videoId] the TubeArchivist video, each when known. [marked] is what the video was marked by
     * hand, which stands even while TubeArchivist, asked at once, doesn't have it yet.
     */
    data class Watched(
        val itemId: UUID? = null,
        val videoId: String? = null,
        val marked: Boolean? = null,
    ) : Change

    private val _changes =
        MutableSharedFlow<Change>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val changes: SharedFlow<Change> = _changes.asSharedFlow()

    fun downloadsChanged() {
        _changes.tryEmit(Downloads)
    }

    fun watched(itemId: UUID? = null, videoId: String? = null, marked: Boolean? = null) {
        _changes.tryEmit(Watched(itemId = itemId, videoId = videoId, marked = marked))
    }

    private val _subscriptions =
        MutableSharedFlow<TaChannel>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** The TubeArchivist channels subscribed to or left in the app, as they are now. */
    val subscriptions: SharedFlow<TaChannel> = _subscriptions.asSharedFlow()

    fun subscriptionChanged(channel: TaChannel) {
        _subscriptions.tryEmit(channel)
    }

    private val _playlists =
        MutableSharedFlow<String>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /**
     * The TubeArchivist playlists, by ID, that a video was put in or taken out of. Apart from
     * [changes], which the pages that only care about watching and downloads load again for.
     */
    val playlists: SharedFlow<String> = _playlists.asSharedFlow()

    fun playlistChanged(playlistId: String) {
        _playlists.tryEmit(playlistId)
    }

    /** A TubeArchivist playlist that was deleted, or that has [newId] since it was renamed. */
    data class PlaylistGone(val playlistId: String, val newId: String?)

    private val _playlistsGone =
        MutableSharedFlow<PlaylistGone>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val playlistsGone: SharedFlow<PlaylistGone> = _playlistsGone.asSharedFlow()

    fun playlistGone(playlistId: String, newId: String?) {
        _playlistsGone.tryEmit(PlaylistGone(playlistId, newId))
    }
}
