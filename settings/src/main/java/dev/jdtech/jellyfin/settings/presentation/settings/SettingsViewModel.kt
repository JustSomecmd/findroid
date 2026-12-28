package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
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
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(private val appPreferences: AppPreferences) :
    ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<SettingsEvent>()
    val events = eventsChannel.receiveAsFlow()

    private val permissionPreferences =
        PermissionDefinitions.all.map { permission ->
            PreferencePermission(permission = permission)
        }

    private val permissionsPreferenceGroup =
        PreferenceGroup(
            preferences =
                listOf(
                    PreferenceCategory(
                        nameStringResource = R.string.settings_category_permissions,
                        iconDrawableId = R.drawable.ic_shield_check,
                        onClick = ::openPage,
                        nestedPreferenceGroups =
                            listOf(PreferenceGroup(preferences = permissionPreferences)),
                    )
                )
        )

    private val sleepPreferences =
        listOf(
            PreferenceSwitch(
                nameStringResource = R.string.pref_sleep_skip_sponsors,
                descriptionStringRes = R.string.pref_sleep_skip_sponsors_summary,
                backendPreference = appPreferences.sleepSkipSponsors,
            ),
            PreferenceSelect(
                nameStringResource = R.string.pref_sleep_fade,
                descriptionStringRes = R.string.pref_sleep_fade_summary,
                backendPreference = appPreferences.sleepFade,
                options = R.array.sleep_fade,
                optionValues = R.array.sleep_fade_values,
            ),
            PreferenceSelect(
                nameStringResource = R.string.pref_sleep_rewind,
                descriptionStringRes = R.string.pref_sleep_rewind_summary,
                backendPreference = appPreferences.sleepRewind,
                options = R.array.sleep_rewind,
                optionValues = R.array.sleep_rewind_values,
            ),
            PreferenceSelect(
                nameStringResource = R.string.pref_sleep_rewind_length,
                descriptionStringRes = R.string.pref_sleep_rewind_length_summary,
                backendPreference = appPreferences.sleepRewindLength,
                options = R.array.sleep_rewind_length,
                optionValues = R.array.sleep_rewind_length_values,
            ),
            PreferenceSwitch(
                nameStringResource = R.string.pref_sleep_no_questions,
                descriptionStringRes = R.string.pref_sleep_no_questions_summary,
                backendPreference = appPreferences.sleepNoQuestions,
            ),
            PreferenceSelect(
                nameStringResource = R.string.pref_sleep_dim,
                descriptionStringRes = R.string.pref_sleep_dim_summary,
                backendPreference = appPreferences.sleepDim,
                options = R.array.sleep_dim,
                optionValues = R.array.sleep_dim_values,
            ),
        )

    // What was watched each day, which the coordinator keeps
    private val watchHistoryGroup =
        PreferenceGroup(
            preferences =
                listOf(
                    PreferenceCategory(
                        nameStringResource = R.string.settings_watch_history,
                        descriptionStringRes = R.string.settings_watch_history_summary,
                        iconDrawableId = R.drawable.ic_history,
                        onClick = { send(SettingsEvent.NavigateToWatchHistory) },
                    )
                )
        )

    private val topLevelPreferences =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.offline_mode,
                            descriptionStringRes = R.string.offline_mode_summary,
                            iconDrawableId = R.drawable.ic_server_off,
                            onClick = { send(SettingsEvent.RestartActivity) },
                            backendPreference = appPreferences.offlineMode,
                        )
                    )
            ),
            watchHistoryGroup,
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_language,
                            iconDrawableId = R.drawable.ic_languages,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceAppLanguage(
                                                    nameStringResource = R.string.app_language,
                                                    iconDrawableId = R.drawable.ic_languages,
                                                    enabled =
                                                        Build.VERSION.SDK_INT >=
                                                            Build.VERSION_CODES.TIRAMISU,
                                                )
                                            )
                                    ),
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string.settings_preferred_audio_language,
                                                    iconDrawableId = R.drawable.ic_speaker,
                                                    backendPreference =
                                                        appPreferences.preferredAudioLanguage,
                                                    options = R.array.languages,
                                                    optionValues = R.array.languages_values,
                                                    optionsIncludeNull = true,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string
                                                            .settings_preferred_subtitle_language,
                                                    iconDrawableId = R.drawable.ic_closed_caption,
                                                    backendPreference =
                                                        appPreferences.preferredSubtitleLanguage,
                                                    options = R.array.languages,
                                                    optionValues = R.array.languages_values,
                                                    optionsIncludeNull = true,
                                                ),
                                            )
                                    ),
                                ),
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_interface,
                            iconDrawableId = R.drawable.ic_layout_dashboard,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        nameStringResource = R.string.settings_category_appearance,
                                        preferences =
                                            listOf(
                                                PreferenceSelect(
                                                    nameStringResource = R.string.theme,
                                                    backendPreference = appPreferences.theme,
                                                    onUpdate = { value ->
                                                        send(
                                                            SettingsEvent.UpdateTheme(
                                                                value ?: "system"
                                                            )
                                                        )
                                                    },
                                                    options = R.array.theme,
                                                    optionValues = R.array.theme_values,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.dynamic_colors,
                                                    descriptionStringRes =
                                                        R.string.dynamic_colors_summary,
                                                    enabled =
                                                        Build.VERSION.SDK_INT >=
                                                            Build.VERSION_CODES.S,
                                                    backendPreference =
                                                        appPreferences.dynamicColors,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource = R.string.accent_color,
                                                    descriptionStringRes =
                                                        R.string.accent_color_summary,
                                                    backendPreference = appPreferences.accentColor,
                                                    options = R.array.accent_colors,
                                                    optionValues = R.array.accent_colors_values,
                                                    optionColors = R.array.accent_colors_swatches,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.bottom_bar,
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.tabs_open_on_phone,
                                                    descriptionStringRes =
                                                        R.string.tabs_open_on_phone_summary,
                                                    backendPreference =
                                                        appPreferences.tabsOpenOnPhone,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.bar_gestures_swapped,
                                                    descriptionStringRes =
                                                        R.string.bar_gestures_swapped_summary,
                                                    backendPreference =
                                                        appPreferences.barGesturesSwapped,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.extra_info,
                                                    descriptionStringRes =
                                                        R.string.extra_info_summary,
                                                    backendPreference =
                                                        appPreferences.displayExtraInfo,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.show_all_episodes,
                                                    descriptionStringRes =
                                                        R.string.show_all_episodes_summary,
                                                    backendPreference =
                                                        appPreferences.showAllEpisodes,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.episode_links_to_show,
                                                    descriptionStringRes =
                                                        R.string.episode_links_to_show_summary,
                                                    backendPreference =
                                                        appPreferences.episodeLinksToShow,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.hide_episode_numbers,
                                                    descriptionStringRes =
                                                        R.string.hide_episode_numbers_summary,
                                                    backendPreference =
                                                        appPreferences.hideEpisodeNumbers,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.episode_title_first,
                                                    descriptionStringRes =
                                                        R.string.episode_title_first_summary,
                                                    backendPreference =
                                                        appPreferences.episodeTitleFirst,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.pref_cast_movies,
                                                    backendPreference =
                                                        appPreferences.showCastMovies,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.pref_cast_shows,
                                                    backendPreference =
                                                        appPreferences.showCastShows,
                                                ),
                                            )
                                    ),
                                ),
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_player,
                            iconDrawableId = R.drawable.ic_play,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceCategory(
                                                    nameStringResource = R.string.subtitles,
                                                    descriptionStringRes =
                                                        R.string.subtitles_summary,
                                                    iconDrawableId = R.drawable.ic_closed_caption,
                                                    onClick = {
                                                        send(
                                                            SettingsEvent.LaunchIntent(
                                                                Intent(
                                                                    Settings
                                                                        .ACTION_CAPTIONING_SETTINGS
                                                                )
                                                            )
                                                        )
                                                    },
                                                )
                                            )
                                    ),
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string.pref_player_stream_quality,
                                                    backendPreference =
                                                        appPreferences.playerStreamQuality,
                                                    options = R.array.stream_quality,
                                                    optionValues = R.array.stream_quality_values,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_background_playback,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_background_playback_summary,
                                                    backendPreference =
                                                        appPreferences.playerBackgroundPlayback,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_background_audio_only,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_background_audio_only_summary,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences.playerBackgroundPlayback
                                                        ),
                                                    backendPreference =
                                                        appPreferences.playerBackgroundAudioOnly,
                                                ),
                                                PreferenceCategory(
                                                    nameStringResource =
                                                        R.string.pref_player_buttons,
                                                    descriptionStringRes =
                                                        R.string.pref_player_buttons_summary,
                                                    onClick = {
                                                        send(SettingsEvent.NavigateToPlayerButtons)
                                                    },
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_autoplay,
                                                    descriptionStringRes =
                                                        R.string.pref_player_autoplay_summary,
                                                    backendPreference =
                                                        appPreferences.playerAutoplay,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_autoplay_jrwi,
                                                    descriptionStringRes =
                                                        R.string.pref_player_autoplay_jrwi_summary,
                                                    backendPreference =
                                                        appPreferences.playerAutoplayJrwi,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string.pref_player_after_rolled,
                                                    descriptionStringRes =
                                                        R.string.pref_player_after_rolled_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerAutoplayJrwi),
                                                    backendPreference =
                                                        appPreferences.playerAfterRolled,
                                                    options = R.array.after_rolled,
                                                    optionValues = R.array.after_rolled_values,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string.pref_player_at_rolled_end,
                                                    descriptionStringRes =
                                                        R.string.pref_player_at_rolled_end_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerAutoplayJrwi),
                                                    backendPreference =
                                                        appPreferences.playerAtRolledEnd,
                                                    options = R.array.at_rolled_end,
                                                    optionValues = R.array.at_rolled_end_values,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string.pref_player_jrwi_next_version,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_jrwi_next_version_summary,
                                                    backendPreference =
                                                        appPreferences.playerJrwiNextVersion,
                                                    options = R.array.jrwi_next_version,
                                                    optionValues = R.array.jrwi_next_version_values,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_jrwi_titles,
                                                    descriptionStringRes =
                                                        R.string.pref_player_jrwi_titles_summary,
                                                    backendPreference =
                                                        appPreferences.playerJrwiTitles,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_offer_delete_downloads,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_offer_delete_downloads_summary,
                                                    backendPreference =
                                                        appPreferences.playerOfferDeleteDownloads,
                                                ),
                                                PreferenceCategory(
                                                    nameStringResource =
                                                        R.string.pref_player_offer_over_apps,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_offer_over_apps_summary,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences
                                                                .playerOfferDeleteDownloads
                                                        ),
                                                    onClick = {
                                                        send(SettingsEvent.AllowOverOtherApps)
                                                    },
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_accent_controls,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_accent_controls_summary,
                                                    backendPreference =
                                                        appPreferences.playerAccentControls,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_sync_guard,
                                                    descriptionStringRes =
                                                        R.string.pref_player_sync_guard_summary,
                                                    backendPreference =
                                                        appPreferences.playerSyncGuard,
                                                ),
                                            )
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.sleep_timer,
                                        preferences = sleepPreferences,
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.gestures,
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.player_gestures,
                                                    backendPreference =
                                                        appPreferences.playerGestures,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_gestures_vb,
                                                    descriptionStringRes =
                                                        R.string.player_gestures_vb_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerGestures),
                                                    backendPreference =
                                                        appPreferences.playerGesturesVB,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_gestures_seek,
                                                    descriptionStringRes =
                                                        R.string.player_gestures_seek_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerGestures),
                                                    backendPreference =
                                                        appPreferences.playerGesturesSeek,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_gestures_zoom,
                                                    descriptionStringRes =
                                                        R.string.player_gestures_zoom_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerGestures),
                                                    backendPreference =
                                                        appPreferences.playerGesturesZoom,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_gestures_chapter_skip,
                                                    descriptionStringRes =
                                                        R.string
                                                            .player_gestures_chapter_skip_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerGestures),
                                                    backendPreference =
                                                        appPreferences.playerGesturesChapterSkip,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_brightness_remember,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences.playerGestures,
                                                            appPreferences.playerGesturesVB,
                                                        ),
                                                    backendPreference =
                                                        appPreferences
                                                            .playerGesturesBrightnessRemember,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.player_start_maximized,
                                                    descriptionStringRes =
                                                        R.string.player_start_maximized_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerGestures),
                                                    backendPreference =
                                                        appPreferences.playerGesturesStartMaximized,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.seeking,
                                        preferences =
                                            listOf(
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string.seek_back_increment,
                                                    backendPreference =
                                                        appPreferences.playerSeekBackInc,
                                                    suffixRes = R.string.ms,
                                                ),
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string.seek_forward_increment,
                                                    backendPreference =
                                                        appPreferences.playerSeekForwardInc,
                                                    suffixRes = R.string.ms,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_chapter_markers,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_chapter_markers_summary,
                                                    backendPreference =
                                                        appPreferences.playerChapterMarkers,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.media_segments,
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_skip_button,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_media_segments_skip_button_summary,
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsSkipButton,
                                                ),
                                                PreferenceMultiSelect(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_skip_button_type,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences
                                                                .playerMediaSegmentsSkipButton
                                                        ),
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsSkipButtonType,
                                                    options = R.array.media_segments_type,
                                                    optionValues =
                                                        R.array.media_segments_type_values,
                                                ),
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_skip_button_duration,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences
                                                                .playerMediaSegmentsSkipButton
                                                        ),
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsSkipButtonDuration,
                                                    suffixRes = R.string.seconds,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_auto_skip,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_media_segments_auto_skip_summary,
                                                    backendPreference =
                                                        appPreferences.playerMediaSegmentsAutoSkip,
                                                ),
                                                PreferenceSelect(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_auto_skip_mode,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences
                                                                .playerMediaSegmentsAutoSkip
                                                        ),
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsAutoSkipMode,
                                                    options = R.array.media_segments_auto_skip,
                                                    optionValues =
                                                        R.array.media_segments_auto_skip_values,
                                                ),
                                                PreferenceMultiSelect(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_auto_skip_type,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences
                                                                .playerMediaSegmentsAutoSkip
                                                        ),
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsAutoSkipType,
                                                    options = R.array.media_segments_type,
                                                    optionValues =
                                                        R.array.media_segments_type_values,
                                                ),
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_media_segments_next_episode_threshold,
                                                    backendPreference =
                                                        appPreferences
                                                            .playerMediaSegmentsNextEpisodeThreshold,
                                                    suffixRes = R.string.ms,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.trickplay,
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.pref_player_trickplay,
                                                    descriptionStringRes =
                                                        R.string.pref_player_trickplay_summary,
                                                    backendPreference =
                                                        appPreferences.playerTrickplay,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string
                                                            .pref_player_gestures_seek_trickplay,
                                                    descriptionStringRes =
                                                        R.string
                                                            .pref_player_gestures_seek_trickplay_summary,
                                                    dependencies =
                                                        listOf(appPreferences.playerTrickplay),
                                                    backendPreference =
                                                        appPreferences.playerGesturesSeekTrickplay,
                                                ),
                                            ),
                                    ),
                                    PreferenceGroup(
                                        nameStringResource = R.string.picture_in_picture,
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.picture_in_picture_gesture,
                                                    descriptionStringRes =
                                                        R.string.picture_in_picture_gesture_summary,
                                                    backendPreference =
                                                        appPreferences.playerPipGesture,
                                                )
                                            ),
                                    ),
                                ),
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_tubearchivist,
                            descriptionStringRes = R.string.settings_category_tubearchivist_summary,
                            iconDrawableId = R.drawable.ic_tubearchivist,
                            onClick = { send(SettingsEvent.NavigateToTubeArchivist) },
                        ),
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_jrwi,
                            descriptionStringRes = R.string.settings_category_jrwi_summary,
                            iconDrawableId = R.drawable.ic_dice,
                            onClick = { send(SettingsEvent.NavigateToJrwi) },
                        ),
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_coordinator,
                            descriptionStringRes = R.string.settings_category_coordinator_summary,
                            iconDrawableId = R.drawable.ic_share_2,
                            onClick = { send(SettingsEvent.NavigateToCoordinator) },
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_new_item_notifications,
                            descriptionStringRes = R.string.pref_new_item_notifications_summary,
                            iconDrawableId = R.drawable.ic_bell,
                            backendPreference = appPreferences.newItemNotifications,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.settings_tubearchivist_bot_notifications,
                            descriptionStringRes =
                                R.string.settings_tubearchivist_bot_notifications_summary,
                            iconDrawableId = R.drawable.ic_bot,
                            backendPreference = appPreferences.tubeArchivistBotNotifications,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.settings_ta_removed_notifications,
                            descriptionStringRes =
                                R.string.settings_ta_removed_notifications_summary,
                            iconDrawableId = R.drawable.ic_youtube,
                            backendPreference = appPreferences.taRemovedNotifications,
                        ),
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.users,
                            iconDrawableId = R.drawable.ic_user,
                            onClick = { send(SettingsEvent.NavigateToUsers) },
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_servers,
                            iconDrawableId = R.drawable.ic_server,
                            onClick = { send(SettingsEvent.NavigateToServers) },
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.title_download,
                            iconDrawableId = R.drawable.ic_download,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.download_mobile_data,
                                                    backendPreference =
                                                        appPreferences.downloadOverMobileData,
                                                ),
                                                PreferenceSwitch(
                                                    nameStringResource = R.string.download_roaming,
                                                    dependencies =
                                                        listOf(
                                                            appPreferences.downloadOverMobileData
                                                        ),
                                                    backendPreference =
                                                        appPreferences.downloadWhenRoaming,
                                                ),
                                            )
                                    )
                                ),
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_storage,
                            descriptionStringRes = R.string.settings_category_storage_summary,
                            iconDrawableId = R.drawable.ic_hard_drive,
                            onClick = { send(SettingsEvent.NavigateToStorage) },
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_network,
                            iconDrawableId = R.drawable.ic_network,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string.settings_request_timeout,
                                                    backendPreference =
                                                        appPreferences.requestTimeout,
                                                    suffixRes = R.string.ms,
                                                ),
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string.settings_connect_timeout,
                                                    backendPreference =
                                                        appPreferences.connectTimeout,
                                                    suffixRes = R.string.ms,
                                                ),
                                                PreferenceLongInput(
                                                    nameStringResource =
                                                        R.string.settings_socket_timeout,
                                                    backendPreference =
                                                        appPreferences.socketTimeout,
                                                    suffixRes = R.string.ms,
                                                ),
                                            )
                                    )
                                ),
                        )
                    )
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceCategory(
                            nameStringResource = R.string.settings_category_cache,
                            iconDrawableId = R.drawable.ic_hard_drive,
                            onClick = ::openPage,
                            nestedPreferenceGroups =
                                listOf(
                                    PreferenceGroup(
                                        preferences =
                                            listOf(
                                                PreferenceSwitch(
                                                    nameStringResource =
                                                        R.string.settings_use_cache_title,
                                                    descriptionStringRes =
                                                        R.string.settings_use_cache_summary,
                                                    backendPreference = appPreferences.imageCache,
                                                ),
                                                PreferenceIntInput(
                                                    nameStringResource =
                                                        R.string.settings_cache_size,
                                                    descriptionStringRes =
                                                        R.string.settings_cache_size_message,
                                                    dependencies =
                                                        listOf(appPreferences.imageCache),
                                                    backendPreference =
                                                        appPreferences.imageCacheSize,
                                                    suffixRes = R.string.mb,
                                                ),
                                            )
                                    )
                                ),
                        )
                    )
            ),
        ) +
            // Show the Permissions category only if at least one permission applies on this Android
            // version.
            (if (permissionPreferences.any { Build.VERSION.SDK_INT >= it.minSdk }) {
                listOf(permissionsPreferenceGroup)
            } else {
                emptyList()
            }) +
            listOf(
                PreferenceGroup(
                    preferences =
                        listOf(
                            PreferenceCategory(
                                nameStringResource = R.string.settings_category_debug,
                                descriptionStringRes = R.string.settings_category_debug_summary,
                                iconDrawableId = R.drawable.ic_bug,
                                onClick = ::openPage,
                                nestedPreferenceGroups =
                                    listOf(
                                        PreferenceGroup(
                                            preferences =
                                                listOf(
                                                    PreferenceCategory(
                                                        nameStringResource =
                                                            R.string.clear_media_controls,
                                                        descriptionStringRes =
                                                            R.string.clear_media_controls_summary,
                                                        onClick = {
                                                            send(SettingsEvent.ClearMediaControls)
                                                        },
                                                    )
                                                )
                                        )
                                    ),
                            )
                        )
                ),
                PreferenceGroup(
                    preferences =
                        listOf(
                            PreferenceCategory(
                                nameStringResource = R.string.about,
                                iconDrawableId = R.drawable.ic_info,
                                onClick = { send(SettingsEvent.NavigateToAbout) },
                            )
                        )
                ),
            )

    fun loadPreferences(indexes: List<Int>) {
        viewModelScope.launch {
            var preferences = topLevelPreferences

            // Show preferences based on the name of the parent
            for (index in indexes) {
                // If index is root (Settings) don't search for category
                if (index == R.string.title_settings) {
                    break
                }
                val preference =
                    preferences
                        .flatMap { it.preferences }
                        .filterIsInstance<PreferenceCategory>()
                        .find { it.nameStringResource == index }
                if (preference != null) {
                    preferences = preference.nestedPreferenceGroups
                }
            }

            // The watch history only with a coordinator to ask for it
            if (
                appPreferences.getValue(appPreferences.offlineMode) ||
                    appPreferences.getValue(appPreferences.coordinatorUrl).isNullOrBlank()
            ) {
                preferences = preferences - watchHistoryGroup
            }

            // What this phone's Android has, as it's saved now
            preferences =
                preferences
                    .map { group ->
                        group.copy(
                            preferences =
                                group.preferences
                                    .filter { Build.VERSION.SDK_INT >= (it.minSdk ?: 0) }
                                    .map { it.read(appPreferences) }
                        )
                    }
                    .filter { it.preferences.isNotEmpty() }

            _state.emit(_state.value.copy(preferenceGroups = preferences))
        }
    }

    fun onAction(action: SettingsAction) {
        if (action is SettingsAction.OnUpdate) action.preference.save(appPreferences)
    }

    private fun openPage(preference: Preference) =
        send(SettingsEvent.NavigateToSettings(listOf(preference.nameStringResource)))

    private fun send(event: SettingsEvent) {
        viewModelScope.launch { eventsChannel.send(event) }
    }
}
