package dev.jdtech.jellyfin.settings.domain

import android.content.SharedPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import timber.log.Timber

class AppPreferences @Inject constructor(val sharedPreferences: SharedPreferences) {
    private val kept = mutableListOf<Preference<*>>()

    /**
     * Every setting as the user has it, which a backup is made of. Made with [setting]; what isn't,
     * such as a token or what the app only remembers, is left out of it.
     */
    val settings: List<Preference<*>>
        get() = kept

    private fun <T> setting(name: String, defaultValue: T): Preference<T> =
        Preference(name, defaultValue).also { kept += it }

    // Server
    val currentServer = Preference<String?>("pref_current_server", null)

    // Accent color of the app: default, or one of the presets in accent_colors_values
    val accentColor = setting("pref_accent_color", "default")

    // TubeArchivist
    val tubeArchivistUrl = Preference<String?>("pref_ta_url", null)
    val tubeArchivistToken = Preference<String?>("pref_ta_token", null)
    // What happens at a SponsorBlock segment, one of Constants.SponsorBlock
    val tubeArchivistSponsorBlock = setting("pref_ta_sponsorblock", Constants.SponsorBlock.BUTTON)
    // A notification when YouTube's bot detection stops the server's downloads
    val tubeArchivistBotNotifications = setting("pref_ta_bot_notifications", true)
    /** A notification when the media coordinator finds a TubeArchivist video gone from YouTube. */
    val taRemovedNotifications = setting("pref_ta_removed_notifications", true)

    // The JRWI archiver, with its shows, posts and audio
    val jrwiUrl = Preference<String?>("pref_jrwi_url", null)
    val jrwiToken = Preference<String?>("pref_jrwi_token", null)

    // The media coordinator, which keeps what Tubedroid and Winchivist share
    val coordinatorUrl = Preference<String?>("pref_coordinator_url", null)
    val coordinatorToken = Preference<String?>("pref_coordinator_token", null)
    /** Channels' subscriber counts as the coordinator has them, rather than TubeArchivist. */
    val coordinatorSubscribers = setting("pref_coordinator_subscribers", true)

    // Language
    val preferredAudioLanguage = setting<String?>("pref_audio_language", null)
    val preferredSubtitleLanguage = setting<String?>("pref_subtitle_language", null)

    // Interface
    val theme = setting("pref_theme", "system")
    val dynamicColors = setting("pref_dynamic_colors", true)
    // The bottom bar's double tap turns a tab to its server side, and holding it changes mode, in
    // place of the other way round
    val barGesturesSwapped = setting<Boolean>("bar_gestures_swapped", false)
    // Home and Downloads always open on the phone's side, never on the server side they were left
    // on
    val tabsOpenOnPhone = setting<Boolean>("tabs_open_on_phone", true)
    val showCastMovies = setting("pref_show_cast_movies", true)
    val showCastShows = setting("pref_show_cast_shows", true)
    val newItemNotifications = setting("pref_new_item_notifications", true)
    val displayExtraInfo = setting("pref_display_extra_info", false)
    val showAllEpisodes = setting("pref_show_all_episodes", false)
    val episodeLinksToShow = setting("pref_episode_links_to_show", false)
    val hideEpisodeNumbers = setting("pref_hide_episode_numbers", false)
    val episodeTitleFirst = setting("pref_episode_title_first", false)
    val showEpisodesNewestFirst = setting("pref_show_episodes_newest_first", true)

    // Player
    val playerStreamQuality = setting("pref_player_stream_quality", "original")
    val playerBackgroundPlayback = setting("pref_player_background_playback", false)
    // Saved under a new name since the settings menu came, so everyone starts from its layout
    val playerButtons = setting("pref_player_buttons_menu", "")
    val playerBackgroundAudioOnly = setting("pref_player_background_audio_only", true)
    val playerBrightness = Preference("pref_player_brightness", -1.0f)
    // Watches sound and picture staying in step while a video plays, and corrects what it measures
    val playerSyncGuard = setting("pref_player_sync_guard", true)

    // Player - gestures
    val playerGestures = setting("pref_player_gestures", true)
    val playerGesturesVB = setting("pref_player_gestures_vb", true)
    val playerGesturesZoom = setting("pref_player_gestures_zoom", true)
    val playerGesturesSeek = setting("pref_player_gestures_seek", true)
    val playerGesturesSeekTrickplay = setting("pref_player_gestures_seek_trickplay", true)
    val playerGesturesChapterSkip = setting("pref_player_gestures_chapter_skip", true)
    val playerGesturesBrightnessRemember = setting("pref_player_brightness_remember", false)
    val playerGesturesStartMaximized = setting("pref_player_start_maximized", false)

