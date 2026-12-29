package dev.jdtech.jellyfin.presentation.tube

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlinx.coroutines.launch

/** The parts of a menu from top to bottom, with a line between them. */
enum class MenuGroup {
    /** Playing it, and the play queue. */
    PLAY,
    /** Where it's kept: Watch Later, playlists and topics. */
    KEEP,
    /** Watched and seen. */
    MARK,
    /** Its place in the list it's in. */
    MOVE,
    /** Sharing it, and last what takes it away. */
    LAST,
}

/**
 * Something a menu does, such as leaving a playlist. One with a [short] name shares its row with
 * the next that has one in its [group], where both names fit. What removes or deletes has none, so
 * it isn't tapped by accident.
 */
class VideoMenuAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val group: MenuGroup = MenuGroup.LAST,
    val short: String? = null,
    /** Greyed out while it's false, for what can't be done now but could be. */
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Moves something in the list it's in; two of them, such as up and down, share a row. */
fun moveAction(
    @DrawableRes icon: Int,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) =
    VideoMenuAction(
        icon = icon,
        label = label,
        group = MenuGroup.MOVE,
        short = label,
        enabled = enabled,
        onClick = onClick,
    )

/**
 * Where a tap does [onClick], and holding it [onHold], which opens the menu that's [menu]. It
 * vibrates once, before [onHold]. Compose would by itself only after it, which is felt as a second
 * time where there's something to look up first, as for a video.
 */
@Composable
internal fun Modifier.menuClickable(
    @StringRes menu: Int,
    onClick: () -> Unit,
    onHold: () -> Unit,
): Modifier {
    val haptic = LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick,
        onLongClickLabel = stringResource(menu),
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onHold()
        },
        hapticFeedbackEnabled = false,
    )
}

/** A row of a menu, with one action or two side by side. */
internal class MenuRow(val first: VideoMenuAction, val second: VideoMenuAction? = null)

/** The rows of each group there is, in the order of the groups and within them of [actions]. */
internal fun menuRows(actions: List<VideoMenuAction>): List<List<MenuRow>> =
    MenuGroup.entries
        .map { group -> actions.filter { it.group == group } }
        .filter { it.isNotEmpty() }
        .map { inGroup ->
            buildList {
                var at = 0
                while (at < inGroup.size) {
                    val first = inGroup[at]
                    val second = inGroup.getOrNull(at + 1)
                    val shared = first.short != null && second?.short != null
                    add(MenuRow(first, second.takeIf { shared }))
                    at += if (shared) 2 else 1
                }
            }
        }

/**
 * Where the second column starts in rows of two, given for each from where to where it can: at
 * [usual] or as near as the names allow, the same in all of them where that's possible, else in
 * each as it suits it. It's null in a row that has no room for both names.
 */
internal fun secondColumns(room: List<IntRange>, usual: Int): List<Int?> {
    val fitting = room.filterNot { it.isEmpty() }
    if (fitting.isEmpty()) return room.map { null }
    val all = fitting.maxOf { it.first }..fitting.minOf { it.last }
    val shared = if (all.isEmpty()) null else usual.coerceIn(all)
    return room.map { if (it.isEmpty()) null else shared ?: usual.coerceIn(it) }
}

/**
 * A menu from the foot of the screen: what it's for at its top, with its [picture], then [note] and
 * the [actions] in their groups. A tap does one and closes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MenuSheet(
    title: String,
    subtitle: String?,
    actions: List<VideoMenuAction>,
    onDismiss: () -> Unit,
    picture: @Composable () -> Unit,
    note: @Composable () -> Unit = {},
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            MenuHeading(title = title, subtitle = subtitle, picture = picture)
            HorizontalDivider()
            note()
            MenuRows(actions) { action ->
                action.onClick()
                scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
            }
            Spacer(Modifier.size(MaterialTheme.spacings.medium))
        }
    }
}

@Composable
private fun MenuHeading(title: String, subtitle: String?, picture: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.default,
                end = MaterialTheme.spacings.default,
                bottom = MaterialTheme.spacings.medium,
            ),
    ) {
        picture()
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MenuRows(actions: List<VideoMenuAction>, onPick: (VideoMenuAction) -> Unit) {
    val groups = menuRows(actions)
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val starts =
            with(density) {
                fun wide(name: String?) =
                    measurer.measure(name.orEmpty(), style, softWrap = false).size.width
                val shared = groups.flatten().filter { it.second != null }
                val room = shared.map { row ->
                    val from = FirstColumn.around.roundToPx() + wide(row.first.short)
                    val to = width - SecondColumn.around.roundToPx() - wide(row.second?.short)
                    from..to
                }
                shared.zip(secondColumns(room, width / 2 + SecondColumnShift.roundToPx())).toMap()
            }
        Column {
            groups.forEachIndexed { index, rows ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                rows.forEach { row ->
                    val start = starts[row]
                    if (row.second == null || start == null) {
                        listOfNotNull(row.first, row.second).forEach { action ->
                            MenuLine(
                                action = action,
                                name = action.label,
                                onPick = onPick,
                                modifier = Modifier.fillMaxWidth(),
                                end = FirstColumn.start,
                            )
                        }
                    } else {
                        Row {
                            MenuLine(
                                action = row.first,
                                name = row.first.short.orEmpty(),
                                onPick = onPick,
                                modifier = Modifier.width(with(density) { start.toDp() }),
                            )
                            MenuLine(
                                action = row.second,
                                name = row.second.short.orEmpty(),
                                onPick = onPick,
                                modifier = Modifier.weight(1f),
                                column = SecondColumn,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** An action by its [name], which may be its short one; a screen reader says it in full. */
@Composable
private fun MenuLine(
    action: VideoMenuAction,
    name: String,
    onPick: (VideoMenuAction) -> Unit,
    modifier: Modifier = Modifier,
    column: MenuColumn = FirstColumn,
    end: Dp = 4.dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .clickable(
                    enabled = action.enabled,
                    onClickLabel = action.label.takeIf { it != name },
                ) {
                    onPick(action)
                }
                .alpha(if (action.enabled) 1f else DISABLED_ALPHA)
                .padding(start = column.start, end = end, top = 14.dp, bottom = 14.dp),
    ) {
        Icon(
            painter = painterResource(action.icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(IconSize),
        )
        Spacer(Modifier.width(column.gap))
        Text(text = name, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Where a column has its icon, and how far its name is from that. */
private class MenuColumn(val start: Dp, val gap: Dp) {
    /** What a name needs besides its own width, with a little to spare after it. */
    val around = start + IconSize + gap + 8.dp
}

private val IconSize = 22.dp
private val FirstColumn = MenuColumn(start = 24.dp, gap = 24.dp)
private val SecondColumn = MenuColumn(start = 8.dp, gap = 16.dp)

/** How far past the middle the second column is, as the first has more room before its names. */
private val SecondColumnShift = 12.dp

// Material's for what can't be tapped
private const val DISABLED_ALPHA = 0.38f
