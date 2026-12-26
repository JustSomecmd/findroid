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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR

/** Where the row at [index] of [count] can go without being dragged; [to] puts it at a place. */
class Moves(val index: Int, val count: Int, val to: (index: Int) -> Unit)

/** A button with the ways to move a row besides dragging it; nothing for a row on its own. */
@Composable
fun MoveButton(moves: Moves, modifier: Modifier = Modifier) {
    if (moves.count < 2) return
    var open by remember { mutableStateOf(false) }
    val last = moves.count - 1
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
            @Composable
            fun way(label: Int, to: Int) =
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        moves.to(to)
                    },
                )
            // With two rows, up and down are the top and the bottom
            if (moves.index > 1) way(CoreR.string.ta_playlist_move_top, 0)
            if (moves.index > 0) way(CoreR.string.move_up, moves.index - 1)
            if (moves.index < last) way(CoreR.string.move_down, moves.index + 1)
            if (moves.index < last - 1) way(CoreR.string.ta_playlist_move_bottom, last)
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