    // Player - seeking
    val playerSeekBackInc = setting("pref_player_seek_back_inc", 5_000L)
    val playerSeekForwardInc = setting("pref_player_seek_forward_inc", 15_000L)
    val playerChapterMarkers = setting("pref_player_chapter_markers", true)

    // Player - Media Segments
    val playerMediaSegmentsSkipButton = setting("pref_player_media_segments_skip_button", true)

    val playerMediaSegmentsSkipButtonType =
        setting("pref_player_media_segments_skip_button_type", setOf("INTRO", "OUTRO"))

    val playerMediaSegmentsSkipButtonDuration =
        setting("pref_player_media_segments_skip_button_duration", 5L)

    val playerMediaSegmentsAutoSkip = setting("pref_player_media_segments_auto_skip", false)

    val playerMediaSegmentsAutoSkipMode =
        setting(
            "pref_player_media_segments_auto_skip_mode",
            Constants.PlayerMediaSegmentsAutoSkip.ALWAYS,
        )

    val playerMediaSegmentsAutoSkipType =
        setting("pref_player_media_segments_auto_skip_type", setOf("INTRO", "OUTRO"))

    val playerMediaSegmentsNextEpisodeThreshold =
        setting("pref_player_media_segments_next_episode_threshold", 5_000L)

    // Player - what plays next
    /** Plays the next video on its own when one ends: TubeArchivist's videos and Jellyfin's. */
    val playerAutoplay = setting("pref_player_autoplay", true)
    /** The same for JRWI episodes, kept apart from the rest. */
    val playerAutoplayJrwi = setting("pref_player_autoplay_jrwi", true)
    /**
     * Follows a TubeArchivist video from no playlist with the newest unwatched ones of its channel,
     * and offers three of them at its end; off, Jellyfin's next one follows. In both players.
     */
    val playerMoreOfChannel = setting("pref_player_more_of_channel", true)
    /**
     * Asks whether anybody is still watching before another video plays by itself, once one that
     * did ended without anything being touched. For both of the above.
     */
    val playerStillWatching = setting("pref_player_still_watching", true)

    /** The one of the two that decides for what plays: a JRWI episode or anything else. */
    fun autoplayFor(jrwi: Boolean): Preference<Boolean> =
        if (jrwi) playerAutoplayJrwi else playerAutoplay

    init {
        // JRWI starts as autoplay was before it had its own
        if (
            !sharedPreferences.contains(playerAutoplayJrwi.backendName) &&
                sharedPreferences.contains(playerAutoplay.backendName)
        ) {
            sharedPreferences
                .edit()
                .putBoolean(
                    playerAutoplayJrwi.backendName,
                    sharedPreferences.getBoolean(playerAutoplay.backendName, true),
                )
                .apply()
        }
    }

    /**
     * After a JRWI episode with a Just Rolled With It about it, what plays when the question of
     * where to go next isn't answered in time, one of [Constants.AfterEpisode].
     */
    val playerAfterRolled =
        setting<String?>("pref_player_after_rolled", Constants.AfterEpisode.NEXT)
    /**
     * After a Just Rolled With It, what plays when the question of whether to watch the next Rolled
     * or go on to the episodes isn't answered in time, one of [Constants.AfterEpisode].
     */
    val playerAtRolledEnd =
        setting<String?>("pref_player_at_rolled_end", Constants.AfterEpisode.NEXT)
    /**
     * Which version of a JRWI show's next episode the players go on to when neither is downloaded:
     * one of [Constants.EpisodeVersion]. A downloaded version always comes first.
     */
    val playerJrwiNextVersion =
        setting<String?>("pref_player_jrwi_next_version", Constants.EpisodeVersion.VIDEO)
    /**
     * The title of a JRWI episode that plays through TubeArchivist opens its JRWI page in the
     * players, rather than its TubeArchivist page.
     */
    val playerJrwiTitles = setting("pref_player_jrwi_titles", true)
    /**
     * Once something downloaded has played, a small popup over the app asks whether to delete its
     * download.
     */
    val playerOfferDeleteDownloads = setting("pref_player_offer_delete_downloads", true)
    /** Gives the player's buttons the accent color, with a grey play button. */
    val playerAccentControls = setting("pref_player_accent_controls", true)
    /** Shows how long until the video ends instead of how far it is; switched by tapping it. */
    val playerTimeLeft = setting("pref_player_time_left", false)

    // Player - the sleep timer, for as long as one is set
    /** Skips SponsorBlock's segments by itself where there'd be a button to do it. */
    val sleepSkipSponsors = setting("pref_sleep_skip_sponsors", true)
    /** How long the sound takes to go quiet before it stops, in seconds; 0 for not at all. */
    val sleepFade = setting<String?>("pref_sleep_fade", "15")
    /** Whether it goes back once it has stopped, one of [Constants.SleepRewind]. */
    val sleepRewind = setting<String?>("pref_sleep_rewind", Constants.SleepRewind.OFF)
    /** How far that is: in minutes, or with a % in how much of the time the timer was on. */
    val sleepRewindLength = setting<String?>("pref_sleep_rewind_length", "5")
    /** Questions wait, or are answered as if nobody did. */
    val sleepNoQuestions = setting("pref_sleep_no_questions", true)
    /** How much darker the video player's picture is, in percent; 0 for not at all. */
    val sleepDim = setting<String?>("pref_sleep_dim", "0")

