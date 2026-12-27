package dev.jdtech.jellyfin.player.local.presentation

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import timber.log.Timber

/** Makes a video into what ExoPlayer plays, with its captions and what the media controls show. */
internal class PlayerMediaItems(
    private val context: Context,
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
) {
    fun of(item: PlayerItem): MediaItem {
        Timber.d("Stream url: ${item.mediaSourceUri}")
        return MediaItem.Builder()
            .setMediaId(item.itemId.toString())
            .setUri(item.mediaSourceUri)
            // Converted streams are HLS playlists
            .setMimeType(if (item.isTranscoded) MimeTypes.APPLICATION_M3U8 else null)
            .setMediaMetadata(
                // For the phone's media controls and lock screen: the picture from Jellyfin, and
                // the channel or show under the name
                MediaMetadata.Builder()
                    .setTitle(item.name)
                    .setDisplayTitle(item.name)
                    .setArtist(item.subtitle)
                    .setSubtitle(item.subtitle)
                    .setArtworkUri(artworkOf(item))
                    .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build()
            )
            .setSubtitleConfigurations(
                item.externalSubtitles.map { captions ->
                    MediaItem.SubtitleConfiguration.Builder(captions.uri)
                        .setLabel(captions.title.ifBlank { context.getString(R.string.external) })
                        .setMimeType(captions.mimeType)
                        .setLanguage(captions.language)
                        .build()
                }
            )
            .build()
    }

    /** The item's picture in Jellyfin; none for a download played without the server. */
    private fun artworkOf(item: PlayerItem): Uri? {
        // Offline, the controls go without a picture rather than ask the server for one
        if (appPreferences.getValue(appPreferences.offlineMode)) return null
        val base = repository.getBaseUrl().trimEnd('/').takeIf { it.startsWith("http") }
        return base?.let {
            "$it/Items/${item.itemId}/Images/Primary?maxWidth=720&quality=90".toUri()
        }
    }
}
