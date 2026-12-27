package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicSuggestion
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideo
import dev.jdtech.jellyfin.coordinator.CoordinatorTopics
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.TaTopicState
import dev.jdtech.jellyfin.film.presentation.tube.TaTopicViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TopicPick
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.tubearchivist.TaTopicOrder
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.launch

/** The topics under Channels, in the user's order after Unsorted, as rows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaTopicsPage(
    topics: CoordinatorTopics,
    gridState: LazyGridState,
    onRefresh: () -> Unit,
    onTopicClick: (topicId: String) -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = TA_PLAYLIST_ROW_MIN_WIDTH),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            // Room for the button that makes a topic, so it's never over the last one
            contentPadding =
                PaddingValues(
                    start = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    bottom = 88.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            item(key = CoordinatorTopic.UNSORTED) {
                TopicRow(
                    topic = topics.unsorted,
                    onClick = { onTopicClick(CoordinatorTopic.UNSORTED) },
                )
            }
            items(topics.topics, key = { it.id }) { topic ->
                TopicRow(
                    topic = topic,
                    onClick = { onTopicClick(topic.id) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (topics.topics.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "none") {
                    Text(
                        text = stringResource(CoreR.string.ta_topics_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.spacings.small),
                    )
                }
            }
        }
    }
}

/** What a topic is called: Unsorted has no name of its own. */
@Composable
internal fun topicName(topic: CoordinatorTopic?): String =
    if (topic?.id == CoordinatorTopic.UNSORTED) stringResource(CoreR.string.ta_topic_unsorted)
    else topic?.name.orEmpty()

@Composable
internal fun topicVideoCount(count: Int): String =
    pluralStringResource(CoreR.plurals.ta_video_count, count, count)

