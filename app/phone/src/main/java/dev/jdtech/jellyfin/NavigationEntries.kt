package dev.jdtech.jellyfin

import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.audio.AudioEpisode
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiLinePlace
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.navigation.resumedAction
import dev.jdtech.jellyfin.presentation.audio.AudioPlayerScreen
import dev.jdtech.jellyfin.presentation.audio.AudioViewModel
import dev.jdtech.jellyfin.presentation.coordinator.CoordinatorSettingsScreen
import dev.jdtech.jellyfin.presentation.film.DownloadStorageScreen
import dev.jdtech.jellyfin.presentation.film.EpisodeScreen
import dev.jdtech.jellyfin.presentation.film.MovieScreen
import dev.jdtech.jellyfin.presentation.film.PersonScreen
import dev.jdtech.jellyfin.presentation.film.SeasonScreen
import dev.jdtech.jellyfin.presentation.film.ShowScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiItemScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiSearchScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiSettingsScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowScreen
import dev.jdtech.jellyfin.presentation.settings.AboutScreen
import dev.jdtech.jellyfin.presentation.settings.PlayerButtonsScreen
import dev.jdtech.jellyfin.presentation.settings.SettingsScreen
import dev.jdtech.jellyfin.presentation.setup.addresses.ServerAddressesScreen
import dev.jdtech.jellyfin.presentation.setup.addserver.AddServerScreen
import dev.jdtech.jellyfin.presentation.setup.login.LoginScreen
import dev.jdtech.jellyfin.presentation.setup.permission.PermissionScreen
import dev.jdtech.jellyfin.presentation.setup.servers.ServersScreen
import dev.jdtech.jellyfin.presentation.setup.users.UsersScreen
import dev.jdtech.jellyfin.presentation.setup.welcome.WelcomeScreen
import dev.jdtech.jellyfin.presentation.tube.PlayQueueScreen
import dev.jdtech.jellyfin.presentation.tube.TaChannelScreen
import dev.jdtech.jellyfin.presentation.tube.TaPlaylistScreen
import dev.jdtech.jellyfin.presentation.tube.TaRemovedScreen
import dev.jdtech.jellyfin.presentation.tube.TaSearchScreen
import dev.jdtech.jellyfin.presentation.tube.TaSettingsScreen
import dev.jdtech.jellyfin.presentation.tube.TaTopicScreen
import dev.jdtech.jellyfin.presentation.tube.TaVideoScreen
import dev.jdtech.jellyfin.presentation.tube.WatchHistoryScreen
import dev.jdtech.jellyfin.presentation.tube.startTaPlayback
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionViewModel
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemKind

/** Everything the app opens once it's set up, the main tabs and the setup's own pages included. */
fun EntryProviderScope<NavKey>.mainEntries(
    navigator: Navigator,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    setupEntries(
        navigate = navigator::navigate,
        goBack = navigator::goBack,
        navigateOrReuse = navigator::navigateOrReuse,
        showBack = true,
        onSetupComplete = { navigator.navigateHome() },
        permissionViewModel = permissionViewModel,
        permissionApplicable = permissionApplicable,
    )
    // The main tabs are in the main pager, which shows through their empty entries
    entry<TaHomeRoute>(metadata = MAIN_PAGE_ENTRY) {}
    entry<TaChannelsRoute>(metadata = MAIN_PAGE_ENTRY) {}
    entry<DownloadsRoute>(metadata = MAIN_PAGE_ENTRY) {}
    entry<JrwiRoute>(metadata = MAIN_PAGE_ENTRY) {}
    entry<JrwiShowsRoute>(metadata = MAIN_PAGE_ENTRY) {}
    entry<JrwiDownloadsRoute>(metadata = MAIN_PAGE_ENTRY) {}
    tubeArchivistEntries(navigator)
    jrwiEntries(navigator)
    playingEntries(navigator)
    jellyfinEntries(navigator)
    settingsEntries(navigator)
}

