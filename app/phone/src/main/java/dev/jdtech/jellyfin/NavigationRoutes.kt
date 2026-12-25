package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.models.CollectionType
import kotlinx.serialization.Serializable

@Serializable data object WelcomeRoute : NavKey

@Serializable data object PermissionRoute : NavKey

@Serializable data object ServersRoute : NavKey

@Serializable data object AddServerRoute : NavKey

@Serializable data class ServerAddressesRoute(val serverId: String) : NavKey

@Serializable data object UsersRoute : NavKey

@Serializable data class LoginRoute(val username: String? = null) : NavKey

@Serializable data object HomeRoute : NavKey

@Serializable data object MediaRoute : NavKey

@Serializable data object DownloadsRoute : NavKey

@Serializable data object PlaylistsRoute : NavKey

@Serializable data class PlaylistRoute(val playlistId: String, val playlistName: String) : NavKey

@Serializable
data class LibraryRoute(
    val libraryId: String,
    val libraryName: String,
    val libraryType: CollectionType,
) : NavKey

@Serializable
data class CollectionRoute(val collectionId: String, val collectionName: String) : NavKey

@Serializable data object FavoritesRoute : NavKey

@Serializable data class MovieRoute(val movieId: String) : NavKey

@Serializable data class ShowRoute(val showId: String) : NavKey

@Serializable data class EpisodeRoute(val episodeId: String) : NavKey

@Serializable data class SeasonRoute(val seasonId: String) : NavKey

@Serializable data class PersonRoute(val personId: String) : NavKey

@Serializable data class SettingsRoute(val indexes: List<Int>) : NavKey

@Serializable data class SettingsFileEditRoute(val filePath: String) : NavKey

@Serializable data object SettingsPlayerButtonsRoute : NavKey

@Serializable data object DownloadStorageRoute : NavKey

@Serializable data object AboutRoute : NavKey

// TubeArchivist
@Serializable data object TaHomeRoute : NavKey

@Serializable data object TaChannelsRoute : NavKey

@Serializable data object TaQueueRoute : NavKey

@Serializable data object TaSearchRoute : NavKey

@Serializable data object TaSettingsRoute : NavKey

/** Whole channels saved to the phone or a USB drive, from TubeArchivist's settings. */
@Serializable data object ChannelExportRoute : NavKey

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

/** Searches the archive's posts, from JRWI Home's search button. */
@Serializable data object JrwiSearchRoute : NavKey

/** The audio player, for JRWI audio and TubeArchivist videos' sound. */
@Serializable data object AudioPlayerRoute : NavKey
