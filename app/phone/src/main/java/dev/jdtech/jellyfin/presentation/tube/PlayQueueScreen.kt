package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.taVideoId
import dev.jdtech.jellyfin.film.presentation.tube.PlayQueueViewModel
import dev.jdtech.jellyfin.film.presentation.tube.VideoActionsViewModel
import dev.jdtech.jellyfin.playqueue.PlayQueue
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.components.Moves
import dev.jdtech.jellyfin.presentation.components.ReorderableItem
import dev.jdtech.jellyfin.presentation.components.moved
import dev.jdtech.jellyfin.presentation.components.rememberLazyReorderState
import dev.jdtech.jellyfin.presentation.components.reorderHandle
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * The play queue: what plays next, first one first. A tap plays a video and leaves the others, a
 * drag by the handle moves one, and a swipe to the right takes one out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayQueueScreen(
    navigateBack: () -> Unit,
    /** Plays a video in the player that's open instead, or answers false when there's none. */
    playElsewhere: (PlayQueueEntry) -> Boolean = { false },
    viewModel: PlayQueueViewModel = hiltViewModel(),
    actions: VideoActionsViewModel = hiltViewModel(),
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }

    val playFirst = {
        val first = viewModel.queue.value.entries.firstOrNull()
        if (first == null || !playElsewhere(first)) viewModel.play()
    }
    ObserveAsEvents(viewModel.play) { play ->
        startTaPlayback(
            context = context,
            episodeId = play.itemId,
            startFromBeginning = false,
            positionSeconds = null,
            videoId = play.entry.videoId,
            itemKind =
                if (play.entry.kind == BaseItemKind.MOVIE.serialName) BaseItemKind.MOVIE
                else BaseItemKind.EPISODE,
        )
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    ObserveAsEvents(actions.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    // Whatever was taken out can be put back for a few seconds
    fun undoable(message: Int, change: () -> Unit) {
        val before = queue
        change()
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val result =
                snackbars.showSnackbar(
                    message = context.getString(message),
                    actionLabel = context.getString(CoreR.string.undo),
                    duration = SnackbarDuration.Short,
                )
            if (result == SnackbarResult.ActionPerformed) viewModel.restore(before)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(CoreR.string.play_queue)) },
                navigationIcon = { BackButton(onClick = navigateBack) },
                actions = {
                    if (!queue.isEmpty) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_more_vertical),
                                contentDescription = stringResource(CoreR.string.ta_playlist_menu),
                            )
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(CoreR.string.play_queue_shuffle))
                                    },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.shuffle()
                                    },
                                )
                                if (actions.online && queue.entries.any { it.taVideoId != null }) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(CoreR.string.play_queue_save))
                                        },
                                        onClick = {
                                            menuOpen = false
                                            naming = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(CoreR.string.play_queue_clear)) },
                                    onClick = {
                                        menuOpen = false
                                        undoable(CoreR.string.play_queue_cleared) {
                                            viewModel.clear()
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
                windowInsets = TopBarInsets,
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbars,
                modifier = Modifier.padding(WindowInsets.navigationBars.asPaddingValues()),
            )
        },
        contentWindowInsets = TopBarInsets,
    ) { innerPadding ->
        val list = rememberLazyListState()
        val reorder =
            rememberLazyReorderState(list, queue.entries.map { it.key }) { _, order ->
                viewModel.reorder(order)
            }
        val byKey = queue.entries.associateBy { it.key }
        LazyColumn(
            state = list,
            contentPadding =
                PaddingValues(
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                ),
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
        ) {
            item(key = "header") {
                Column(modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium)) {
                    Text(
                        text =
                            stringResource(
                                if (queue.isEmpty) CoreR.string.play_queue_empty
                                else CoreR.string.play_queue_summary
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!queue.isEmpty) {
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.small),
                            modifier = Modifier.padding(vertical = MaterialTheme.spacings.medium),
                        ) {
                            PlayAllButton(onClick = playFirst, modifier = Modifier.weight(1f))
                            ShuffleButton(
                                onClick = {
                                    viewModel.shuffle()
                                    playFirst()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            itemsIndexed(
                reorder.order.mapNotNull(byKey::get),
                key = { _, entry -> entry.key },
            ) { index, entry ->
                ReorderableItem(reorder, entry.key) {
                    PlayQueueRow(
                        entry = entry,
                        handle = Modifier.reorderHandle(reorder, entry.key),
                        moves =
                            Moves(index, reorder.order.size) { target ->
                                viewModel.reorder(reorder.order.moved(index, target))
                            },
                        onClick = { if (!playElsewhere(entry)) viewModel.play(entry) },
                        onRemove = {
                            undoable(CoreR.string.play_queue_removed) { viewModel.remove(entry) }
                        },
                    )
                }
            }
        }
    }

    if (naming) {
        TaNameDialog(
            title = stringResource(CoreR.string.play_queue_save),
            confirm = stringResource(CoreR.string.ta_create),
            onConfirm = { name ->
                naming = false
                actions.create(name, queue.entries.mapNotNull { it.taVideoId })
            },
            onDismiss = { naming = false },
        )
    }
}

/** A video of the play queue, on its page and in the player. */
@Composable
fun PlayQueueRow(
    entry: PlayQueueEntry,
    handle: Modifier,
    moves: Moves,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val remove = stringResource(CoreR.string.play_queue_remove)
    val toTop = stringResource(CoreR.string.ta_playlist_move_top)
    val toBottom = stringResource(CoreR.string.ta_playlist_move_bottom)
    val last = moves.count - 1
    val actions = buildList {
        if (moves.index > 0) {
            add(moveAction(CoreR.drawable.ic_arrow_up_to_line, toTop) { moves.to(0) })
        }
        if (moves.index < last) {
            add(moveAction(CoreR.drawable.ic_arrow_down_to_line, toBottom) { moves.to(last) })
        }
        add(VideoMenuAction(CoreR.drawable.ic_trash, remove, onClick = onRemove))
    }
    SwipeToRemove(label = remove, onRemove = onRemove) {
        VideoListRow(
            video = entry.toRowVideo(),
            onClick = onClick,
            handle = handle,
            menu = VideoMenuRequest.of(entry, extra = actions, fromQueue = true),
            // Also for a screen reader, as in the player there's no menu to have them in
            modifier =
                Modifier.semantics {
                    customActions = actions.map { action ->
                        CustomAccessibilityAction(action.label) {
                            action.onClick()
                            true
                        }
                    }
                },
        )
    }
}

/** The way to the play queue from Home, while something waits in it. */
@Composable
fun PlayQueueCard(queue: PlayQueue, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_list_end),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        stringResource(CoreR.string.play_queue) +
                            " · " +
                            pluralStringResource(
                                CoreR.plurals.ta_video_count,
                                queue.entries.size,
                                queue.entries.size.toString(),
                            ),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
                Text(
                    text = queue.entries.firstOrNull()?.title.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(CoreR.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Puts the play queue in a random order and plays it. */
@Composable
private fun ShuffleButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick = onClick, modifier = modifier) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_shuffle),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Text(text = stringResource(CoreR.string.play_queue_shuffle), maxLines = 1)
    }
}
