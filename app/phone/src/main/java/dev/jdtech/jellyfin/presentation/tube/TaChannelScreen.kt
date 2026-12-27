package dev.jdtech.jellyfin.presentation.tube

import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelTopic
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelTab
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaVideoAction
import dev.jdtech.jellyfin.film.presentation.tube.TopicPick
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.components.FoldingText
import dev.jdtech.jellyfin.presentation.components.rememberSides
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.isWideLayout
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaChannelTotals
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaChannelScreen(
    channelId: String,
    onVideoClick: (videoId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    navigateBack: () -> Unit,
    viewModel: TaChannelViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wide = isWideLayout()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TaChannelSetting?>(null) }
    val globalConfig by viewModel.globalConfig.collectAsStateWithLifecycle()
    val seen by viewModel.seen.collectAsStateWithLifecycle()
    val place by viewModel.place.collectAsStateWithLifecycle()
    val videoMenu = LocalVideoMenu.current

    LaunchedEffect(channelId) { viewModel.load(channelId) }

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    val gridState = rememberLazyGridState()
    LoadMoreEffect(gridState) { viewModel.loadMore() }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val channel = state.channel

    // The channel's page and its settings on the server, to swipe between
    val sides = rememberSides()
    val offline = LocalOfflineMode.current
    LaunchedEffect(sides) {
        snapshotFlow { sides.onServer }.collect { viewModel.setServerSide(it) }
    }

    ServerSideTheme(sides) {
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    // The name is already shown on the page, so the switch stands alone
                    title = {},
                    navigationIcon = { BackButton(onClick = navigateBack) },
                    actions = {
                        TaSideSwitch(
                            sides = sides,
                            localIcon = CoreR.drawable.ic_users,
                            localLabel = stringResource(CoreR.string.ta_side_channel),
                        )
                        TaOpenInWebButton(path = "/channel/$channelId")
                        if (channel != null && !offline) {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(
                                        painter = painterResource(CoreR.drawable.ic_more_vertical),
                                        contentDescription =
                                            stringResource(CoreR.string.more_options),
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(CoreR.string.ta_queue_channel))
                                        },
                                        onClick = {
                                            menuOpen = false
                                            viewModel.queueChannel()
                                        },
                                    )
                                    place?.let { place ->
                                        TaChannelPlaceItems(
                                            place = place,
                                            onMove = {
                                                menuOpen = false
                                                videoMenu?.moveToTopic(
                                                    TopicPick(channel.name, channel = channel)
                                                )
                                            },
                                            onPin = { pinned ->
                                                menuOpen = false
                                                viewModel.pin(pinned)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    },
                    windowInsets = TopBarInsets,
                    scrollBehavior = scrollBehavior,
                )
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                when {
                    channel == null && state.error != null ->
                        Text(
                            text = state.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            modifier =
                                Modifier.align(Alignment.Center)
                                    .padding(MaterialTheme.spacings.default),
                        )
                    channel == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else ->
                        TaSidePager(
                            sides = sides,
                            phone = {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                                    state = gridState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(MaterialTheme.spacings.medium),
                                    verticalArrangement =
                                        Arrangement.spacedBy(MaterialTheme.spacings.small),
                                ) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                                        Column {
                                            if (channel.bannerUrl != null) {
                                                TaImage(
                                                    path = channel.bannerUrl,
                                                    modifier =
                                                        Modifier.padding(
                                                                bottom =
                                                                    MaterialTheme.spacings.medium
                                                            )
                                                            .bleed(MaterialTheme.spacings.medium)
                                                            .fillMaxWidth()
                                                            .aspectRatio(
                                                                if (wide) WIDE_BANNER_ASPECT_RATIO
                                                                else BANNER_ASPECT_RATIO
                                                            ),
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                TaAvatar(path = channel.thumbUrl, size = 64.dp)
                                                Spacer(
                                                    Modifier.width(MaterialTheme.spacings.medium)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = channel.name,
                                                        style = MaterialTheme.typography.titleLarge,
                                                    )
                                                    subscribersText(channel)?.let { subscribers ->
                                                        Text(
                                                            text = subscribers,
                                                            style =
                                                                MaterialTheme.typography.bodyMedium,
                                                            color =
                                                                MaterialTheme.colorScheme
                                                                    .onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                            state.totals?.let { totals ->
                                                TaChannelTotalsRow(
                                                    totals = totals,
                                                    metricSizes = state.metricSizes,
                                                    modifier =
                                                        Modifier.padding(
                                                            top = MaterialTheme.spacings.small
                                                        ),
                                                )
                                            }
                                            if (!offline) {
                                                TaSubscribeButton(
                                                    subscribed = channel.subscribed,
                                                    onChange = viewModel::setSubscribed,
                                                    modifier =
                                                        Modifier.fillMaxWidth()
                                                            .padding(
                                                                top = MaterialTheme.spacings.small
                                                            ),
                                                )
                                            }
                                            channel.description
                                                ?.takeIf { it.isNotBlank() }
                                                ?.let { description ->
                                                    FoldingText(
                                                        text = rememberLinkedText(description),
                                                        lines = 3,
                                                        modifier =
                                                            Modifier.padding(
                                                                top = MaterialTheme.spacings.small
                                                            ),
                                                    )
                                                }
                                            val tabs = state.tabs
                                            if (tabs.size > 1) {
                                                Row(
                                                    horizontalArrangement =
                                                        Arrangement.spacedBy(
                                                            MaterialTheme.spacings.small
                                                        ),
                                                    modifier =
                                                        Modifier.padding(
                                                            top = MaterialTheme.spacings.small
                                                        ),
                                                ) {
                                                    tabs.forEach { tab ->
                                                        FilterChip(
                                                            selected = state.tab == tab,
                                                            onClick = { viewModel.selectTab(tab) },
                                                            label = {
                                                                Text(stringResource(tab.label()))
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (state.tab == TaChannelTab.PLAYLISTS) {
                                        items(playlists.items, key = { "p" + it.id }) { playlist ->
                                            TaPlaylistCard(
                                                playlist = playlist,
                                                onClick = { onPlaylistClick(playlist.id) },
                                            )
                                        }
                                        item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                            TaListFooter(
                                                state = playlists,
                                                onRetry = { viewModel.loadMore() },
                                                emptyText =
                                                    stringResource(CoreR.string.ta_no_playlists),
                                            )
                                        }
                                    } else {
                                        items(videos.items, key = { "v" + it.youtubeId }) { video ->
                                            TaVideoCard(
                                                video = video,
                                                onClick = { onVideoClick(video.youtubeId) },
                                                showChannel = false,
                                                unseen = seen[video.youtubeId] == false,
                                            )
                                        }
                                        item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                            TaListFooter(
                                                state = videos,
                                                onRetry = { viewModel.loadMore() },
                                                emptyText =
                                                    stringResource(CoreR.string.ta_no_videos),
                                            )
                                        }
                                    }
                                }
                            },
                            server = {
                                TaChannelServerPage(
                                    channel = channel,
                                    globalConfig = globalConfig,
                                    viewModel = viewModel,
                                    onEdit = { editing = it },
                                )
                            },
                        )
                }
            }
        }
    }

    editing?.let { channelSetting ->
        TaSettingDialog(
            setting = channelSetting.setting,
            current = state.channel?.overwrites?.get(channelSetting.key),
            noneLabel = stringResource(CoreR.string.ta_use_global),
            onSave = { value ->
                viewModel.setOverwrite(channelSetting.key, value)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

/**
 * What a channel's menu has with topics: putting all its videos in one, and having it on the
 * Channels tab, for one that isn't there by itself.
 */
@Composable
private fun TaChannelPlaceItems(
    place: CoordinatorChannelTopic,
    onMove: () -> Unit,
    onPin: (Boolean) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(CoreR.string.ta_topic_move)) },
        onClick = onMove,
    )
    if (place.pinned || !place.listed) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (place.pinned) CoreR.string.ta_channel_unpin
                        else CoreR.string.ta_channel_pin
                    )
                )
            },
            onClick = { onPin(!place.pinned) },
        )
    }
}

/** Says whether TubeArchivist follows the channel, and changes it. */
@Composable
private fun TaSubscribeButton(
    subscribed: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (subscribed) {
        FilledTonalButton(onClick = { onChange(false) }, modifier = modifier) {
            Text(stringResource(CoreR.string.ta_subscribed))
        }
    } else {
        Button(onClick = { onChange(true) }, modifier = modifier) {
            Text(stringResource(CoreR.string.ta_subscribe))
        }
    }
}

/**
 * How wide the banner is for its height. YouTube's strip is about 6.2 times as wide as it's tall,
 * so this shows it bigger, cutting a little off its ends.
 */
private const val BANNER_ASPECT_RATIO = 4.5f

// Sideways the banner gets flatter, so it doesn't fill the screen
private const val WIDE_BANNER_ASPECT_RATIO = 7f

/**
 * Reaches past the list's [padding] on the sides and the top, so the banner runs from edge to edge
 * right under the top bar.
 */
private fun Modifier.bleed(padding: Dp): Modifier = layout { measurable, constraints ->
    val sides = padding.roundToPx()
    val width = constraints.maxWidth + sides * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, (placeable.height - sides).coerceAtLeast(0)) {
        placeable.place(-sides, -sides)
    }
}

