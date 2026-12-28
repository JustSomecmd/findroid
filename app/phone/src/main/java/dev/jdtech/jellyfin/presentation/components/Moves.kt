package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR

/** Where the row at [index] of [count] can go without being dragged; [to] puts it at a place. */
class Moves(val index: Int, val count: Int, val to: (index: Int) -> Unit) {
    /** What each way is called, and the place it goes to. */
    internal val ways: List<Pair<Int, Int>>
        get() = buildList {
            val last = count - 1
            // With two rows, up and down are the top and the bottom
            if (index > 1) add(CoreR.string.ta_playlist_move_top to 0)
            if (index > 0) add(CoreR.string.move_up to index - 1)
            if (index < last) add(CoreR.string.move_down to index + 1)
            if (index < last - 1) add(CoreR.string.ta_playlist_move_bottom to last)
        }
}

/** Has the ways to move a row for a screen reader alone, where others drag it. */
@Composable
fun Modifier.moveActions(moves: Moves): Modifier {
    val resources = LocalResources.current
    return semantics {
        customActions =
            moves.ways.map { (label, to) ->
                CustomAccessibilityAction(resources.getString(label)) {
                    moves.to(to)
                    true
                }
            }
    }
}

/** A button with the ways to move a row besides dragging it; nothing for a row on its own. */
@Composable
fun MoveButton(moves: Moves, modifier: Modifier = Modifier) {
    if (moves.count < 2) return
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { open = true }) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_arrow_down_up),
                contentDescription = stringResource(CoreR.string.move_place),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            moves.ways.forEach { (label, to) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        moves.to(to)
                    },
                )
            }
        }
    }
}

/** The list with the item at [from] put at [to]. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    if (from !in indices) this
    else
        toMutableList().apply {
            val item = removeAt(from)
            add(to.coerceIn(0, size), item)
        }
