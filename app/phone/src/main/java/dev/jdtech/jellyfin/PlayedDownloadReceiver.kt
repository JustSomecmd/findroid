package dev.jdtech.jellyfin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import javax.inject.Inject

/** Delete and Keep on the notification [PlayedDownloadOverApps] asks with. */
@AndroidEntryPoint
class PlayedDownloadReceiver : BroadcastReceiver() {
    @Inject lateinit var playedDownloads: PlayedDownloads
    @Inject lateinit var overOtherApps: PlayedDownloadOverApps

    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        val offer = playedDownloads.waiting.value.firstOrNull { it.key == key }
        when {
            offer == null -> Unit
            intent.action == ACTION_DELETE -> playedDownloads.delete(offer)
            else -> playedDownloads.keep(offer)
        }
        overOtherApps.answered(key)
    }

    companion object {
        const val ACTION_DELETE = "dev.jdtech.jellyfin.DELETE_PLAYED_DOWNLOAD"
        const val ACTION_KEEP = "dev.jdtech.jellyfin.KEEP_PLAYED_DOWNLOAD"
        const val EXTRA_KEY = "key"
    }
}
