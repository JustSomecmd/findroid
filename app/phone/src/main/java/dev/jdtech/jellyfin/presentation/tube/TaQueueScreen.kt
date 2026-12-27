package dev.jdtech.jellyfin.presentation.tube

import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorVpnWhy
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaDownloading
import dev.jdtech.jellyfin.film.presentation.tube.TaQueueFilter
import dev.jdtech.jellyfin.film.presentation.tube.TaQueueViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaVpnState
import dev.jdtech.jellyfin.presentation.components.openInApp
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaDownloadItem
import dev.jdtech.jellyfin.tubearchivist.TaNotification
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import java.time.OffsetDateTime

/** TubeArchivist's download queue: the server side of Downloads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaQueueScreen(
    /** Opens a video that was tapped in the queue, when the server has it. */
    onVideoClick: (videoId: String) -> Unit,
    /** Opens the channel of a video in the queue, from its menu. */
    onChannelClick: (channelId: String) -> Unit,
    viewModel: TaQueueViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val vpn by viewModel.vpn.collectAsStateWithLifecycle()
    val topics by viewModel.allTopics.collectAsStateWithLifecycle()
    val showIgnored = filter == TaQueueFilter.IGNORED

    var adding by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadMore() }

    LifecycleResumeEffect(Unit) {
        viewModel.startWatchingTasks()
        onPauseOrDispose { viewModel.stopWatchingTasks() }
    }

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    ObserveAsEvents(viewModel.opened) { videoId -> onVideoClick(videoId) }

    val listState = rememberLazyListState()
    LoadMoreEffect(listState) { viewModel.loadMore() }

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
        // The queue's page in TubeArchivist's web app
        val webUrl = taUrl("/downloads/")
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.small,
                    bottom = MaterialTheme.spacings.large,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            item(key = "actions") {
                // All three as tall as the tallest, when a label takes two lines
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.height(IntrinsicSize.Min),
                ) {
                    TaQueueAction(
                        icon = CoreR.drawable.ic_refresh,
                        label = stringResource(CoreR.string.ta_rescan_subscriptions),
                        onClick = { viewModel.rescanSubscriptions() },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    TaQueueAction(
                        icon = CoreR.drawable.ic_download,
                        label = stringResource(CoreR.string.ta_start_downloading),
                        onClick = { viewModel.startDownloading() },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    TaQueueAction(
                        icon = CoreR.drawable.ic_plus,
                        label = stringResource(CoreR.string.ta_add_to_queue),
                        onClick = { adding = !adding },
                        selected = adding,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            if (webUrl != null || vpn.offered) {
                item(key = "web") {
                    // Under the three, lower, each half of the row when both show
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(MaterialTheme.spacings.extraSmall)
                    ) {
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.small)
                        ) {
                            webUrl?.let { url ->
                                TaQueueWideAction(
                                    icon = CoreR.drawable.ic_external_link,
                                    label = stringResource(CoreR.string.ta_open_in_web),
                                    onClick = { openInApp(context, url) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (vpn.offered) {
                                TaQueueWideAction(
                                    icon = CoreR.drawable.ic_globe,
                                    label =
                                        stringResource(
                                            if (vpn.busy) CoreR.string.ta_vpn_picking
                                            else CoreR.string.ta_vpn_new_server
                                        ),
                                    onClick = { viewModel.switchVpn() },
                                    busy = vpn.busy,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (vpn.offered) TaVpnLine(vpn)
                    }
                }
            }
            if (adding) {
                item(key = "add") {
                    TaAddToQueueCard(
                        topics = topics?.topics.orEmpty(),
                        onAdd = { text, downloadNow, fastAdd, redownload, topicId ->
                            viewModel.add(text, downloadNow, fastAdd, redownload, topicId)
                            adding = false
                        },
                        onCancel = { adding = false },
                    )
                }
            }
            downloading?.let { download ->
                item(key = "downloading") {
                    TaDownloadingCard(
                        download = download,
                        onStop = { viewModel.stopDownloading() },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            items(tasks, key = { "task" + it.id }) { task ->
                TaTaskCard(task, modifier = Modifier.animateItem())
            }
            item(key = "count") {
                val total = items.total
                Text(
                    text =
                        when {
                            showIgnored && total != null ->
                                stringResource(CoreR.string.ta_ignored_count, total)
                            showIgnored -> stringResource(CoreR.string.ta_ignored)
                            total != null -> stringResource(CoreR.string.ta_pending_count, total)
                            else -> stringResource(CoreR.string.ta_pending)
                        },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                )
            }
            item(key = "options") { TaQueueOptions(viewModel) }
            // The video being downloaded stays in the list until it's done
            items(items.items, key = { it.youtubeId }) { item ->
                TaQueueItem(
                    item = item,
                    ignored = showIgnored,
                    onClick = { viewModel.open(item) },
                    onDownloadNow = { viewModel.downloadNow(item) },
                    onIgnore = { viewModel.ignore(item) },
                    onUnignore = { viewModel.unignore(item) },
                    onRemove = { viewModel.remove(item) },
                    onChannelClick = onChannelClick,
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "footer") {
                TaListFooter(
                    state = items,
                    onRetry = { viewModel.loadMore() },
                    emptyText = stringResource(CoreR.string.ta_queue_empty),
                )
            }
        }
    }
}

/**
 * The queue's options as a row of buttons over it, where they used to be a menu in the bar: show
 * the ignored videos, clear the errors (pending only), and clear the list, which asks first.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TaQueueOptions(viewModel: TaQueueViewModel) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val showIgnored = filter == TaQueueFilter.IGNORED
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    // Outlined in the page's muted teal, with light labels; Clear queue's in red
    val teal = MaterialTheme.colorScheme.surfaceContainerHighest
    val label = MaterialTheme.colorScheme.onSurface
    val border = BorderStroke(1.dp, teal)
    val chipColors = AssistChipDefaults.assistChipColors(labelColor = label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        FilterChip(
            selected = showIgnored,
            onClick = { viewModel.toggleIgnored() },
            label = { Text(stringResource(CoreR.string.ta_show_ignored_short)) },
            colors =
                FilterChipDefaults.filterChipColors(
                    labelColor = label,
                    selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    selectedLabelColor = label,
                ),
            border =
                FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = showIgnored,
                    borderColor = teal,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                    selectedBorderWidth = 1.dp,
                ),
        )
        if (!showIgnored) {
            AssistChip(
                onClick = { viewModel.clearErrors() },
                label = { Text(stringResource(CoreR.string.ta_clear_errors)) },
                colors = chipColors,
                border = border,
            )
        }
        AssistChip(
            onClick = { showClearDialog = true },
            colors = chipColors,
            border = border,
            label = {
                Text(
                    // The dialog says which list it clears
                    stringResource(CoreR.string.ta_clear_queue),
                    color = MaterialTheme.colorScheme.error,
                )
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = {
                Text(
                    stringResource(
                        if (showIgnored) CoreR.string.ta_clear_ignored
                        else CoreR.string.ta_clear_pending
                    )
                )
            },
            text = { Text(stringResource(CoreR.string.ta_clear_queue_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearAll()
                    }
                ) {
                    Text(stringResource(CoreR.string.remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        )
    }
}

/** One of the buttons at the top of the queue: an icon with its label below, as on the web. */
@Composable
private fun TaQueueAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color =
            if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(MaterialTheme.spacings.small),
        ) {
            Icon(painter = painterResource(icon), contentDescription = null)
            Spacer(Modifier.height(MaterialTheme.spacings.extraSmall))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

/** A lower button under the three, with its icon beside its label. */
@Composable
private fun TaQueueWideAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    Surface(
        onClick = onClick,
        enabled = !busy,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(44.dp),
    ) {
        Row(
            horizontalArrangement =
                Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacings.small),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Where TubeArchivist's VPN leaves from, and when it last moved to a new server and why, small,
 * under the buttons.
 */
@Composable
private fun TaVpnLine(state: TaVpnState) {
    val vpn = state.vpn ?: return
    val ip = vpn.address?.publicIp
    // Gluetun's lookup of where the server is: city, or region, and country
    val place =
        listOfNotNull(vpn.address?.city ?: vpn.address?.region, vpn.address?.country)
            .filter { it.isNotBlank() }
            .joinToString(", ")
    val error = vpn.error
    val now =
        when {
            vpn.switching -> stringResource(CoreR.string.ta_vpn_line_switching)
            ip != null && place.isEmpty() -> stringResource(CoreR.string.ta_vpn_line_address, ip)
            ip != null -> stringResource(CoreR.string.ta_vpn_line_address_place, ip, place)
            error != null -> stringResource(CoreR.string.ta_vpn_line_error, error)
            else -> null
        }
    val last =
        vpn.last?.let { switch ->
            val time = vpnTime(switch.at) ?: return@let null
            val why =
                when (switch.why) {
                    CoordinatorVpnWhy.BOT_DETECTION -> stringResource(CoreR.string.ta_vpn_why_bot)
                    CoordinatorVpnWhy.HTTP_403 -> stringResource(CoreR.string.ta_vpn_why_403)
                    else -> switch.by ?: stringResource(CoreR.string.ta_vpn_why_asked)
                }
            stringResource(CoreR.string.ta_vpn_line_last, time, why)
        }
    val text = listOfNotNull(now, last).joinToString(" · ")
    if (text.isEmpty()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
    )
}

// "5 minutes ago", or the date for one longer ago
private fun vpnTime(iso: String?): String? {
    val at =
        try {
            iso?.let { OffsetDateTime.parse(it) } ?: return null
        } catch (_: Exception) {
            return null
        }
    return DateUtils.getRelativeTimeSpanString(
            at.toInstant().toEpochMilli(),
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        )
        .toString()
}

/** Links to add, with the same options as on the web, and which of the [topics] they're for. */
@Composable
private fun TaAddToQueueCard(
    topics: List<CoordinatorTopic>,
    onAdd:
        (
            text: String,
            downloadNow: Boolean,
            fastAdd: Boolean,
            redownload: Boolean,
            topicId: String?,
        ) -> Unit,
    onCancel: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var fastAdd by rememberSaveable { mutableStateOf(false) }
    var redownload by rememberSaveable { mutableStateOf(false) }
    var downloadNow by rememberSaveable { mutableStateOf(false) }
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    // Deleted meanwhile, it's for none
    val topic = topics.firstOrNull { it.id == topicId }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(CoreR.string.ta_add_to_queue_hint)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            TaSwitchRow(
                label = stringResource(CoreR.string.ta_fast_add),
                checked = fastAdd,
                onCheckedChange = { fastAdd = it },
            )
            TaSwitchRow(
                label = stringResource(CoreR.string.ta_redownload),
                checked = redownload,
                onCheckedChange = { redownload = it },
            )
            TaSwitchRow(
                label = stringResource(CoreR.string.ta_download_right_away),
                checked = downloadNow,
                onCheckedChange = { downloadNow = it },
            )
            if (topics.isNotEmpty()) {
                TaTopicChoiceRow(topics = topics, picked = topic, onPick = { topicId = it?.id })
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = Modifier.align(Alignment.End),
            ) {
                TextButton(onClick = onCancel) { Text(stringResource(CoreR.string.cancel)) }
                Button(
                    onClick = { onAdd(text, downloadNow, fastAdd, redownload, topic?.id) },
                    enabled = text.isNotBlank(),
                ) {
                    Text(stringResource(CoreR.string.ta_add_to_queue))
                }
            }
        }
    }
}

/** The topic for what's added, None unless one is picked from its menu. */
@Composable
private fun TaTopicChoiceRow(
    topics: List<CoordinatorTopic>,
    picked: CoordinatorTopic?,
    onPick: (CoordinatorTopic?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val none = stringResource(CoreR.string.ta_topic_none)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable { open = true }
                .heightIn(min = 48.dp)
                .padding(vertical = MaterialTheme.spacings.extraSmall),
    ) {
        Text(
            text = stringResource(CoreR.string.ta_topic),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Box {
            Text(
                text = picked?.name ?: none,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (listOf(null) + topics).forEach { topic ->
                    DropdownMenuItem(
                        text = { Text(topic?.name ?: none) },
                        onClick = {
                            open = false
                            onPick(topic)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TaSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(vertical = MaterialTheme.spacings.extraSmall),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** The video TubeArchivist is downloading, with its progress. */
@Composable
private fun TaDownloadingCard(
    download: TaDownloading,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
            Text(
                text = stringResource(CoreR.string.ta_now_downloading),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(MaterialTheme.spacings.small))
            // No picture here: the video's still in the list below, with its own
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = download.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    download.item?.channelName?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(onClick = onStop) { Text(stringResource(CoreR.string.ta_stop)) }
            }
            Spacer(Modifier.height(MaterialTheme.spacings.small))
            val progress = download.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            download.detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.extraSmall),
                )
            }
        }
    }
}

@Composable
private fun TaTaskCard(task: TaNotification, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleSmall,
                color =
                    if (task.level == "error") MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
            )
            task.messages.lastOrNull()?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val progress = task.progress
            Spacer(Modifier.padding(top = MaterialTheme.spacings.small))
            if (progress != null && progress > 0) {
                LinearProgressIndicator(
                    progress = { progress.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TaQueueItem(
    item: TaDownloadItem,
    ignored: Boolean,
    onClick: () -> Unit,
    onDownloadNow: () -> Unit,
    onIgnore: () -> Unit,
    onUnignore: () -> Unit,
    onRemove: () -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier =
            modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
        verticalAlignment = Alignment.Top,
    ) {
        Box(modifier = Modifier.width(144.dp).aspectRatio(16f / 9f)) {
            TaImage(
                path = item.thumbUrl,
                modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.small),
            )
            item.duration
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    TaOverlayLabel(
                        text = it,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    )
                }
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    listOfNotNull(item.channelName, fullDate(item.published)).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.message
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_more_vertical),
                    contentDescription = stringResource(CoreR.string.more_options),
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (ignored) {
                    DropdownMenuItem(
                        text = { Text(stringResource(CoreR.string.ta_add_back)) },
                        onClick = {
                            menuOpen = false
                            onUnignore()
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(CoreR.string.ta_download_now)) },
                        onClick = {
                            menuOpen = false
                            onDownloadNow()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(CoreR.string.ta_ignore)) },
                        onClick = {
                            menuOpen = false
                            onIgnore()
                        },
                    )
                }
                item.channelId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { channelId ->
                        DropdownMenuItem(
                            text = { Text(stringResource(CoreR.string.ta_go_to_channel)) },
                            onClick = {
                                menuOpen = false
                                onChannelClick(channelId)
                            },
                        )
                    }
                DropdownMenuItem(
                    text = { Text(stringResource(CoreR.string.remove)) },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    },
                )
            }
        }
    }
}
