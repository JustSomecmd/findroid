package dev.jdtech.jellyfin.presentation.player

import android.text.format.DateUtils
import android.view.Window
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.local.R as PlayerR
import kotlinx.coroutines.delay

/** What the video player can open over the video, one at a time. */
internal enum class PlayerSheet {
    MENU,
    QUALITY,
    SPEED,
    AUDIO_TRACK,
    CAPTIONS,
    CHAPTERS,
    SLEEP_TIMER,
    /** The segments that were marked in the video, to change one. */
    SEGMENTS,
    PLAYBACK_INFO,
}

/**
 * A sheet of the players', in their look. With [fullScreen] the phone's own bars stay away, as over
 * the video. What's behind it is darkened unless it [showsBehind].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerBottomSheet(
    onDismiss: () -> Unit,
    fullScreen: Boolean,
    showsBehind: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val look = LocalPlayerLook.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = look.sheet,
        contentColor = look.text,
        scrimColor = if (showsBehind) Color.Transparent else BottomSheetDefaults.ScrimColor,
        dragHandle = { BottomSheetDefaults.DragHandle(color = look.muted) },
    ) {
        if (fullScreen) KeepSystemBarsHidden()
        content()
    }
}

/** A line of the video player's menu. */
internal class PlayerMenuLine(
    val icon: PlayerIcon,
    val title: String,
    val on: Boolean = false,
    /** What it's set to now, such as 1×, shown on the right. */
    val value: String? = null,
    /** Whether it opens a list to choose from, which an arrow shows. */
    val opensChoices: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The menu behind the cogwheel: an icon, a name and the current value on each line. The icons are
 * the bars' own, lit in [accent] while they're on.
 */
@Composable
internal fun PlayerMenuSheet(lines: List<PlayerMenuLine>, accent: Color?, onDismiss: () -> Unit) {
    val look = LocalPlayerLook.current
    PlayerBottomSheet(onDismiss = onDismiss, fullScreen = true) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            lines.forEach { line ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(
                                enabled = line.enabled,
                                role = Role.Button,
                                onClick = line.onClick,
                            )
                            .heightIn(min = 56.dp)
                            .padding(start = 24.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    LitIcon(
                        icon = line.icon,
                        on = line.on,
                        contentDescription = null,
                        tint = look.text,
                        accent = accent,
                        modifier = Modifier.size(ICON_SIZE),
                    )
                    Text(
                        text = line.title,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).padding(start = 24.dp, end = 16.dp),
                    )
                    line.value?.let { value ->
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = look.muted,
                            maxLines = 1,
                            // Track names can be long, and the name of the line comes first
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                    }
                    if (line.opensChoices) {
                        // The down arrow, turned to point right
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_chevron_down),
                            contentDescription = null,
                            tint = look.muted,
                            modifier = Modifier.padding(start = 4.dp).size(20.dp).rotate(-90f),
                        )
                    }
                }
            }
        }
    }
}

/** A list to pick one of [choices] from, with the one picked now ticked, or none for null. */
@Composable
internal fun PlayerChoiceSheet(
    title: String,
    choices: List<String>,
    selected: Int?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val look = LocalPlayerLook.current
    PlayerBottomSheet(onDismiss = onDismiss, fullScreen = true) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        Column(
            modifier =
                Modifier.verticalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(bottom = 16.dp)
        ) {
            choices.forEachIndexed { index, choice ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .selectable(
                                selected = index == selected,
                                role = Role.RadioButton,
                                onClick = { onPick(index) },
                            )
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    RadioButton(
                        selected = index == selected,
                        onClick = null,
                        colors =
                            RadioButtonDefaults.colors(
                                selectedColor = look.accent,
                                unselectedColor = look.muted,
                            ),
                    )
                    Text(
                        text = choice,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
            }
        }
    }
}

/** What the chapters are called in their list, each with when it starts. */
@Composable
internal fun chapterChoices(chapters: List<PlayerChapter>): List<String> =
    chapters.mapIndexed { index, chapter ->
        val name =
            chapter.name?.takeIf { it.isNotBlank() }
                ?: stringResource(PlayerR.string.chapter_number, index + 1)
        "${DateUtils.formatElapsedTime(chapter.startPosition / 1000)}  $name"
    }

/** What's playing and how, as [info] has it, read again every second while it's open. */
@Composable
internal fun PlaybackInfoDialog(info: () -> String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    val look = LocalPlayerLook.current
    val text by
        produceState(initialValue = remember { info() }) {
            while (true) {
                delay(1000)
                value = info()
            }
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = look.sheet,
        titleContentColor = look.text,
        textContentColor = look.muted,
        title = { Text(stringResource(PlayerR.string.player_playback_info)) },
        text = {
            KeepSystemBarsHidden()
            // More lines than fit the screen held sideways
            SelectionContainer(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text = text, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onCopy) { Text(stringResource(android.R.string.copy)) }
        },
    )
}

/**
 * Keeps the phone's bars hidden while a dialog or sheet, which has a window of its own, is open.
 */
@Composable
private fun KeepSystemBarsHidden() {
    val view = LocalView.current
    LaunchedEffect(view) { (view.parent as? DialogWindowProvider)?.window?.hideSystemBars() }
}

/** Has the player fill the screen, with the system's bars back on a swipe from the edge. */
internal fun Window.hideSystemBars() {
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}
