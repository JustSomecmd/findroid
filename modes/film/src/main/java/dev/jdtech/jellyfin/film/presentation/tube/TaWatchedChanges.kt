package dev.jdtech.jellyfin.film.presentation.tube

import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlayer
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.markedAs
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Keeps a page's videos in step when they're watched elsewhere in the app, such as in the player or
 * on a video's page. Each video watched that [shows] is asked for again, and [onChange] gets its
 * new watched state and position. What a video was just marked by hand stands, whether or not it's
 * in TubeArchivist yet. Runs as long as [scope].
 */
fun TaLibrary.followWatchedVideos(
    scope: CoroutineScope,
    shows: (videoId: String) -> Boolean,
    onChange: (videoId: String, player: TaPlayer) -> Unit,
) {
    // With what each was marked by hand, or null
    val pending = mutableMapOf<String, Boolean?>()
    scope.launch {
        MediaChanges.changes
            .filterIsInstance<MediaChanges.Watched>()
            .mapNotNull { change -> change.videoId?.let { it to change.marked } }
            .collectLatest { (videoId, marked) ->
                pending[videoId] = marked
                // A stop is often reported more than once, so they're gathered first
                delay(WATCHED_SETTLE_MS)
                val changed = pending.filterKeys(shows)
                pending.clear()
                if (changed.isEmpty()) return@collectLatest
                // Not cancelled by the next change, which would lose these
                scope.launch {
                    for ((id, mark) in changed) {
                        val player =
                            try {
                                video(id).player
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // Left as it was until the page is loaded again
                                Timber.w(e, "Couldn't get the watched state of $id")
                                null
                            }
                        if (mark != null) onChange(id, player.markedAs(mark))
                        else if (player != null) onChange(id, player)
                    }
                }
            }
    }
}

/** The list with the watched state and position of [videoId] changed to [player]. */
fun TaListState<TaVideo>.withPlayer(videoId: String, player: TaPlayer): TaListState<TaVideo> =
    copy(items = items.withPlayer(videoId, player))

/** The videos with the watched state and position of [videoId] changed to [player]. */
fun List<TaVideo>.withPlayer(videoId: String, player: TaPlayer): List<TaVideo> = map {
    if (it.youtubeId == videoId) it.copy(player = player) else it
}

// How long to wait for more changes before asking for the videos
private const val WATCHED_SETTLE_MS = 300L