/** TubeArchivist's pages: its videos, channels and playlists, and the searches for them. */
private fun EntryProviderScope<NavKey>.tubeArchivistEntries(navigator: Navigator) {
    val openVideo: (String) -> Unit = { videoId -> navigator.navigate(TaVideoRoute(videoId)) }
    val openChannel: (String) -> Unit = { channelId ->
        navigator.navigateOrReuse(TaChannelRoute(channelId))
    }
    val openPlaylist: (String) -> Unit = { playlistId ->
        navigator.navigate(TaPlaylistRoute(playlistId))
    }
    entry<TaSearchRoute> {
        TaSearchScreen(
            onVideoClick = resumedAction<String> { openVideo(it) },
            onChannelClick = resumedAction<String> { openChannel(it) },
            onPlaylistClick = resumedAction<String> { openPlaylist(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<WatchHistoryRoute> {
        WatchHistoryScreen(
            onVideoClick = resumedAction<String> { openVideo(it) },
            onJrwiClick = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) },
            onJellyfinClick = resumedAction<FindroidItem> { navigator.navigateToItem(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<TaRemovedRoute> {
        TaRemovedScreen(
            onVideoClick = resumedAction<String> { openVideo(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<TaVideoRoute> { key ->
        TaVideoScreen(
            videoId = key.videoId,
            playlistId = key.playlistId,
            onVideoClick = resumedAction<String> { openVideo(it) },
            onChannelClick = resumedAction<String> { openChannel(it) },
            onJrwiItemClick = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<TaChannelRoute> { key ->
        TaChannelScreen(
            channelId = key.channelId,
            onVideoClick = resumedAction<String> { openVideo(it) },
            onPlaylistClick = resumedAction<String> { openPlaylist(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<TaPlaylistRoute> { key ->
        TaPlaylistScreen(
            playlistId = key.playlistId,
            // Played from here, the playlist's next videos follow
            onVideoClick =
                resumedAction<String> { navigator.navigate(TaVideoRoute(it, key.playlistId)) },
            onChannelClick = resumedAction<String> { openChannel(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
            onReplaced = { playlistId ->
                navigator.goBack()
                openPlaylist(playlistId)
            },
        )
    }
    entry<TaTopicRoute> { key ->
        TaTopicScreen(
            topicId = key.topicId,
            onVideoClick = resumedAction<String> { openVideo(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
}

/** The JRWI archive's pages: its shows and posts, and the search for them. */
private fun EntryProviderScope<NavKey>.jrwiEntries(navigator: Navigator) {
    entry<JrwiSearchRoute> {
        JrwiSearchScreen(
            onItemClick = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) },
            onOpen = resumedAction<JrwiItemRoute> { navigator.navigate(it) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<JrwiShowRoute> { key ->
        JrwiShowScreen(
            showId = key.showId,
            onItemClick = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<JrwiItemRoute> { key ->
        JrwiItemScreen(
            postId = key.postId,
            onOpenYoutube = resumedAction<String> { navigator.navigate(TaVideoRoute(it)) },
            // As a TubeArchivist video's channel: back to the show's page when it's under this one
            onShowClick = resumedAction<String> { navigator.navigateOrReuse(JrwiShowRoute(it)) },
            onOpenAudioPlayer = { navigator.navigate(AudioPlayerRoute) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
            playVideoOnOpen = key.playVideo,
            playAudioOnOpen = key.playAudio,
            playLineOnOpen = key.line?.let { JrwiLinePlace(it, key.part) },
            commentToShow = key.comment,
        )
    }
}

/** The audio player and the play queue, which both modes share. */
private fun EntryProviderScope<NavKey>.playingEntries(navigator: Navigator) {
    entry<AudioPlayerRoute> {
        val context = LocalContext.current
        val audioViewModel: AudioViewModel = hiltViewModel()
        AudioPlayerScreen(
            onWatchVideo = { episode, positionMs ->
                navigator.goBack()
                when (episode) {
                    // The episode's page takes the player's place, and plays the video
                    is AudioEpisode.Jrwi ->
                        navigator.navigate(JrwiItemRoute(episode.item.id, playVideo = true))
                    // The video player, from the same moment
                    is AudioEpisode.Video ->
                        startTaPlayback(
                            context = context,
                            episodeId = episode.itemId,
                            startFromBeginning = false,
                            positionSeconds = positionMs?.div(1000.0),
                            playlistId = episode.playlistId,
                            showVideo = true,
                            itemKind = episode.kind,
                        )
                }
            },
            onOpenEpisode =
                resumedAction<AudioEpisode> { episode ->
                    when (episode) {
                        is AudioEpisode.Jrwi ->
                            episode.item.audio?.let { navigator.navigate(JrwiItemRoute(it.postId)) }
                        // As the video player opens it: the JRWI episode, the TubeArchivist video,
                        // or the Jellyfin episode or movie
                        is AudioEpisode.Video -> {
                            val jrwiId = audioViewModel.player.titleJrwiId()
                            navigator.navigate(
                                when {
                                    jrwiId != null -> JrwiItemRoute(jrwiId)
                                    episode.videoId != null ->
                                        TaVideoRoute(episode.videoId, episode.playlistId)
                                    episode.kind == BaseItemKind.MOVIE ->
                                        MovieRoute(movieId = episode.itemId.toString())
                                    else -> EpisodeRoute(episodeId = episode.itemId.toString())
                                }
                            )
                        }
                    }
                },
            onOpenQueue = dropUnlessResumed { navigator.navigate(PlayQueueRoute) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
            viewModel = audioViewModel,
        )
    }
    entry<PlayQueueRoute> {
        val audioPlayer = hiltViewModel<AudioViewModel>().player
        PlayQueueScreen(
            navigateBack = dropUnlessResumed { navigator.goBack() },
            // Goes on in the audio player while that's what plays
            playElsewhere = { entry ->
                audioPlayer.state.value.active.also { if (it) audioPlayer.playFromQueue(entry.key) }
            },
        )
    }
}

/**
 * Jellyfin's own pages, for movies and episodes that TubeArchivist and the JRWI archive don't have:
 * from Downloads, the storage page, the watch history and the audio player.
 */
private fun EntryProviderScope<NavKey>.jellyfinEntries(navigator: Navigator) {
    entry<MovieRoute> { key ->
        MovieScreen(
            movieId = UUID.fromString(key.movieId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
        )
    }
    entry<ShowRoute> { key ->
        ShowScreen(
            showId = UUID.fromString(key.showId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem = resumedAction { item -> navigator.navigateToItem(item) },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
        )
    }
    entry<SeasonRoute> { key ->
        SeasonScreen(
            seasonId = UUID.fromString(key.seasonId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem = resumedAction { item -> navigator.navigateToItem(item) },
            navigateToSeries =
                resumedAction { seriesId ->
                    navigator.navigateOrReuse(ShowRoute(showId = seriesId.toString()))
                },
        )
    }
    entry<EpisodeRoute> { key ->
        EpisodeScreen(
            episodeId = UUID.fromString(key.episodeId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
            navigateToSeason =
                resumedAction { seasonId ->
                    navigator.navigateOrReuse(SeasonRoute(seasonId = seasonId.toString()))
                },
            navigateToShow =
                resumedAction { showId ->
                    navigator.navigateOrReuse(ShowRoute(showId = showId.toString()))
                },
        )
    }
    entry<PersonRoute> { key ->
        PersonScreen(
            personId = UUID.fromString(key.personId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem = resumedAction { item -> navigator.navigateToItem(item) },
        )
    }
}

private fun EntryProviderScope<NavKey>.settingsEntries(navigator: Navigator) {
    entry<SettingsRoute> { key ->
        SettingsScreen(
            indexes = key.indexes,
            navigateToSettings =
                resumedAction { indexes -> navigator.navigate(SettingsRoute(indexes = indexes)) },
            navigateToPlayerButtons =
                dropUnlessResumed { navigator.navigate(SettingsPlayerButtonsRoute) },
            navigateToStorage = dropUnlessResumed { navigator.navigate(DownloadStorageRoute) },
            navigateToTubeArchivist = dropUnlessResumed { navigator.navigate(TaSettingsRoute) },
            navigateToJrwi = dropUnlessResumed { navigator.navigate(JrwiSettingsRoute) },
            navigateToCoordinator =
                dropUnlessResumed { navigator.navigate(CoordinatorSettingsRoute) },
            navigateToWatchHistory = dropUnlessResumed { navigator.navigate(WatchHistoryRoute) },
            navigateToServers = dropUnlessResumed { navigator.navigate(ServersRoute) },
            navigateToUsers = dropUnlessResumed { navigator.navigate(UsersRoute) },
            navigateToAbout = dropUnlessResumed { navigator.navigate(AboutRoute) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<SettingsPlayerButtonsRoute> {
        PlayerButtonsScreen(navigateBack = dropUnlessResumed { navigator.goBack() })
    }
    entry<DownloadStorageRoute> {
        DownloadStorageScreen(
            navigateBack = dropUnlessResumed { navigator.goBack() },
            onItemClick = resumedAction { item -> navigator.navigateToItem(item) },
        )
    }
    entry<TaSettingsRoute> {
        TaSettingsScreen(navigateBack = dropUnlessResumed { navigator.goBack() })
    }
    entry<JrwiSettingsRoute> {
        JrwiSettingsScreen(navigateBack = dropUnlessResumed { navigator.goBack() })
    }
    entry<CoordinatorSettingsRoute> {
        CoordinatorSettingsScreen(navigateBack = dropUnlessResumed { navigator.goBack() })
    }
    entry<AboutRoute> { AboutScreen(navigateBack = dropUnlessResumed { navigator.goBack() }) }
}

/**
 * Registers the setup flow entries.
 *
 * The same entries serve both the dedicated setup mode and the setup flow reached from the main UI
 * (e.g. via "manage servers" in Settings). [onSetupComplete] captures the difference: in setup mode
 * completing the flow flips the live condition to the main UI (a no-op), while in the main UI it
 * navigates home. It is invoked through the nearest entry's RESUMED guard.
 */
fun EntryProviderScope<NavKey>.setupEntries(
    navigate: (NavKey) -> Unit,
    goBack: () -> Unit,
    navigateOrReuse: (NavKey) -> Unit,
    showBack: Boolean,
    onSetupComplete: () -> Unit,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    entry<WelcomeRoute> {
        WelcomeScreen(
            onContinueClick =
                dropUnlessResumed {
                    navigate(if (permissionApplicable) PermissionRoute else ServersRoute)
                }
        )
    }
    entry<PermissionRoute> {
        PermissionScreen(
            viewModel = permissionViewModel,
            onDecided =
                dropUnlessResumed {
                    // Pop the permission entry so back from Servers returns to Welcome.
                    goBack()
                    navigate(ServersRoute)
                },
        )
    }
    entry<ServersRoute> {
        ServersScreen(
            navigateToUsers = dropUnlessResumed { navigateOrReuse(UsersRoute) },
            navigateToAddresses =
                resumedAction { serverId -> navigate(ServerAddressesRoute(serverId)) },
            onAddClick = dropUnlessResumed { navigate(AddServerRoute) },
            onBackClick = dropUnlessResumed { goBack() },
            showBack = showBack,
        )
    }
    entry<AddServerRoute> {
        AddServerScreen(
            onSuccess = dropUnlessResumed { navigateOrReuse(UsersRoute) },
            onBackClick = dropUnlessResumed { goBack() },
        )
    }
    entry<ServerAddressesRoute> { key ->
        ServerAddressesScreen(
            serverId = key.serverId,
            navigateBack = dropUnlessResumed { goBack() },
        )
    }
    entry<UsersRoute> {
        UsersScreen(
            navigateToHome = dropUnlessResumed { onSetupComplete() },
            onChangeServerClick = dropUnlessResumed { navigateOrReuse(ServersRoute) },
            onAddClick = dropUnlessResumed { navigate(LoginRoute()) },
            onBackClick = dropUnlessResumed { goBack() },
            onPublicUserClick =
                resumedAction { username -> navigate(LoginRoute(username = username)) },
            showBack = showBack,
        )
    }
    entry<LoginRoute> { key ->
        LoginScreen(
            onSuccess = dropUnlessResumed { onSetupComplete() },
            onChangeServerClick = dropUnlessResumed { navigateOrReuse(ServersRoute) },
            onBackClick = dropUnlessResumed { goBack() },
            prefilledUsername = key.username,
        )
    }
}