private fun TaChannelTab.label(): Int =
    when (this) {
        TaChannelTab.VIDEOS -> CoreR.string.ta_videos
        TaChannelTab.SHORTS -> CoreR.string.ta_shorts
        TaChannelTab.STREAMS -> CoreR.string.ta_streams
        TaChannelTab.PLAYLISTS -> CoreR.string.ta_playlists
    }

/**
 * A channel's own setting under [key], which replaces the global one that [setting] reads. Its
 * section is null when there is no global setting.
 */
// [short] names it on the channel's page, where the global setting's name is longer than it needs
private data class TaChannelSetting(
    val key: String,
    val setting: TaSetting,
    @StringRes val short: Int? = null,
)

private val channelSettings =
    listOf(
        TaChannelSetting(
            "download_format",
            TaSetting(
                "downloads",
                "format",
                CoreR.string.ta_set_format,
                TaEditor.FORMAT,
                noneLabel = CoreR.string.ta_ytdlp_default,
            ),
        ),
        TaChannelSetting(
            "autodelete_days",
            TaSetting(
                "downloads",
                "autodelete_days",
                CoreR.string.ta_set_autodelete_days,
                TaEditor.NUMBER,
                noneLabel = CoreR.string.ta_never,
                presets = listOf(1L, 3L, 7L, 14L, 30L, 90L),
                unit = CoreR.string.ta_unit_days,
            ),
            short = CoreR.string.ta_channel_short_autodelete,
        ),
        TaChannelSetting(
            "integrate_sponsorblock",
            TaSetting(
                "downloads",
                "integrate_sponsorblock",
                CoreR.string.ta_set_integrate_sponsorblock,
                TaEditor.CHOICE,
                options =
                    listOf(
                        null to CoreR.string.ta_use_global,
                        "true" to CoreR.string.ta_on,
                        "false" to CoreR.string.ta_off,
                    ),
            ),
            short = CoreR.string.ta_channel_short_sponsorblock,
        ),
        TaChannelSetting(
            "subscriptions_channel_size",
            TaSetting(
                "subscriptions",
                "channel_size",
                CoreR.string.ta_set_channel_size,
                TaEditor.NUMBER,
                presets = listOf(0L, 5L, 10L, 25L, 50L, 100L, 250L, 500L),
            ),
            short = CoreR.string.ta_channel_short_videos,
        ),
        TaChannelSetting(
            "subscriptions_shorts_channel_size",
            TaSetting(
                "subscriptions",
                "shorts_channel_size",
                CoreR.string.ta_set_shorts_channel_size,
                TaEditor.NUMBER,
                presets = listOf(0L, 5L, 10L, 25L, 50L, 100L, 250L, 500L),
            ),
            short = CoreR.string.ta_channel_short_shorts,
        ),
        TaChannelSetting(
            "subscriptions_live_channel_size",
            TaSetting(
                "subscriptions",
                "live_channel_size",
                CoreR.string.ta_set_live_channel_size,
                TaEditor.NUMBER,
                presets = listOf(0L, 5L, 10L, 25L, 50L, 100L, 250L, 500L),
            ),
            short = CoreR.string.ta_channel_short_streams,
        ),
    )

