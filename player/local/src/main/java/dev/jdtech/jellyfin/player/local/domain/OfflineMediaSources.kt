package dev.jdtech.jellyfin.player.local.domain

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import java.io.IOException

/**
 * The players' sources, as ExoPlayer's own, except that while [offline] says so a stream isn't
 * opened from any server: files on the phone play, and nothing is asked for over the network.
 */
@OptIn(UnstableApi::class)
fun offlineAwareMediaSources(context: Context, offline: () -> Boolean): MediaSource.Factory {
    val http = DefaultHttpDataSource.Factory()
    val gated = DataSource.Factory {
        val upstream = http.createDataSource()
        object : DataSource by upstream {
            override fun open(dataSpec: DataSpec): Long {
                if (offline()) throw IOException("Offline mode is on: no server is asked")
                return upstream.open(dataSpec)
            }
        }
    }
    return DefaultMediaSourceFactory(DefaultDataSource.Factory(context, gated))
}
