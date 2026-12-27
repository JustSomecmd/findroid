package dev.jdtech.jellyfin.player.local.presentation

import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import dev.jdtech.jellyfin.player.local.domain.TrickplaySheets
import dev.jdtech.jellyfin.repository.JellyfinRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import timber.log.Timber

/** The thumbnails shown while the bar is dragged, of one video at a time, given to [onChange]. */
internal class ScrubPictures(
    private val scope: CoroutineScope,
    private val repository: JellyfinRepository,
    private val onChange: (Trickplay?) -> Unit,
) {
    private var mediaId: String? = null
    private var fetching: Job? = null

    /**
     * Sets up those of [item]. Their sheets are fetched in the background and read when the
     * scrubber gets to them, so this doesn't wait for any of it.
     */
    fun show(item: PlayerItem) {
        val id = item.itemId.toString()
        if (id == mediaId && fetching?.isActive == true) return
        keepOnly(null)
        val info = item.trickplayInfo ?: return
        Timber.d("Trickplay Resolution: ${info.width}")
        val job = SupervisorJob(scope.coroutineContext.job)
        val sheets =
            TrickplaySheets(info, CoroutineScope(scope.coroutineContext + job)) { sheet ->
                repository.getTrickplayData(item.itemId, info.width, sheet)
            }
        fetching = job
        mediaId = id
        onChange(sheets)
        sheets.fetchAll()
    }

    /** Drops them, unless they're of the video [id]. */
    fun keepOnly(id: String?) {
        if (id != null && id == mediaId) return
        fetching?.cancel()
        fetching = null
        mediaId = null
        onChange(null)
    }
}