/**
 * The channel's own settings, as on the channel's About page on the web, each a tile that opens its
 * editor. A value the channel sets itself is in the accent; one it takes from the global settings
 * is muted.
 */
@Composable
private fun TaChannelSettings(
    overwrites: JsonObject,
    globalConfig: JsonObject?,
    onEdit: (TaChannelSetting) -> Unit,
    onChange: (key: String, value: JsonElement) -> Unit,
) {
    Column {
        Text(
            text = stringResource(CoreR.string.ta_channel_settings_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
        )
        TaServerGroup {
            channelSettings.forEachIndexed { index, channelSetting ->
                val own = overwrites[channelSetting.key]?.takeIf { it !is JsonNull }
                val global = globalConfig?.let { channelSetting.setting.read(it) }
                TaServerGroupRow(
                    label = stringResource(channelSetting.short ?: channelSetting.setting.label),
                    accent = own != null,
                    value =
                        if (own != null) {
                            taSettingValueText(channelSetting.setting, own, null)
                        } else {
                            stringResource(
                                CoreR.string.ta_global_value,
                                taSettingValueText(
                                    channelSetting.setting,
                                    global,
                                    channelSetting.setting.noneLabel?.let { stringResource(it) },
                                ),
                            )
                        },
                    onClick = { onEdit(channelSetting) },
                    first = index == 0,
                )
            }
            val indexPlaylists =
                (overwrites["index_playlists"] as? JsonPrimitive)?.booleanOrNull == true
            TaServerGroupRow(
                label = stringResource(CoreR.string.ta_index_playlists),
                value = stringResource(CoreR.string.ta_index_playlists_summary),
                onClick = {
                    onChange(
                        "index_playlists",
                        if (indexPlaylists) JsonNull else JsonPrimitive(true),
                    )
                },
                trailing = {
                    Switch(
                        checked = indexPlaylists,
                        onCheckedChange = { checked ->
                            onChange(
                                "index_playlists",
                                if (checked) JsonPrimitive(true) else JsonNull,
                            )
                        },
                    )
                },
            )
        }
    }
}

/**
 * The channel's side on the server: its details and settings, then all its videos, which can be
 * picked to mark watched or seen, reindex, download again or delete.
 */
@Composable
private fun TaChannelServerPage(
    channel: TaChannel,
    globalConfig: JsonObject?,
    viewModel: TaChannelViewModel,
    onEdit: (TaChannelSetting) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val videos by viewModel.serverVideos.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val working by viewModel.working.collectAsStateWithLifecycle()
    val selectingAll by viewModel.selectingAll.collectAsStateWithLifecycle()
    val marking by viewModel.marking.collectAsStateWithLifecycle()
    val seen by viewModel.seen.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf<TaVideoAction?>(null) }

    val listState = rememberLazyListState()
    LoadMoreEffect(listState) { viewModel.loadMoreServerVideos() }
    val navigationBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    // Room for the bar with the actions, so the last videos can be reached
                    bottom =
                        if (selected.isEmpty()) MaterialTheme.spacings.medium
                        else 216.dp + navigationBarHeight,
                ),
        ) {
            item(key = "server") {
                TaChannelServerSide(
                    channel = channel,
                    totals = state.totals,
                    metricSizes = state.metricSizes,
                    globalConfig = globalConfig,
                    onEdit = onEdit,
                    onChange = viewModel::setOverwrite,
                    onRefresh = viewModel::refresh,
                    onSubscribedChange = viewModel::setSubscribed,
                )
            }
            item(key = "videos_heading") {
                Column {
                    TaSectionHeading(
                        listOfNotNull(
                                stringResource(CoreR.string.ta_channel_videos),
                                videos.total?.toString(),
                            )
                            .joinToString(" · ")
                    )
                    Text(
                        text = stringResource(CoreR.string.ta_channel_videos_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (videos.items.isNotEmpty()) {
                        // All of the channel's videos, those not loaded yet too
                        val allSelected =
                            selected.size >= (videos.total ?: videos.items.size) &&
                                videos.items.all { it.youtubeId in selected }
                        TextButton(onClick = viewModel::toggleSelectAll, enabled = !selectingAll) {
                            if (selectingAll) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(MaterialTheme.spacings.small))
                            }
                            Text(
                                stringResource(
                                    when {
                                        selectingAll -> CoreR.string.ta_selecting_all
                                        allSelected -> CoreR.string.ta_select_none
                                        else -> CoreR.string.ta_select_all
                                    }
                                )
                            )
                        }
                    }
                }
            }
            items(videos.items, key = { "video" + it.youtubeId }) { video ->
                TaSelectableVideoRow(
                    video = video,
                    selected = video.youtubeId in selected,
                    unseen = seen[video.youtubeId] == false,
                    metricSizes = state.metricSizes,
                    onToggle = { viewModel.toggleSelected(video.youtubeId) },
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "videos_footer") {
                TaListFooter(
                    state = videos,
                    onRetry = { viewModel.loadMoreServerVideos() },
                    emptyText = stringResource(CoreR.string.ta_no_videos),
                )
            }
        }

        AnimatedVisibility(
            visible = selected.isNotEmpty(),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shadowElevation = 6.dp,
                // Clear of the phone's own navigation bar
                modifier =
                    Modifier.fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(MaterialTheme.spacings.medium),
            ) {
                Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text =
                                pluralStringResource(
                                    CoreR.plurals.ta_selected_count,
                                    selected.size,
                                    selected.size,
                                ),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::clearSelection) {
                            Text(stringResource(CoreR.string.cancel))
                        }
                    }
                    // Once all that's picked is watched, or seen, it's the way back
                    val picked = videos.items.filter { it.youtubeId in selected }
                    val allKnown = picked.size == selected.size
                    val allWatched = allKnown && picked.all { it.player?.watched == true }
                    val allSeen = allKnown && picked.all { seen[it.youtubeId] == true }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)
                    ) {
                        PickedMarkButton(
                            icon = CoreR.drawable.ic_check,
                            label =
                                marking?.let {
                                    stringResource(CoreR.string.ta_marking, it.done, it.total)
                                }
                                    ?: stringResource(
                                        if (allWatched) CoreR.string.ta_mark_unwatched_short
                                        else CoreR.string.ta_mark_watched_short
                                    ),
                            busy = marking != null,
                            enabled = !working,
                            onClick = { viewModel.markSelected(watched = !allWatched) },
                            modifier = Modifier.weight(1f),
                        )
                        PickedMarkButton(
                            icon =
                                if (allSeen) CoreR.drawable.ic_eye_off else CoreR.drawable.ic_eye,
                            label =
                                stringResource(
                                    if (allSeen) CoreR.string.ta_mark_unseen_short
                                    else CoreR.string.ta_mark_seen_short
                                ),
                            enabled = !working,
                            onClick = { viewModel.markSelectedSeen(seen = !allSeen) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TaVideoActionButtons(
                        onAction = { confirming = it },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    confirming?.let { action ->
        TaVideoActionDialog(
            action = action,
            count = selected.size,
            onConfirm = { ignore ->
                confirming = null
                viewModel.runOnSelected(action, ignore)
            },
            onDismiss = { confirming = null },
        )
    }
}

/**
 * Marks the picked videos, at once: it can be undone the same way. [busy] while that's under way,
 * which [label] then says how far it is.
 */
@Composable
private fun PickedMarkButton(
    @DrawableRes icon: Int,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = TaActionPadding,
        modifier = modifier,
    ) {
        if (busy) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        } else {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        TaActionLabel(label)
    }
}

/** A video on the channel's server side, with a box to pick it. Tapping anywhere picks it. */
@Composable
private fun TaSelectableVideoRow(
    video: TaVideo,
    selected: Boolean,
    unseen: Boolean,
    metricSizes: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent
                )
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp),
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        TaVideoThumbnail(
            video = video,
            modifier = Modifier.width(112.dp),
            unseen = unseen,
        )
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Column(modifier = Modifier.weight(1f).padding(end = MaterialTheme.spacings.small)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val details =
                listOfNotNull(
                    formatTaDate(video.published),
                    video.mediaSize?.let { formatSize(it, metricSizes) },
                )
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TaChannelServerSide(
    channel: TaChannel,
    totals: TaChannelTotals?,
    metricSizes: Boolean,
    globalConfig: JsonObject?,
    onEdit: (TaChannelSetting) -> Unit,
    onChange: (key: String, value: JsonElement) -> Unit,
    onRefresh: (withVideos: Boolean) -> Unit,
    onSubscribedChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val onServer = buildList {
        totals?.let {
            add(stringResource(CoreR.string.ta_info_videos) to formatNumber(it.count))
            add(stringResource(CoreR.string.ta_stats_playtime) to formatPlaytime(it.duration))
            add(
                stringResource(CoreR.string.ta_stats_storage) to
                    formatSize(it.mediaSize, metricSizes)
            )
        }
        formatTaDate(channel.lastRefresh)?.let {
            add(stringResource(CoreR.string.ta_info_last_refreshed) to it)
        }
    }
    val details = buildList {
        add(
            stringResource(CoreR.string.ta_subscribed) to
                stringResource(if (channel.subscribed) CoreR.string.ta_yes else CoreR.string.ta_no)
        )
        channel.active?.let { active ->
            add(
                stringResource(CoreR.string.ta_info_on_youtube) to
                    stringResource(
                        if (active) CoreR.string.ta_info_available else CoreR.string.ta_info_removed
                    )
            )
        }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TaAvatar(path = channel.thumbUrl, size = 48.dp)
            Spacer(Modifier.width(MaterialTheme.spacings.medium))
            Text(text = channel.name, style = MaterialTheme.typography.titleLarge)
        }
        // As a video's server side has them
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        ) {
            TaServerSquare(
                icon = CoreR.drawable.ic_external_link,
                label = stringResource(CoreR.string.ta_server_youtube),
                description = stringResource(CoreR.string.ta_open_on_youtube),
                onClick = {
                    val url = "https://www.youtube.com/channel/${channel.id}"
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
                    }
                },
            )
            TaServerSquare(
                icon = CoreR.drawable.ic_refresh,
                label = stringResource(CoreR.string.ta_action_reindex),
                onClick = { onRefresh(false) },
            )
            TaServerSquare(
                icon = CoreR.drawable.ic_list_video,
                label = stringResource(CoreR.string.ta_server_with_videos),
                description = stringResource(CoreR.string.ta_refresh_with_videos),
                onClick = { onRefresh(true) },
            )
            TaServerSquare(
                icon =
                    if (channel.subscribed) CoreR.drawable.ic_bell_off
                    else CoreR.drawable.ic_bell_plus,
                label =
                    stringResource(
                        if (channel.subscribed) CoreR.string.ta_unsubscribe
                        else CoreR.string.ta_subscribe
                    ),
                onClick = { onSubscribedChange(!channel.subscribed) },
            )
        }
        if (onServer.isNotEmpty()) {
            TaServerLabel(stringResource(CoreR.string.ta_info_on_server))
            TaServerInfoCard(onServer)
        }
        TaServerLabel(stringResource(CoreR.string.ta_info_details))
        TaServerInfoCard(
            rows = details,
            wide = stringResource(CoreR.string.ta_info_channel_id) to channel.id,
        )
        TaServerLabel(stringResource(CoreR.string.ta_channel_settings))
        TaChannelSettings(
            overwrites = channel.overwrites ?: JsonObject(emptyMap()),
            globalConfig = globalConfig,
            onEdit = onEdit,
            onChange = onChange,
        )
    }
}

/**
 * How many videos the channel has on the server, how long they play for and the space they take, as
 * at the top of the channel's page on the web.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaChannelTotalsRow(
    totals: TaChannelTotals,
    metricSizes: Boolean,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = modifier,
    ) {
        TaTotal(
            icon = CoreR.drawable.ic_film,
            label = stringResource(CoreR.string.ta_info_videos),
            value =
                pluralStringResource(
                    CoreR.plurals.ta_video_count,
                    totals.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    formatNumber(totals.count),
                ),
        )
        TaTotal(
            icon = CoreR.drawable.ic_clock,
            label = stringResource(CoreR.string.ta_stats_playtime),
            value = formatPlaytime(totals.duration),
        )
        TaTotal(
            icon = CoreR.drawable.ic_database,
            label = stringResource(CoreR.string.ta_stats_storage),
            value = formatSize(totals.mediaSize, metricSizes),
        )
    }
}

@Composable
private fun TaTotal(@DrawableRes icon: Int, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
