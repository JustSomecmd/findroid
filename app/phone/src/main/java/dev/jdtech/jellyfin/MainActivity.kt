package dev.jdtech.jellyfin

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.tube.LocalTaNowPlaying
import dev.jdtech.jellyfin.presentation.utils.LocalEpisodeTitleFirst
import dev.jdtech.jellyfin.presentation.utils.LocalHideEpisodeNumbers
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaNowPlaying
import dev.jdtech.jellyfin.viewmodels.MainViewModel
import dev.jdtech.jellyfin.work.RemovedVideoNotice
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var appPreferences: AppPreferences

    @Inject lateinit var audioPlayer: AudioPlayer

    /** When this version of the app was installed. */
    private val installed by lazy { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The pages that were open in an earlier version may be gone from this one, so it starts
        // on Home after an update
        super.onCreate(savedInstanceState?.takeIf { it.getLong(KEY_INSTALLED) == installed })

        enableEdgeToEdge()
        openAudioPlayerIfAsked(intent)
        openVideoIfAsked(intent)

        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val nowPlaying by TaNowPlaying.state.collectAsStateWithLifecycle()

            // Follow the settings, so titles change as soon as they are switched
            var hideEpisodeNumbers by remember {
                mutableStateOf(appPreferences.getValue(appPreferences.hideEpisodeNumbers))
            }
            var episodeTitleFirst by remember {
                mutableStateOf(appPreferences.getValue(appPreferences.episodeTitleFirst))
            }
            var accentColor by remember {
                mutableStateOf(appPreferences.getValue(appPreferences.accentColor))
            }
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        appPreferences.hideEpisodeNumbers.backendName ->
                            hideEpisodeNumbers =
                                appPreferences.getValue(appPreferences.hideEpisodeNumbers)
                        appPreferences.episodeTitleFirst.backendName ->
                            episodeTitleFirst =
                                appPreferences.getValue(appPreferences.episodeTitleFirst)
                        appPreferences.accentColor.backendName ->
                            accentColor = appPreferences.getValue(appPreferences.accentColor)
                    }
                }
                appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
                onDispose {
                    appPreferences.sharedPreferences.unregisterOnSharedPreferenceChangeListener(
                        listener
                    )
                }
            }

            FindroidTheme(dynamicColor = state.isDynamicColors, accentColor = accentColor) {
                if (!state.isLoading) {
                    CompositionLocalProvider(
                        LocalOfflineMode provides state.isOfflineMode,
                        LocalHideEpisodeNumbers provides hideEpisodeNumbers,
                        LocalEpisodeTitleFirst provides episodeTitleFirst,
                        LocalTaNowPlaying provides nowPlaying,
                    ) {
                        NavigationRoot(
                            hasServers = state.hasServers,
                            hasCurrentServer = state.hasCurrentServer,
                            hasCurrentUser = state.hasCurrentUser,
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_INSTALLED, installed)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openAudioPlayerIfAsked(intent)
        openVideoIfAsked(intent)
    }

    /** A notification of a video removed from YouTube opens the video's page. */
    private fun openVideoIfAsked(intent: Intent?) {
        val videoId = intent?.getStringExtra(RemovedVideoNotice.EXTRA_OPEN_TA_VIDEO) ?: return
        intent.removeExtra(RemovedVideoNotice.EXTRA_OPEN_TA_VIDEO)
        // Any app can start this activity: only a YouTube ID goes into TubeArchivist's addresses
        if (!YOUTUBE_ID.matches(videoId)) return
        PendingNavigation.request(TaVideoRoute(videoId))
    }

    /** The audio player's notification opens the player. */
    private fun openAudioPlayerIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(AudioPlayer.EXTRA_OPEN_AUDIO_PLAYER, false) == true) {
            intent.removeExtra(AudioPlayer.EXTRA_OPEN_AUDIO_PLAYER)
            audioPlayer.requestOpen()
        }
    }

    override fun onResume() {
        super.onResume()
        // A video playing on in the background comes back as a small window
        PlayerActivity.reopenInPictureInPicture(this)
    }
}

private const val KEY_INSTALLED = "installed"

// A YouTube video ID, as TubeArchivist keeps them
private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{6,20}")
