package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend
import dev.jdtech.jellyfin.settings.presentation.models.Preference
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceAppLanguage
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceCategory
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceLongInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceMultiSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferencePermission
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch

/**
 * What's on each page of Settings, in order. A page is a [PreferenceCategory] with groups of its
 * own, known by its name, so no two may have the same one.
 *
 * How they're worded, and when something gets a page or a heading of its own, is in the design
 * guide: a name of a few words, and under it at most one short sentence, only when the name doesn't
 * say it all.
 */
internal class SettingsPages(
    private val settings: AppPreferences,
    private val openPage: (Preference) -> Unit,
    private val send: (SettingsEvent) -> Unit,
) {
    /** The page called [name], wherever it is, or the first one. */
    fun groupsOf(@StringRes name: Int): List<PreferenceGroup> =
        first().let { it.pageCalled(name) ?: it }

    private fun List<PreferenceGroup>.pageCalled(@StringRes name: Int): List<PreferenceGroup>? =
        flatMap {
            it.preferences
        }
        .filterIsInstance<PreferenceCategory>()
        .firstNotNullOfOrNull { category ->
            val groups = category.nestedPreferenceGroups
            if (category.nameStringResource == name) groups.ifEmpty { null }
            else groups.pageCalled(name)
        }

    private fun first(): List<PreferenceGroup> {
        val offline = settings.getValue(settings.offlineMode)
        val coordinator = !settings.getValue(settings.coordinatorUrl).isNullOrBlank()
        return listOf(
            group(
                null,
                switch(
                    name = R.string.offline_mode,
                    summary = R.string.offline_mode_summary,
                    preference = settings.offlineMode,
                    icon = R.drawable.ic_server_off,
                    onClick = { send(SettingsEvent.RestartActivity) },
                ),
                // Only with a coordinator to ask for it
                link(
                        name = R.string.settings_watch_history,
                        summary = R.string.settings_watch_history_summary,
                        icon = R.drawable.ic_history,
                        event = SettingsEvent.NavigateToWatchHistory,
                    )
                    .takeIf { coordinator && !offline },
            ),
            group(R.string.settings_group_general, appearance(), language(), notifications()),
            group(
                R.string.settings_group_playback,
                player(),
                downloads(),
                link(
                    name = R.string.settings_category_storage,
                    summary = R.string.settings_category_storage_summary,
                    icon = R.drawable.ic_hard_drive,
                    event = SettingsEvent.NavigateToStorage,
                ),
            ),
            group(
                R.string.settings_group_servers,
                link(
                    name = R.string.settings_category_tubearchivist,
                    summary = R.string.settings_category_tubearchivist_summary,
                    icon = R.drawable.ic_tubearchivist,
                    event = SettingsEvent.NavigateToTubeArchivist,
                ),
                link(
                    name = R.string.settings_category_jrwi,
                    summary = R.string.settings_category_jrwi_summary,
                    icon = R.drawable.ic_dice,
                    event = SettingsEvent.NavigateToJrwi,
                ),
                link(
                    name = R.string.settings_category_coordinator,
                    summary = R.string.settings_category_coordinator_summary,
                    icon = R.drawable.ic_share_2,
                    event = SettingsEvent.NavigateToCoordinator,
                ),
                link(
                    name = R.string.settings_category_servers,
                    summary = null,
                    icon = R.drawable.ic_server,
                    event = SettingsEvent.NavigateToServers,
                ),
                link(
                    name = R.string.users,
                    summary = null,
                    icon = R.drawable.ic_user,
                    event = SettingsEvent.NavigateToUsers,
                ),
            ),
            group(
                null,
                advanced(),
                permissions(),
                link(
                    name = R.string.about,
                    summary = null,
                    icon = R.drawable.ic_info,
                    event = SettingsEvent.NavigateToAbout,
                ),
            ),
        )
    }

    // ---- General

    private fun appearance() =
        page(
            name = R.string.settings_category_appearance,
            summary = R.string.settings_category_appearance_summary,
            icon = R.drawable.ic_palette,
            group(
                null,
                PreferenceSelect(
                    nameStringResource = R.string.theme,
                    backendPreference = settings.theme,
                    onUpdate = { value -> send(SettingsEvent.UpdateTheme(value ?: "system")) },
                    options = R.array.theme,
                    optionValues = R.array.theme_values,
                ),
                PreferenceSwitch(
                    nameStringResource = R.string.dynamic_colors,
                    descriptionStringRes = R.string.dynamic_colors_summary,
                    enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    backendPreference = settings.dynamicColors,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.accent_color,
                    descriptionStringRes = R.string.accent_color_summary,
                    backendPreference = settings.accentColor,
                    options = R.array.accent_colors,
                    optionValues = R.array.accent_colors_values,
                    optionColors = R.array.accent_colors_swatches,
                ),
            ),
            group(
                R.string.bottom_bar,
                switch(
                    name = R.string.tabs_open_on_phone,
                    summary = R.string.tabs_open_on_phone_summary,
                    preference = settings.tabsOpenOnPhone,
                ),
                switch(
                    name = R.string.bar_gestures_swapped,
                    summary = R.string.bar_gestures_swapped_summary,
                    preference = settings.barGesturesSwapped,
                ),
            ),
            group(
                R.string.settings_movies_and_shows,
                switch(
                    name = R.string.extra_info,
                    summary = R.string.extra_info_summary,
                    preference = settings.displayExtraInfo,
                ),
                switch(
                    name = R.string.show_all_episodes,
                    summary = R.string.show_all_episodes_summary,
                    preference = settings.showAllEpisodes,
                ),
                switch(
                    name = R.string.episode_links_to_show,
                    summary = R.string.episode_links_to_show_summary,
                    preference = settings.episodeLinksToShow,
                ),
                switch(
                    name = R.string.hide_episode_numbers,
                    summary = R.string.hide_episode_numbers_summary,
                    preference = settings.hideEpisodeNumbers,
                ),
                switch(
                    name = R.string.episode_title_first,
                    summary = R.string.episode_title_first_summary,
                    preference = settings.episodeTitleFirst,
                ),
                switch(R.string.pref_cast_movies, null, settings.showCastMovies),
                switch(R.string.pref_cast_shows, null, settings.showCastShows),
            ),
        )

    private fun language() =
        page(
            name = R.string.settings_category_language,
            summary = R.string.settings_category_language_summary,
            icon = R.drawable.ic_languages,
            group(
                null,
                PreferenceAppLanguage(
                    nameStringResource = R.string.app_language,
                    iconDrawableId = R.drawable.ic_languages,
                    enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.settings_preferred_audio_language,
                    iconDrawableId = R.drawable.ic_speaker,
                    backendPreference = settings.preferredAudioLanguage,
                    options = R.array.languages,
                    optionValues = R.array.languages_values,
                    optionsIncludeNull = true,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.settings_preferred_subtitle_language,
                    iconDrawableId = R.drawable.ic_closed_caption,
                    backendPreference = settings.preferredSubtitleLanguage,
                    options = R.array.languages,
                    optionValues = R.array.languages_values,
                    optionsIncludeNull = true,
                ),
            ),
        )

    private fun notifications() =
        page(
            name = R.string.settings_category_notifications,
            summary = R.string.settings_category_notifications_summary,
            icon = R.drawable.ic_bell,
            group(
                null,
                switch(
                    name = R.string.pref_new_item_notifications,
                    summary = R.string.pref_new_item_notifications_summary,
                    preference = settings.newItemNotifications,
                ),
                switch(
                    name = R.string.settings_tubearchivist_bot_notifications,
                    summary = R.string.settings_tubearchivist_bot_notifications_summary,
                    preference = settings.tubeArchivistBotNotifications,
                ),
                switch(
                    name = R.string.settings_ta_removed_notifications,
                    summary = R.string.settings_ta_removed_notifications_summary,
                    preference = settings.taRemovedNotifications,
                ),
            ),
        )

    // ---- Playback and downloads

    /** Only a list of pages, as together their settings are too many to find anything in. */
    private fun player() =
        page(
            name = R.string.settings_category_player,
            summary = R.string.settings_category_player_summary,
            icon = R.drawable.ic_play,
            group(
                null,
                playback(),
                controls(),
                gestures(),
                segments(),
                sleepTimer(),
                jrwiEpisodes(),
                link(
                    name = R.string.subtitles,
                    summary = R.string.subtitles_summary,
                    icon = R.drawable.ic_closed_caption,
                    event = SettingsEvent.LaunchIntent(Intent(Settings.ACTION_CAPTIONING_SETTINGS)),
                ),
            ),
        )

    private fun playback() =
        page(
            name = R.string.settings_player_playback,
            summary = R.string.settings_player_playback_summary,
            icon = R.drawable.ic_play,
            group(
                null,
                PreferenceSelect(
                    nameStringResource = R.string.pref_player_stream_quality,
                    backendPreference = settings.playerStreamQuality,
                    options = R.array.stream_quality,
                    optionValues = R.array.stream_quality_values,
                ),
                switch(
                    name = R.string.pref_player_autoplay,
                    summary = R.string.pref_player_autoplay_summary,
                    preference = settings.playerAutoplay,
                ),
                switch(
                    name = R.string.pref_player_more_of_channel,
                    summary = R.string.pref_player_more_of_channel_summary,
                    preference = settings.playerMoreOfChannel,
                ),
                switch(
                    name = R.string.pref_player_still_watching,
                    summary = R.string.pref_player_still_watching_summary,
                    preference = settings.playerStillWatching,
                ),
                switch(
                    name = R.string.pref_player_sync_guard,
                    summary = R.string.pref_player_sync_guard_summary,
                    preference = settings.playerSyncGuard,
                ),
            ),
            group(
                R.string.settings_player_background,
                switch(
                    name = R.string.picture_in_picture,
                    summary = R.string.picture_in_picture_summary,
                    preference = settings.playerPipGesture,
                ),
                switch(
                    name = R.string.pref_player_background_playback,
                    summary = R.string.pref_player_background_playback_summary,
                    preference = settings.playerBackgroundPlayback,
                ),
                switch(
                    name = R.string.pref_player_background_audio_only,
                    summary = R.string.pref_player_background_audio_only_summary,
                    preference = settings.playerBackgroundAudioOnly,
                    needs = listOf(settings.playerBackgroundPlayback),
                ),
            ),
        )

    private fun controls() =
        page(
            name = R.string.settings_player_controls,
            summary = R.string.settings_player_controls_summary,
            icon = R.drawable.ic_sliders,
            group(
                null,
                link(
                    name = R.string.pref_player_buttons,
                    summary = R.string.pref_player_buttons_summary,
                    icon = null,
                    event = SettingsEvent.NavigateToPlayerButtons,
                ),
                switch(
                    name = R.string.pref_player_accent_controls,
                    summary = R.string.pref_player_accent_controls_summary,
                    preference = settings.playerAccentControls,
                ),
            ),
            group(
                R.string.seeking,
                seconds(R.string.seek_back_increment, null, settings.playerSeekBackInc),
                seconds(R.string.seek_forward_increment, null, settings.playerSeekForwardInc),
            ),
            group(
                R.string.settings_player_progress_bar,
                switch(
                    name = R.string.pref_player_chapter_markers,
                    summary = R.string.pref_player_chapter_markers_summary,
                    preference = settings.playerChapterMarkers,
                ),
                switch(
                    name = R.string.pref_player_trickplay,
                    summary = R.string.pref_player_trickplay_summary,
                    preference = settings.playerTrickplay,
                ),
                switch(
                    name = R.string.pref_player_gestures_seek_trickplay,
                    summary = R.string.pref_player_gestures_seek_trickplay_summary,
                    preference = settings.playerGesturesSeekTrickplay,
                    needs = listOf(settings.playerTrickplay),
                ),
            ),
        )

    private fun gestures(): PreferenceCategory {
        val needs = listOf(settings.playerGestures)
        return page(
            name = R.string.gestures,
            summary = R.string.gestures_summary,
            icon = R.drawable.ic_pointer,
            group(null, switch(R.string.player_gestures, null, settings.playerGestures)),
            group(
                null,
                switch(
                    name = R.string.player_gestures_vb,
                    summary = R.string.player_gestures_vb_summary,
                    preference = settings.playerGesturesVB,
                    needs = needs,
                ),
                switch(
                    name = R.string.player_brightness_remember,
                    summary = R.string.player_brightness_remember_summary,
                    preference = settings.playerGesturesBrightnessRemember,
                    needs = needs + settings.playerGesturesVB,
                ),
                switch(
                    name = R.string.player_gestures_seek,
                    summary = R.string.player_gestures_seek_summary,
                    preference = settings.playerGesturesSeek,
                    needs = needs,
                ),
                switch(
                    name = R.string.player_gestures_chapter_skip,
                    summary = R.string.player_gestures_chapter_skip_summary,
                    preference = settings.playerGesturesChapterSkip,
                    needs = needs,
                ),
                switch(
                    name = R.string.player_gestures_zoom,
                    summary = R.string.player_gestures_zoom_summary,
                    preference = settings.playerGesturesZoom,
                    needs = needs,
                ),
                switch(
                    name = R.string.player_start_maximized,
                    summary = R.string.player_start_maximized_summary,
                    preference = settings.playerGesturesStartMaximized,
                    needs = needs,
                ),
            ),
        )
    }

    private fun segments(): PreferenceCategory {
        val button = listOf(settings.playerMediaSegmentsSkipButton)
        val auto = listOf(settings.playerMediaSegmentsAutoSkip)
        return page(
            name = R.string.media_segments,
            summary = R.string.media_segments_summary,
            icon = R.drawable.ic_skip_forward,
            group(
                R.string.settings_segments_button,
                switch(
                    name = R.string.pref_player_media_segments_skip_button,
                    summary = R.string.pref_player_media_segments_skip_button_summary,
                    preference = settings.playerMediaSegmentsSkipButton,
                ),
                PreferenceMultiSelect(
                    nameStringResource = R.string.pref_player_media_segments_skip_button_type,
                    dependencies = button,
                    backendPreference = settings.playerMediaSegmentsSkipButtonType,
                    options = R.array.media_segments_type,
                    optionValues = R.array.media_segments_type_values,
                ),
                PreferenceLongInput(
                    nameStringResource = R.string.pref_player_media_segments_skip_button_duration,
                    dependencies = button,
                    backendPreference = settings.playerMediaSegmentsSkipButtonDuration,
                    suffixRes = R.string.seconds,
                ),
                seconds(
                    name = R.string.pref_player_media_segments_next_episode_threshold,
                    summary = R.string.pref_player_media_segments_next_episode_threshold_summary,
                    preference = settings.playerMediaSegmentsNextEpisodeThreshold,
                    suffix = R.string.seconds_from_end,
                ),
            ),
            group(
                R.string.settings_segments_auto,
                switch(
                    name = R.string.pref_player_media_segments_auto_skip,
                    summary = R.string.pref_player_media_segments_auto_skip_summary,
                    preference = settings.playerMediaSegmentsAutoSkip,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.pref_player_media_segments_auto_skip_mode,
                    dependencies = auto,
                    backendPreference = settings.playerMediaSegmentsAutoSkipMode,
                    options = R.array.media_segments_auto_skip,
                    optionValues = R.array.media_segments_auto_skip_values,
                ),
                PreferenceMultiSelect(
                    nameStringResource = R.string.pref_player_media_segments_auto_skip_type,
                    dependencies = auto,
                    backendPreference = settings.playerMediaSegmentsAutoSkipType,
                    options = R.array.media_segments_type,
                    optionValues = R.array.media_segments_type_values,
                ),
            ),
            group(
                null,
                link(
                    name = R.string.settings_sponsorblock,
                    summary = R.string.settings_sponsorblock_summary,
                    icon = null,
                    event = SettingsEvent.NavigateToTubeArchivist,
                ),
            ),
        )
    }

    private fun sleepTimer() =
        page(
            name = R.string.sleep_timer,
            summary = R.string.sleep_timer_summary,
            icon = R.drawable.ic_moon,
            group(
                R.string.settings_sleep_during,
                PreferenceSelect(
                    nameStringResource = R.string.pref_sleep_fade,
                    descriptionStringRes = R.string.pref_sleep_fade_summary,
                    backendPreference = settings.sleepFade,
                    options = R.array.sleep_fade,
                    optionValues = R.array.sleep_fade_values,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.pref_sleep_dim,
                    descriptionStringRes = R.string.pref_sleep_dim_summary,
                    backendPreference = settings.sleepDim,
                    options = R.array.sleep_dim,
                    optionValues = R.array.sleep_dim_values,
                ),
                switch(
                    name = R.string.pref_sleep_skip_sponsors,
                    summary = R.string.pref_sleep_skip_sponsors_summary,
                    preference = settings.sleepSkipSponsors,
                ),
                switch(
                    name = R.string.pref_sleep_no_questions,
                    summary = R.string.pref_sleep_no_questions_summary,
                    preference = settings.sleepNoQuestions,
                ),
            ),
            group(
                R.string.settings_sleep_after,
                PreferenceSelect(
                    nameStringResource = R.string.pref_sleep_rewind,
                    descriptionStringRes = R.string.pref_sleep_rewind_summary,
                    backendPreference = settings.sleepRewind,
                    options = R.array.sleep_rewind,
                    optionValues = R.array.sleep_rewind_values,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.pref_sleep_rewind_length,
                    descriptionStringRes = R.string.pref_sleep_rewind_length_summary,
                    backendPreference = settings.sleepRewindLength,
                    options = R.array.sleep_rewind_length,
                    optionValues = R.array.sleep_rewind_length_values,
                ),
            ),
        )

    private fun jrwiEpisodes(): PreferenceCategory {
        val autoplay = listOf(settings.playerAutoplayJrwi)
        return page(
            name = R.string.settings_player_jrwi,
            summary = R.string.settings_player_jrwi_summary,
            icon = R.drawable.ic_dice,
            group(
                null,
                switch(
                    name = R.string.pref_player_autoplay_jrwi,
                    summary = R.string.pref_player_autoplay_jrwi_summary,
                    preference = settings.playerAutoplayJrwi,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.pref_player_jrwi_next_version,
                    descriptionStringRes = R.string.pref_player_jrwi_next_version_summary,
                    backendPreference = settings.playerJrwiNextVersion,
                    options = R.array.jrwi_next_version,
                    optionValues = R.array.jrwi_next_version_values,
                ),
                switch(
                    name = R.string.pref_player_jrwi_titles,
                    summary = R.string.pref_player_jrwi_titles_summary,
                    preference = settings.playerJrwiTitles,
                ),
            ),
            group(
                R.string.settings_player_jrwi_next,
                PreferenceSelect(
                    nameStringResource = R.string.pref_player_after_rolled,
                    descriptionStringRes = R.string.pref_player_after_rolled_summary,
                    dependencies = autoplay,
                    backendPreference = settings.playerAfterRolled,
                    options = R.array.after_rolled,
                    optionValues = R.array.after_rolled_values,
                ),
                PreferenceSelect(
                    nameStringResource = R.string.pref_player_at_rolled_end,
                    descriptionStringRes = R.string.pref_player_at_rolled_end_summary,
                    dependencies = autoplay,
                    backendPreference = settings.playerAtRolledEnd,
                    options = R.array.at_rolled_end,
                    optionValues = R.array.at_rolled_end_values,
                ),
            ),
        )
    }

    private fun downloads() =
        page(
            name = R.string.title_download,
            summary = R.string.settings_downloads_summary,
            icon = R.drawable.ic_download,
            group(
                null,
                switch(R.string.download_mobile_data, null, settings.downloadOverMobileData),
                switch(
                    name = R.string.download_roaming,
                    summary = null,
                    preference = settings.downloadWhenRoaming,
                    needs = listOf(settings.downloadOverMobileData),
                ),
            ),
            group(
                R.string.settings_downloads_watched,
                switch(
                    name = R.string.pref_player_offer_delete_downloads,
                    summary = R.string.pref_player_offer_delete_downloads_summary,
                    preference = settings.playerOfferDeleteDownloads,
                ),
                PreferenceCategory(
                    nameStringResource = R.string.pref_player_offer_over_apps,
                    descriptionStringRes = R.string.pref_player_offer_over_apps_summary,
                    dependencies = listOf(settings.playerOfferDeleteDownloads),
                    onClick = { send(SettingsEvent.AllowOverOtherApps) },
                ),
            ),
        )

    // ---- The rest

    private fun advanced(): PreferenceCategory =
        page(
            name = R.string.settings_category_advanced,
            summary = R.string.settings_category_advanced_summary,
            icon = R.drawable.ic_wrench,
            group(
                R.string.settings_category_network,
                seconds(R.string.settings_request_timeout, null, settings.requestTimeout),
                seconds(R.string.settings_connect_timeout, null, settings.connectTimeout),
                seconds(R.string.settings_socket_timeout, null, settings.socketTimeout),
            ),
            group(
                R.string.settings_category_cache,
                switch(
                    name = R.string.settings_use_cache_title,
                    summary = R.string.settings_use_cache_summary,
                    preference = settings.imageCache,
                ),
                PreferenceIntInput(
                    nameStringResource = R.string.settings_cache_size,
                    descriptionStringRes = R.string.settings_cache_size_message,
                    dependencies = listOf(settings.imageCache),
                    backendPreference = settings.imageCacheSize,
                    suffixRes = R.string.mb,
                ),
            ),
            group(
                R.string.settings_category_debug,
                link(
                    name = R.string.clear_media_controls,
                    summary = R.string.clear_media_controls_summary,
                    icon = null,
                    event = SettingsEvent.ClearMediaControls,
                ),
            ),
        )

    /** Null when none of them is there on this Android. */
    private fun permissions(): PreferenceCategory? {
        val shown =
            PermissionDefinitions.all
                .map { PreferencePermission(permission = it) }
                .filter { Build.VERSION.SDK_INT >= it.minSdk }
        if (shown.isEmpty()) return null
        return page(
            name = R.string.settings_category_permissions,
            summary = null,
            icon = R.drawable.ic_shield_check,
            PreferenceGroup(preferences = shown),
        )
    }

    // ---- What they're made of

    private fun group(@StringRes name: Int?, vararg preferences: Preference?) =
        PreferenceGroup(nameStringResource = name, preferences = preferences.filterNotNull())

    private fun page(
        @StringRes name: Int,
        @StringRes summary: Int?,
        @DrawableRes icon: Int,
        vararg groups: PreferenceGroup,
    ) =
        PreferenceCategory(
            nameStringResource = name,
            descriptionStringRes = summary,
            iconDrawableId = icon,
            onClick = openPage,
            nestedPreferenceGroups = groups.toList(),
        )

    /** Goes to a page that isn't made here, or does something. */
    private fun link(
        @StringRes name: Int,
        @StringRes summary: Int?,
        @DrawableRes icon: Int?,
        event: SettingsEvent,
    ) =
        PreferenceCategory(
            nameStringResource = name,
            descriptionStringRes = summary,
            iconDrawableId = icon,
            onClick = { send(event) },
        )

    private fun switch(
        @StringRes name: Int,
        @StringRes summary: Int?,
        preference: PreferenceBackend<Boolean>,
        needs: List<PreferenceBackend<Boolean>> = emptyList(),
        @DrawableRes icon: Int? = null,
        onClick: (PreferenceSwitch) -> Unit = {},
    ) =
        PreferenceSwitch(
            nameStringResource = name,
            descriptionStringRes = summary,
            iconDrawableId = icon,
            dependencies = needs,
            onClick = onClick,
            backendPreference = preference,
        )

    /** Seconds to fill in, of something that's saved in milliseconds. */
    private fun seconds(
        @StringRes name: Int,
        @StringRes summary: Int?,
        preference: PreferenceBackend<Long>,
        @StringRes suffix: Int = R.string.seconds,
    ) =
        PreferenceLongInput(
            nameStringResource = name,
            descriptionStringRes = summary,
            backendPreference = preference,
            suffixRes = suffix,
            unit = 1_000L,
        )
}
