package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaRemovedViewModel
import dev.jdtech.jellyfin.film.presentation.tube.why
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.tubearchivist.TaUnavailableReason

/**
 * Every video on the server that can't be watched on YouTube any more, newest first, from Video
 * types on Home's server side. With a media coordinator that asked YouTube about each, the reason
 * is under it, and a menu in the bar shows those with one reason. Videos for a channel's members
 * aren't gone, so they're in that menu by themselves and nowhere else.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaRemovedScreen(
    onVideoClick: (videoId: String) -> Unit,
    navigateBack: () -> Unit,
    viewModel: TaRemovedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val membersOnly = state.reason == TaUnavailableReason.MEMBERS_ONLY

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(
                                when {
                                    membersOnly -> CoreR.string.ta_unavailable_members
                                    state.checked -> CoreR.string.ta_unavailable
                                    else -> CoreR.string.ta_stats_removed
                                }
                            )
                        )
                        val reason = state.reason
                        val count =
                            if (reason != null) state.listed.size.toLong()
                            else state.expected ?: state.videos.size.toLong()
                        if (!state.loading || state.expected != null) {
                            Text(
                                text =
                                    listOfNotNull(
                                            reason
                                                ?.takeIf { !membersOnly }
                                                ?.let { stringResource(it.title) },
                                            videoCount(count),
                                        )
                                        .joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = { BackButton(onClick = navigateBack) },
                actions = {
                    if (state.canFilter) {
                        ReasonMenu(
                            reasons = state.reasons,
                            membersOnly = state.membersOnly.size,
                            picked = state.reason,
                            onPick = viewModel::show,
                        )
                    }
                },
                windowInsets = TopBarInsets,
            )
        },
        contentWindowInsets = TopBarInsets,
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when {
                state.listed.isEmpty() && state.loading ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.listed.isEmpty() && state.error != null ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier =
                            Modifier.align(Alignment.Center)
                                .padding(MaterialTheme.spacings.default),
                    ) {
                        Text(
                            text = state.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = viewModel::load) {
                            Text(stringResource(CoreR.string.retry))
                        }
                    }
                state.listed.isEmpty() && state.checking > 0 ->
                    StillChecking(
                        count = state.checking,
                        modifier =
                            Modifier.align(Alignment.Center)
                                .padding(MaterialTheme.spacings.default),
                    )
                state.listed.isEmpty() ->
                    Text(
                        text =
                            stringResource(
                                if (state.checked) CoreR.string.ta_unavailable_none
                                else CoreR.string.ta_removed_none
                            ),
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier.align(Alignment.Center)
                                .padding(MaterialTheme.spacings.default),
                    )
                else ->
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    ) {
                        if (state.checking > 0) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "checking") {
                                StillChecking(
                                    count = state.checking,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                        }
                        val total = state.scanTotal
                        if (state.loading && total != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "scan") {
                                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                                    Text(
                                        text =
                                            stringResource(
                                                CoreR.string.ta_removed_scanning,
                                                formatNumber(state.scanned.toLong()),
                                                formatNumber(total.toLong()),
                                            ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    LinearProgressIndicator(
                                        progress = {
                                            if (total > 0) state.scanned.toFloat() / total else 0f
                                        },
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                        state.error?.let { error ->
                            item(span = { GridItemSpan(maxLineSpan) }, key = "error") {
                                Column {
                                    Text(
                                        text = error,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    TextButton(onClick = viewModel::load) {
                                        Text(stringResource(CoreR.string.retry))
                                    }
                                }
                            }
                        }
                        items(state.listed, key = { it.youtubeId }) { video ->
                            TaVideoCard(
                                video = video,
                                onClick = { onVideoClick(video.youtubeId) },
                                modifier = Modifier.animateItem(),
                                note = if (state.checked) ({ ReasonLine(video.why) }) else null,
                            )
                        }
                    }
            }
        }
    }
}

/**
 * The funnel in the bar: all of them, or those with one reason, with how many there are. Under a
 * line of its own those for members only, which all of them leaves out.
 */
@Composable
private fun ReasonMenu(
    reasons: Map<TaUnavailableReason, Int>,
    membersOnly: Int,
    picked: TaUnavailableReason?,
    onPick: (TaUnavailableReason?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_list_filter),
                contentDescription = stringResource(CoreR.string.ta_unavailable_filter),
                tint =
                    if (picked != null) MaterialTheme.colorScheme.primary
                    else LocalContentColor.current,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val pick: (TaUnavailableReason?) -> Unit = {
                open = false
                onPick(it)
            }
            ReasonItem(null, reasons.values.sum(), picked, pick)
            // One alone says what all of them does
            if (reasons.size > 1) {
                reasons.forEach { (reason, count) -> ReasonItem(reason, count, picked, pick) }
            }
            if (membersOnly > 0) {
                HorizontalDivider(Modifier.padding(vertical = MaterialTheme.spacings.small))
                ReasonItem(TaUnavailableReason.MEMBERS_ONLY, membersOnly, picked, pick)
            }
        }
    }
}

@Composable
private fun ReasonItem(
    reason: TaUnavailableReason?,
    count: Int,
    picked: TaUnavailableReason?,
    onPick: (TaUnavailableReason?) -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(reason?.title ?: CoreR.string.ta_unavailable_all)) },
        leadingIcon = {
            if (reason == picked) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else if (reason != null) {
                Icon(painter = painterResource(reason.icon), contentDescription = null)
            }
        },
        trailingIcon = {
            Text(
                text = formatNumber(count.toLong()),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        onClick = { onPick(reason) },
    )
}

/** Why the video can't be watched on YouTube any more, under its card's other lines. */
@Composable
private fun ReasonLine(reason: TaUnavailableReason) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
        Icon(
            painter = painterResource(reason.icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(reason.title),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** That YouTube hasn't been asked about [count] more videos yet, which aren't listed until then. */
@Composable
private fun StillChecking(count: Int, modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.shapes.large,
                )
                .padding(MaterialTheme.spacings.medium)
    ) {
        Text(
            text =
                stringResource(
                    CoreR.string.ta_unavailable_checking_title,
                    formatNumber(count.toLong()),
                ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(CoreR.string.ta_unavailable_checking_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val TaUnavailableReason.title: Int
    get() =
        when (this) {
            TaUnavailableReason.REMOVED -> CoreR.string.ta_unavailable_removed
            TaUnavailableReason.PRIVATE -> CoreR.string.ta_unavailable_private
            TaUnavailableReason.MEMBERS_ONLY -> CoreR.string.ta_unavailable_members
            TaUnavailableReason.ACCOUNT_TERMINATED -> CoreR.string.ta_unavailable_account
        }

private val TaUnavailableReason.icon: Int
    get() =
        when (this) {
            TaUnavailableReason.REMOVED -> CoreR.drawable.ic_video_off
            TaUnavailableReason.PRIVATE -> CoreR.drawable.ic_lock
            TaUnavailableReason.MEMBERS_ONLY -> CoreR.drawable.ic_star
            TaUnavailableReason.ACCOUNT_TERMINATED -> CoreR.drawable.ic_user_x
        }