    // Player - trickplay
    val playerTrickplay = setting("pref_player_trickplay", true)

    // Player - PiP
    val playerPipGesture = setting("pref_player_picture_in_picture_gesture", false)

    // TubeArchivist Home
    /** Latest videos on Home leaves out the watched ones. Switched on Home itself. */
    val taHomeUnwatchedOnly = setting("pref_ta_home_unwatched_only", false)

    /** How the Channels page orders its channels: NEWEST or NAME. Picked on the page itself. */
    val taChannelSort = setting("pref_ta_channel_sort", "NEWEST")
    val taPlaylistSort = setting("pref_ta_playlist_sort", "SERVER")
    /** How a topic's page orders its videos, a TaTopicOrder by name. Picked on the page itself. */
    val taTopicOrder = setting("pref_ta_topic_order", "NEWEST_DOWNLOADED")
    val taPlaylistsCustomApart = setting("pref_ta_playlists_custom_apart", false)

    // Downloads
    val downloadOverMobileData = setting("pref_downloads_mobile_data", false)
    val downloadWhenRoaming = setting("pref_downloads_roaming", false)

    // Network
    val requestTimeout =
        setting("pref_network_request_timeout", Constants.NETWORK_DEFAULT_REQUEST_TIMEOUT)
    val connectTimeout =
        setting("pref_network_connect_timeout", Constants.NETWORK_DEFAULT_CONNECT_TIMEOUT)
    val socketTimeout =
        setting("pref_network_socket_timeout", Constants.NETWORK_DEFAULT_SOCKET_TIMEOUT)

    // Cache
    val imageCache = setting("pref_image_cache", true)
    // In MB. The archives' pictures are large, and are only read again once they're gone from here
    val imageCacheSize = setting("pref_image_cache_size", 250)

    // Offline mode
    val offlineMode = Preference("pref_offline_mode", false)

    // Permissions
    val localNetworkPermissionDecided = Preference("pref_permission_local_network_decided", false)

    inline fun <reified T> getValue(preference: Preference<T>): T {
        return try {
            @Suppress("UNCHECKED_CAST")
            when (preference.defaultValue) {
                is Boolean ->
                    sharedPreferences.getBoolean(preference.backendName, preference.defaultValue)
                        as T
                is Int ->
                    sharedPreferences.getInt(preference.backendName, preference.defaultValue) as T
                is Long ->
                    sharedPreferences.getLong(preference.backendName, preference.defaultValue) as T
                is Float ->
                    sharedPreferences.getFloat(preference.backendName, preference.defaultValue) as T
                is String? ->
                    sharedPreferences.getString(preference.backendName, preference.defaultValue)
                        as T
                is Set<*> ->
                    sharedPreferences.getStringSet(
                        preference.backendName,
                        preference.defaultValue as Set<String>,
                    ) as T
                else -> preference.defaultValue
            }
        } catch (_: Exception) {
            Timber.w(
                "Failed to load ${preference.backendName} preference. Resetting to default value..."
            )
            setValue(preference, preference.defaultValue)
            preference.defaultValue
        }
    }

    /** Emits the current value of [preference] and then emits a new value every time it changes. */
    inline fun <reified T> observe(preference: Preference<T>): Flow<T> = callbackFlow {
        trySend(getValue(preference))

        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == preference.backendName) {
                trySend(getValue(preference))
            }
        }
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** The value of [preference] for as long as [scope] lives, followed as it changes. */
    inline fun <reified T> stateOf(
        preference: Preference<T>,
        scope: CoroutineScope,
    ): StateFlow<T> =
        observe(preference).stateIn(scope, SharingStarted.Eagerly, getValue(preference))

    inline fun <reified T> setValue(preference: Preference<T>, value: T) {
        val editor = sharedPreferences.edit()
        @Suppress("UNCHECKED_CAST")
        when (preference.defaultValue) {
            is Boolean -> editor.putBoolean(preference.backendName, value as Boolean)
            is Int -> editor.putInt(preference.backendName, value as Int)
            is Long -> editor.putLong(preference.backendName, value as Long)
            is Float -> editor.putFloat(preference.backendName, value as Float)
            is String? -> editor.putString(preference.backendName, value as String?)
            is Set<*> -> editor.putStringSet(preference.backendName, value as Set<String>)
            else -> throw Exception()
        }
        editor.apply()
    }
}