/** A topic: its newest four thumbnails, its name with how many videos it has, and those unseen. */
@Composable
private fun TopicRow(topic: CoordinatorTopic, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopicPicture(topic.thumbs, Modifier.width(124.dp))
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = topicName(topic),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = topicVideoCount(topic.videos),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            UnseenBadge(topic.unseen)
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** The thumbnails of a topic's newest four videos, two by two; the places left over stay empty. */
@Composable
private fun TopicPicture(thumbs: List<String>, modifier: Modifier = Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.aspectRatio(16f / 9f),
    ) {
        for (row in 0..1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                for (column in 0..1) {
                    val thumb = thumbs.getOrNull(row * 2 + column)
                    Box(
                        modifier =
                            Modifier.weight(1f)
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        if (thumb != null) TaImage(path = thumb, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/**
 * A topic's videos, or Unsorted's, each with a button that puts it where it's suggested to belong.
 * The order is picked in the bar, and a topic is renamed, moved among the others and deleted from
 * its menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaTopicScreen(
    topicId: String,
    onVideoClick: (videoId: String) -> Unit,
    navigateBack: () -> Unit,
    viewModel: TaTopicViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val order by viewModel.order.collectAsStateWithLifecycle()
    val seen by viewModel.seen.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val videoMenu = LocalVideoMenu.current
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(topicId) { viewModel.load(topicId) }
    LifecycleResumeEffect(topicId) {
        viewModel.onResumed()
        onPauseOrDispose {}
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    ObserveAsEvents(viewModel.gone) { navigateBack() }
    ObserveAsEvents(viewModel.moved) { move ->
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val result =
                snackbars.showSnackbar(
                    message = context.getString(CoreR.string.ta_topic_moved, move.topicName),
                    actionLabel = context.getString(CoreR.string.undo),
                    duration = SnackbarDuration.Short,
                )
            if (result == SnackbarResult.ActionPerformed) viewModel.undo(move)
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = topicName(state.topic),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        (videos.total ?: state.topic?.videos)?.let { count ->
                            Text(
                                text = topicVideoCount(count),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = { BackButton(onClick = navigateBack) },
                actions = {
                    TopicOrderButton(order = order, onPick = viewModel::setOrder)
                    if (state.topic != null && !state.isUnsorted) {
                        TopicMenuButton(
                            state = state,
                            onRename = { renaming = true },
                            onMove = viewModel::move,
                            onDelete = { deleting = true },
                        )
                    }
                },
                windowInsets = TopBarInsets,
                scrollBehavior = scrollBehavior,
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
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
        ) {
            TopicVideos(
                videos = videos,
                seen = seen,
                unsorted = topicId == CoordinatorTopic.UNSORTED,
                onLoadMore = viewModel::loadMore,
                onVideoClick = onVideoClick,
                onSuggestion = viewModel::takeSuggestion,
                onMove = { videoMenu?.moveToTopic(it) },
            )
        }
    }

    val topic = state.topic
    if (renaming && topic != null) {
        TaNameDialog(
            title = stringResource(CoreR.string.ta_topic_rename),
            confirm = stringResource(CoreR.string.ta_playlist_rename),
            name = topic.name.orEmpty(),
            onConfirm = { name ->
                viewModel.rename(name)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && topic != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(CoreR.string.ta_topic_delete)) },
            text = {
                Text(stringResource(CoreR.string.ta_topic_delete_text, topic.name.orEmpty()))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        viewModel.delete()
                    }
                ) {
                    Text(stringResource(CoreR.string.ta_topic_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun TopicVideos(
    videos: TaListState<CoordinatorTopicVideo>,
    seen: Map<String, Boolean>,
    unsorted: Boolean,
    onLoadMore: () -> Unit,
    onVideoClick: (videoId: String) -> Unit,
    onSuggestion: (CoordinatorTopicVideo) -> Unit,
    onMove: (TopicPick) -> Unit,
) {
    val listState = rememberLazyListState()
    LoadMoreEffect(listState, onLoadMore)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                top = MaterialTheme.spacings.small,
                bottom =
                    MaterialTheme.spacings.medium +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
    ) {
        items(videos.items, key = { it.video.youtubeId }) { entry ->
            val video = entry.video
            val pick =
                TopicPick(
                    title = video.title,
                    videoId = video.youtubeId,
                    channel = video.channel,
                    suggestedTopicId = entry.suggested?.topicId,
                )
            VideoListRow(
                video = video,
                onClick = { onVideoClick(video.youtubeId) },
                menu = VideoMenuRequest.of(video, suggestedTopicId = pick.suggestedTopicId),
                pictureWidth = 144.dp,
                unseen = seen[video.youtubeId] == false,
                under =
                    if (!unsorted) null
                    else {
                        {
                            TopicChip(
                                suggested = entry.suggested,
                                onClick = {
                                    if (entry.suggested != null) onSuggestion(entry)
                                    else onMove(pick)
                                },
                            )
                        }
                    },
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "footer") {
            TaListFooter(
                state = videos,
                onRetry = onLoadMore,
                emptyText =
                    stringResource(
                        if (unsorted) CoreR.string.ta_topic_unsorted_empty
                        else CoreR.string.ta_topic_empty
                    ),
            )
        }
    }
}

/**
 * Puts a video of Unsorted in the topic it's [suggested] for with one tap, or in a new one of that
 * name. Without a suggestion it opens the topics, so every row has one and they're all as tall.
 */
@Composable
private fun TopicChip(suggested: CoordinatorTopicSuggestion?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.heightIn(min = 32.dp).padding(start = 8.dp, end = 12.dp),
        ) {
            Icon(
                painter =
                    painterResource(
                        if (suggested != null) CoreR.drawable.ic_plus else CoreR.drawable.ic_folder
                    ),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text =
                    when {
                        suggested == null -> stringResource(CoreR.string.ta_topic)
                        suggested.topicId == null ->
                            stringResource(CoreR.string.ta_topic_new_named, suggested.name)
                        else -> suggested.name
                    },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The orders of a topic's videos, from the arrows in its bar. */
@Composable
private fun TopicOrderButton(order: TaTopicOrder, onPick: (TaTopicOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_arrow_down_up),
                contentDescription = stringResource(CoreR.string.ta_topic_order),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TaTopicOrder.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when (option) {
                                    TaTopicOrder.NEWEST_DOWNLOADED ->
                                        CoreR.string.ta_topic_order_newest_download
                                    TaTopicOrder.OLDEST_DOWNLOADED ->
                                        CoreR.string.ta_topic_order_oldest_download
                                    TaTopicOrder.NEWEST_PUBLISHED ->
                                        CoreR.string.ta_topic_order_newest_published
                                    TaTopicOrder.OLDEST_PUBLISHED ->
                                        CoreR.string.ta_topic_order_oldest_published
                                }
                            )
                        )
                    },
                    leadingIcon = {
                        if (option == order) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_check),
                                contentDescription = null,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** What can be done with a topic: another name, another place among the others, or none at all. */
@Composable
private fun TopicMenuButton(
    state: TaTopicState,
    onRename: () -> Unit,
    onMove: (index: Int) -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_more_vertical),
                contentDescription = stringResource(CoreR.string.more_options),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun option(label: Int, enabled: Boolean = true, onClick: () -> Unit) =
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            option(CoreR.string.ta_topic_rename, onClick = onRename)
            option(CoreR.string.ta_playlist_move_top, enabled = state.index > 0) { onMove(0) }
            option(CoreR.string.move_up, enabled = state.index > 0) { onMove(state.index - 1) }
            option(CoreR.string.move_down, enabled = state.index < state.count - 1) {
                onMove(state.index + 1)
            }
            HorizontalDivider()
            option(CoreR.string.ta_topic_delete, onClick = onDelete)
        }
    }
}
