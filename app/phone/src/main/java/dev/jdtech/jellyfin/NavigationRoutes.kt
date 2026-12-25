package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object WelcomeRoute : NavKey

@Serializable data object PermissionRoute : NavKey

@Serializable data object ServersRoute : NavKey

@Serializable data object AddServerRoute : NavKey

@Serializable data class ServerAddressesRoute(val serverId: String) : NavKey

@Serializable data object UsersRoute : NavKey

@Serializable data class LoginRoute(val username: String? = null) : NavKey

// Jellyfin's pages, of what's downloaded or was watched outside TubeArchivist and JRWI
@Serializable data class MovieRoute(val movieId: String) : NavKey

@Serializable data class ShowRoute(val showId: String) : NavKey

@Serializable data class EpisodeRoute(val episodeId: String) : NavKey

@Serializable data class SeasonRoute(val seasonId: String) : NavKey

@Serializable data class PersonRoute(val personId: String) : NavKey

@Serializable data class SettingsRoute(val indexes: List<Int>) : NavKey

@Serializable data object SettingsPlayerButtonsRoute : NavKey

@Serializable data object DownloadStorageRoute : NavKey

@Serializable data object AboutRoute : NavKey

// TubeArchivist: its mode's Home, Channels and Downloads tabs, and its pages
@Serializable data object TaHomeRoute : NavKey

@Serializable data object TaChannelsRoute : NavKey

@Serializable data object DownloadsRoute : NavKey

@Serializable data object TaSearchRoute : NavKey

@Serializable data object TaSettingsRoute : NavKey

@Serializable data class TaVideoRoute(val videoId: String, val playlistId: String? = null) : NavKey

@Serializable data class TaChannelRoute(val channelId: String) : NavKey

@Serializable data class TaPlaylistRoute(val playlistId: String) : NavKey

/** What waits to be played, in either player. */
@Serializable data object PlayQueueRoute : NavKey

/** Every video gone from YouTube, from Video types on Home's server side. */
@Serializable data object TaRemovedRoute : NavKey

@Serializable data object WatchHistoryRoute : NavKey

// The JRWI archiver: its mode's Home, Shows and Downloads tabs, and its pages
@Serializable data object JrwiRoute : NavKey

@Serializable data object JrwiShowsRoute : NavKey

@Serializable data object JrwiDownloadsRoute : NavKey

@Serializable data class JrwiShowRoute(val showId: String) : NavKey

/**
 * With [playVideo], as from the audio player or Home's hero, the page plays the video once it's in;
 * with [playAudio], as from Home's hero, the audio.
 */
@Serializable
data class JrwiItemRoute(
    val postId: Long,
    val playVideo: Boolean = false,
    val playAudio: Boolean = false,
) : NavKey

@Serializable data object JrwiSettingsRoute : NavKey

@Serializable data object CoordinatorSettingsRoute : NavKey

/** Searches the archive's posts, from the search field of JRWI mode's tabs. */
@Serializable data object JrwiSearchRoute : NavKey

/** The audio player, for JRWI audio and TubeArchivist videos' sound. */
@Serializable data object AudioPlayerRoute : NavKey

/** One of the JRWI pages, which are in the archiver's dark colours whatever the app's theme is. */
val NavKey.isJrwiPage: Boolean
    get() =
        when (this) {
            is JrwiRoute,
            is JrwiShowsRoute,
            is JrwiDownloadsRoute,
            is JrwiShowRoute,
            is JrwiItemRoute,
            is JrwiSearchRoute,
            is JrwiSettingsRoute -> true
            else -> false
        }
