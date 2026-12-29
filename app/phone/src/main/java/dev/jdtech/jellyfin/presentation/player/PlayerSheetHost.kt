package dev.jdtech.jellyfin.presentation.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.Marking
import dev.jdtech.jellyfin.player.local.presentation.PlayerUiState
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.player.local.presentation.TrackChoice

/**
 * The menu behind the cogwheel, with [menuLines], and the lists to choose from, whichever is open
 * over the video ([sheet]), in the look [inSheet]. A segment that's looked at before it's saved
 * comes before those.
 */
@Composable
internal fun PlayerSheetHost(
    sheet: PlayerSheet?,
    playing: PlayerUiState,
    viewModel: PlayerViewModel,
    menuLines: @Composable () -> List<PlayerMenuLine>,
    accent: Color?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val marking by viewModel.marker.marking.collectAsStateWithLifecycle()
    val draft = marking as? Marking.Draft
    if (sheet == null && draft == null) return
    CompositionLocalProvider(LocalPlayerLook provides LocalPlayerLook.current.inSheet()) {
        if (draft != null) {
            SegmentSheet(draft, viewModel.marker) {
                viewModel.marker.save()
                context.toast(context.getString(PlayerR.string.player_segment_saved))
            }
            return@CompositionLocalProvider
        }
        when (sheet) {
            null -> Unit
            PlayerSheet.MENU -> PlayerMenuSheet(menuLines(), accent, onDismiss)
            PlayerSheet.QUALITY ->
                QualitySheet(playing.currentQuality, viewModel::selectQuality, onDismiss)
            PlayerSheet.SPEED ->
                SpeedSheet(
                    speed = playing.speed,
                    onSpeed = viewModel::selectSpeed,
                    onDismiss = onDismiss,
                    fullScreen = true,
                )
            PlayerSheet.AUDIO_TRACK ->
                TrackSheet(
                    title = PlayerR.string.select_audio_track,
                    tracks = playing.audioTracks,
                    onPick = { viewModel.tracks.pick(C.TRACK_TYPE_AUDIO, it) },
                    onDismiss = onDismiss,
                )
            PlayerSheet.CAPTIONS ->
                TrackSheet(
                    title = PlayerR.string.select_subtitle_track,
                    tracks = playing.captions,
                    onPick = { viewModel.tracks.pick(C.TRACK_TYPE_TEXT, it) },
                    onDismiss = onDismiss,
                )
            PlayerSheet.CHAPTERS ->
                PlayerChoiceSheet(
                    title = stringResource(PlayerR.string.chapters),
                    choices = chapterChoices(playing.currentChapters),
                    selected = remember { viewModel.chapters.current },
                    onPick = {
                        viewModel.chapters.goTo(it)
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
            PlayerSheet.SLEEP_TIMER -> SleepTimerSheet(playing, viewModel, onDismiss)
            PlayerSheet.SEGMENTS ->
                SegmentListSheet(
                    marked = playing.marked,
                    onPick = {
                        onDismiss()
                        viewModel.marker.edit(it.id)
                    },
                    onDismiss = onDismiss,
                )
            PlayerSheet.PLAYBACK_INFO ->
                PlaybackInfoDialog(
                    info = { playbackInfo(viewModel) },
                    onCopy = {
                        copyPlaybackInfo(context, playbackInfo(viewModel))
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
        }
    }
}

/**
 * The original file or a lower quality converted by the server. Only the sound has a button of its
 * own, which goes on in the app's audio player; when the video plays only its sound already, as
 * Settings can start it, none is ticked.
 */
@Composable
private fun QualitySheet(
    current: StreamQuality,
    onPick: (StreamQuality) -> Unit,
    onDismiss: () -> Unit,
) {
    val qualities = StreamQuality.entries.filter { it != StreamQuality.AUDIO_ONLY }
    PlayerChoiceSheet(
        title = stringResource(PlayerR.string.select_quality),
        choices =
            qualities.map {
                if (it == StreamQuality.ORIGINAL) {
                    stringResource(PlayerR.string.quality_original_summary)
                } else it.label
            },
        selected = qualities.indexOf(current).takeIf { it >= 0 },
        onPick = {
            onPick(qualities[it])
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

/** The tracks to pick from, or none of them (null), which comes first. */
@Composable
private fun TrackSheet(
    @StringRes title: Int,
    tracks: TrackChoice,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerChoiceSheet(
        title = stringResource(title),
        choices = listOf(stringResource(PlayerR.string.none)) + tracks.names,
        selected = (tracks.selected ?: -1) + 1,
        onPick = {
            onPick(if (it == 0) null else it - 1)
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun SleepTimerSheet(
    playing: PlayerUiState,
    viewModel: PlayerViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    SleepSheet(
        timer = playing.sleepTimer,
        sleep = viewModel.sleep,
        onMinutes = { minutes ->
            viewModel.sleep.setMinutes(minutes)
            val length =
                context.resources.getQuantityString(
                    PlayerR.plurals.player_sleep_minutes,
                    minutes,
                    minutes,
                )
            context.toast(context.getString(PlayerR.string.player_sleep_set, length))
            onDismiss()
        },
        onAtEnd = {
            viewModel.sleep.setAtEnd()
            context.toast(context.getString(PlayerR.string.player_sleep_set_end))
            onDismiss()
        },
        onAdd = viewModel.sleep::addMinutes,
        rewind = viewModel.rewind,
        onRewind = {
            viewModel.rewind.back(playOn = true)
            onDismiss()
        },
        onOff = {
            viewModel.sleep.cancel()
            context.toast(context.getString(PlayerR.string.player_sleep_cancelled))
            onDismiss()
        },
        onDismiss = onDismiss,
        fullScreen = true,
    )
}

private fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

/**
 * What's playing and how: formats, decoders, frames, and how well sound and picture are in step,
 * with what happened to them lately under it.
 */
private fun playbackInfo(viewModel: PlayerViewModel): String {
    val info =
        viewModel.engine.info(viewModel.uiState.value.currentQuality).joinToString("\n") {
            (label, value) ->
            "$label: $value"
        }
    val record = viewModel.engine.record().joinToString("\n")
    return listOf(info, record).filter { it.isNotEmpty() }.joinToString("\n\n")
}

/** Puts the Playback info on the clipboard, with which app and phone it's from. */
private fun copyPlaybackInfo(context: Context, info: String) {
    val version =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    val text = buildString {
        append("Tubedroid ${version.orEmpty()}\n")
        append("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n\n")
        append(info)
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(
        ClipData.newPlainText(context.getString(PlayerR.string.player_playback_info), text)
    )
    // From Android 13 the phone shows what was copied itself
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        context.toast(context.getString(PlayerR.string.player_playback_info_copied))
    }
}
