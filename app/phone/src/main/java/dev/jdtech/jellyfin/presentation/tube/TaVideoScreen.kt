package dev.jdtech.jellyfin.presentation.tube

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaVideoAction
import dev.jdtech.jellyfin.film.presentation.tube.TaVideoViewModel
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.presentation.components.AlsoDownloadedOn
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.components.FoldingText
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.components.rememberSides
import dev.jdtech.jellyfin.presentation.film.components.FOLD_MILLIS
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.isWideLayout
import dev.jdtech.jellyfin.tubearchivist.TaComment
import dev.jdtech.jellyfin.tubearchivist.TaStream
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.utils.ObserveAsEvents

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaVideoScreen(
    videoId: String,
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    /** Opens the JRWI page of the episode the video is the YouTube version of. */
    onJrwiItemClick: (itemId: Long) -> Unit,
    navigateBack: () -> Unit,
    /** The playlist the video was opened from, whose next videos then play after it. */
    playlistId: String? = null,
    viewModel: TaVideoViewModel = hiltViewModel(),
    downloaderViewModel: DownloaderViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val downloaderState by downloaderViewModel.state.collectAsStateWithLifecycle()

    // Loaded again when coming back from the player, for the new progress
    LifecycleResumeEffect(videoId) {
        viewModel.load(videoId)
        onPauseOrDispose {}
    }

    LaunchedEffect(state.episode) { state.episode?.let { downloaderViewModel.update(it) } }

    ObserveAsEvents(downloaderViewModel.events) { event ->
        when (event) {
            is DownloaderEvent.Successful -> viewModel.reloadEpisode()
            is DownloaderEvent.Deleted -> viewModel.downloadDeleted()
        }
    }

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    val play: (Boolean) -> Unit = { startFromBeginning ->
        state.episode?.let { episode ->
            // TubeArchivist's position comes first, as it may be newer than Jellyfin's
            val player = state.video?.player
            val position = player?.position
            val fromStart = startFromBeginning || player?.watched == true
            startTaPlayback(
                context = context,
                episodeId = episode.id,
                startFromBeginning = fromStart,
                positionSeconds = position,
                playlistId = playlistId,
                videoId = videoId,
            )
        }
    }

    // The video and its file and details on the server, to swipe between
    val sides = rememberSides()

    // An action on the server waiting to be confirmed
    var confirming by rememberSaveable { mutableStateOf<TaVideoAction?>(null) }
    val videoMenu = LocalVideoMenu.current
    // A deleted video has no page left to show
    ObserveAsEvents(viewModel.deleted) { navigateBack() }

    ServerSideTheme(sides) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = { BackButton(onClick = navigateBack) },
                    actions = {
                        // The title is already shown on the page, so the switch stands alone
                        TaSideSwitch(
                            sides = sides,
                            localIcon = CoreR.drawable.ic_play,
                            localLabel = stringResource(CoreR.string.ta_side_video),
                        )
                        // A JRWI episode's YouTube version has a way to the episode's page
                        state.jrwiItemId?.let { itemId ->
                            IconButton(onClick = { onJrwiItemClick(itemId) }) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_dice),
                                    contentDescription =
                                        stringResource(CoreR.string.ta_open_jrwi_page),
                                )
                            }
                        }
                        TaOpenInWebButton(path = "/video/$videoId")
                    },
                    windowInsets = TopBarInsets,
                )
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            val video = state.video
            Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                when {
                    video == null && state.error != null ->
                        Text(
                            text = state.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            modifier =
                                Modifier.align(Alignment.Center)
                                    .padding(MaterialTheme.spacings.default),
                        )
                    video == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else ->
                        TaSidePager(
                            sides = sides,
                            phone = {
                                TaVideoContent(
                                    video = video,
                                    state = state,
                                    downloaderState = downloaderState,
                                    onPlay = play,
                                    onToggleWatched = { viewModel.toggleWatched() },
                                    onToggleFavorite = { viewModel.toggleFavorite() },
                                    onDownloaderAction = { downloaderViewModel.onAction(it) },
                                    onVideoClick = onVideoClick,
                                    onChannelClick = onChannelClick,
                                    onAddTo = {
                                        videoMenu?.open(VideoMenuRequest.of(video, marks = false))
                                    },
                                )
                            },
                            server = {
                                TaVideoServerSide(
                                    video = video,
                                    offline = state.offline,
                                    metricSizes = state.metricSizes,
                                    onAction = { confirming = it },
                                    onMarkUnseen = { viewModel.markUnseen() },
                                )
                            },
                        )
                }
            }
        }
    }

    confirming?.let { action ->
        TaVideoActionDialog(
            action = action,
            count = 1,
            onConfirm = { ignore ->
                confirming = null
                viewModel.runAction(action, ignore)
            },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun TaVideoContent(
    video: TaVideo,
    state: dev.jdtech.jellyfin.film.presentation.tube.TaVideoState,
    downloaderState: dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState,
    onPlay: (startFromBeginning: Boolean) -> Unit,
    onToggleWatched: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownloaderAction: (DownloaderAction) -> Unit,
    onVideoClick: (String) -> Unit,
    onChannelClick: (String) -> Unit,
    /** Opens the menu with the play queue, Watch Later and the playlists. */
    onAddTo: () -> Unit,
) {
    val padding = MaterialTheme.spacings.medium
    val episode = state.episode
    // The play button shows TubeArchivist's watched state and position, which playing follows
    val shownEpisode = episode?.let { item ->
        val player = video.player ?: return@let item
        val position = player.position
        when {
            player.watched -> item.copy(played = true, playbackPositionTicks = 0)
            position != null ->
                item.copy(
                    played = false,
                    playbackPositionTicks = (position * TICKS_PER_SECOND).toLong(),
                )
            else -> item.copy(played = false)
        }
    }

    // Sideways, the thumbnail sits on the left with the title and buttons beside it
    val wide = isWideLayout()
    // Tapping the thumbnail still plays; the play button below says so (no button over it)
    val thumbnail: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier = modifier.clickable(enabled = episode != null) { onPlay(false) }) {
            TaVideoThumbnail(video = video, modifier = Modifier.fillMaxWidth())
        }
    }
    // L of the video page mockups: the title on its own, the channel, then play with watched and
    // like beside it, and adding to a playlist and downloading under them
    val info: @Composable (side: Dp, top: Dp) -> Unit = { side, top ->
        Column(
            modifier = Modifier.padding(start = side, end = side, top = top, bottom = padding / 2)
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(MaterialTheme.spacings.extraSmall))
            Text(
                text = videoDetails(video),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // In offline mode every page is a copy, so it goes without saying
            if (state.offline && !LocalOfflineMode.current) {
                Text(
                    text = stringResource(CoreR.string.ta_offline_copy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            AlsoDownloadedOn(state.heldElsewhere)
        }
    }
    val channelRow: @Composable (side: Dp) -> Unit = { side ->
        video.channel?.let { channel ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable { onChannelClick(channel.id) }
                        .padding(horizontal = side, vertical = padding / 2),
            ) {
                TaAvatar(path = channel.thumbUrl, size = 40.dp)
                Spacer(Modifier.width(MaterialTheme.spacings.medium))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    subscribersText(channel)?.let { subscribers ->
                        Text(
                            text = subscribers,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val buttons: @Composable (side: Dp) -> Unit = { side ->
        Column(modifier = Modifier.padding(horizontal = side, vertical = padding / 2)) {
            when {
                episode != null && shownEpisode != null ->
                    TaVideoButtons(
                        item = shownEpisode,
                        downloaderState = downloaderState,
                        onPlay = { onPlay(false) },
                        onToggleWatched = onToggleWatched,
                        onToggleFavorite = onToggleFavorite,
                        onAddTo = onAddTo,
                        onDownload = { storageIndex ->
                            onDownloaderAction(DownloaderAction.Download(episode, storageIndex))
                        },
                        onDownloadCancel = {
                            onDownloaderAction(DownloaderAction.CancelDownload(episode))
                        },
                        onDownloadDelete = {
                            onDownloaderAction(DownloaderAction.DeleteDownload(episode))
                        },
                        onDownloadPause = {
                            onDownloaderAction(DownloaderAction.PauseDownload(episode))
                        },
                        onDownloadResume = {
                            onDownloaderAction(DownloaderAction.ResumeDownload(episode))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                state.lookingUp ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(
                            text = stringResource(CoreR.string.ta_finding_in_jellyfin),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                else -> {
                    Text(
                        text = stringResource(CoreR.string.ta_not_in_jellyfin),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        TextButton(onClick = onToggleWatched) {
                            Text(
                                stringResource(
                                    if (video.player?.watched == true) {
                                        CoreR.string.ta_mark_unwatched
                                    } else {
                                        CoreR.string.ta_mark_watched
                                    }
                                )
                            )
                        }
                        TextButton(onClick = onAddTo) {
                            Text(stringResource(CoreR.string.ta_add_to_list))
                        }
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // Clear of the system's navigation buttons at the end
        contentPadding =
            PaddingValues(
                bottom =
                    MaterialTheme.spacings.large +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ),
    ) {
        if (wide) {
            item(key = "header") {
                Row(modifier = Modifier.padding(horizontal = padding)) {
                    thumbnail(Modifier.weight(0.42f))
                    Spacer(Modifier.width(padding))
                    Column(modifier = Modifier.weight(0.58f)) {
                        info(0.dp, 0.dp)
                        channelRow(0.dp)
                        buttons(0.dp)
                    }
                }
            }
        } else {
            item(key = "thumbnail") { thumbnail(Modifier.padding(horizontal = padding)) }
            item(key = "info") { info(padding, padding * 3 / 4) }
            if (video.channel != null) item(key = "channel") { channelRow(padding) }
            item(key = "buttons") { buttons(padding) }
        }
        video.description
            ?.takeIf { it.isNotBlank() }
            ?.let { description ->
                item(key = "description") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier =
                            Modifier.fillMaxWidth()
                                .padding(horizontal = padding, vertical = padding / 2),
                    ) {
                        FoldingText(
                            text = rememberLinkedText(description),
                            lines = 4,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(padding),
                        )
                    }
                }
            }
        if (state.similar.isNotEmpty()) {
            item(key = "similar") {
                Column(modifier = Modifier.padding(vertical = padding / 2)) {
                    TaSectionTitle(
                        text = stringResource(CoreR.string.ta_similar_videos),
                        modifier = Modifier.padding(horizontal = padding),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = padding),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    ) {
                        items(state.similar, key = { it.youtubeId }) { similar ->
                            TaVideoSmallCard(
                                video = similar,
                                onClick = { onVideoClick(similar.youtubeId) },
                            )
                        }
                    }
                }
            }
        }
        item(key = "comments_title") {
            val count = state.comments?.let { comments -> comments.sumOf { 1 + it.replies.size } }
            TaSectionTitle(
                text =
                    if (count != null && count > 0) {
                        stringResource(CoreR.string.ta_comments_count, count)
                    } else {
                        stringResource(CoreR.string.ta_comments)
                    },
                modifier = Modifier.padding(horizontal = padding),
            )
        }
        val comments = state.comments
        when {
            comments == null ->
                item(key = "comments_loading") {
                    Box(Modifier.fillMaxWidth().padding(padding)) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
            comments.isEmpty() ->
                item(key = "comments_empty") {
                    Text(
                        text = stringResource(CoreR.string.ta_no_comments),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = padding),
                    )
                }
            else ->
                items(comments, key = { "c" + it.id }) { comment ->
                    TaCommentItem(
                        comment = comment,
                        modifier = Modifier.padding(horizontal = padding),
                    )
                }
        }
    }
}

@Composable
internal fun TaCommentItem(
    comment: TaComment,
    modifier: Modifier = Modifier,
    times: TimeLinks? = null,
) {
    var showReplies by rememberSaveable(comment.id) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        TaCommentBody(comment, times)
        if (comment.replies.isNotEmpty()) {
            TextButton(
                onClick = { showReplies = !showReplies },
                modifier = Modifier.padding(start = 40.dp),
            ) {
                Text(
                    stringResource(
                        if (showReplies) CoreR.string.ta_hide_replies
                        else CoreR.string.ta_show_replies,
                        comment.replies.size,
                    )
                )
            }
            // They open and fold under the button, and what's below goes along
            val fold = tween<IntSize>(FOLD_MILLIS, easing = FastOutSlowInEasing)
            AnimatedVisibility(
                visible = showReplies,
                enter = expandVertically(fold, expandFrom = Alignment.Top),
                exit = shrinkVertically(fold, shrinkTowards = Alignment.Top),
            ) {
                Column(modifier = Modifier.padding(start = 40.dp)) {
                    comment.replies.forEach { reply -> TaCommentBody(reply, times) }
                }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = MaterialTheme.spacings.extraSmall))
    }
}

@Composable
private fun TaCommentBody(comment: TaComment, times: TimeLinks?) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = MaterialTheme.spacings.small)) {
        TaAvatar(path = comment.authorThumbnail, size = 32.dp)
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.author,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (comment.authorIsUploader) FontWeight.Bold else null,
                    color =
                        if (comment.authorIsUploader) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                comment.timeText?.let {
                    Text(
                        text = " • $it",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = rememberLinkedText(comment.text, times),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
                modifier = Modifier.padding(top = MaterialTheme.spacings.extraSmall),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_thumbs_up),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatCount(comment.likeCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (comment.isFavorited) {
                    Text(
                        text = " • " + stringResource(CoreR.string.ta_hearted),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun videoDetails(video: TaVideo): String {
    val parts = mutableListOf<String>()
    video.stats?.viewCount?.let {
        parts.add(stringResource(CoreR.string.ta_views, formatCount(it)))
    }
    video.stats?.likeCount?.let {
        parts.add(stringResource(CoreR.string.ta_likes, formatCount(it)))
    }
    fullDate(video.published)?.let { parts.add(it) }
    return parts.joinToString(" • ")
}

/**
 * The video's side on the server (option C of the mockups): its actions first, as a row of squares
 * like the video side's, then its file and details as label-over-value pairs, two to a row, in
 * cards.
 */
@Composable
private fun TaVideoServerSide(
    video: TaVideo,
    offline: Boolean,
    metricSizes: Boolean,
    onAction: (TaVideoAction) -> Unit,
    onMarkUnseen: () -> Unit,
) {
    val context = LocalContext.current
    val video0 = video.streams.firstOrNull { it.type != "audio" }
    val audio0 = video.streams.firstOrNull { it.type == "audio" }
    val file = buildList {
        video.mediaSize?.let {
            add(stringResource(CoreR.string.ta_info_size) to formatSize(it, metricSizes))
        }
        video.player
            ?.takeIf { it.duration > 0 }
            ?.let {
                add(stringResource(CoreR.string.ta_info_duration) to formatDuration(it.duration))
            }
        video.type?.let { add(stringResource(CoreR.string.ta_info_type) to videoTypeName(it)) }
        video0?.let {
            add(stringResource(CoreR.string.ta_info_video) to streamText(it, video = true))
        }
        audio0?.let {
            add(stringResource(CoreR.string.ta_info_audio) to streamText(it, video = false))
        }
        // Any further streams, as the file has them
        video.streams
            .filter { it !== video0 && it !== audio0 }
            .forEach {
                add(
                    stringResource(
                        if (it.type == "audio") CoreR.string.ta_info_audio
                        else CoreR.string.ta_info_video
                    ) to streamText(it, video = it.type != "audio")
                )
            }
    }
    val details = buildList {
        fullDate(video.published)?.let { add(stringResource(CoreR.string.ta_info_published) to it) }
        // As TubeArchivist kept it when it downloaded the video; a reindex leaves it
        video.dateDownloaded?.let {
            add(stringResource(CoreR.string.ta_info_downloaded) to fullTime(context, it * 1000))
        }
        formatTaDate(video.lastRefresh)?.let {
            add(stringResource(CoreR.string.ta_info_last_refreshed) to it)
        }
        video.active?.let { active ->
            add(
                stringResource(CoreR.string.ta_info_on_youtube) to
                    stringResource(
                        if (active) CoreR.string.ta_info_available else CoreR.string.ta_info_removed
                    )
            )
        }
        if (video.category.isNotEmpty()) {
            add(stringResource(CoreR.string.ta_info_category) to video.category.joinToString(", "))
        }
        video.commentCount?.let {
            add(stringResource(CoreR.string.ta_info_comments_saved) to it.toString())
        }
        video.sponsorblock?.let { sponsorBlock ->
            add(
                stringResource(CoreR.string.ta_sponsorblock) to
                    when {
                        !sponsorBlock.isEnabled -> stringResource(CoreR.string.ta_off)
                        sponsorBlock.segments.isEmpty() ->
                            stringResource(CoreR.string.ta_info_no_segments)
                        else ->
                            stringResource(
                                CoreR.string.ta_info_segments,
                                sponsorBlock.segments.size,
                            )
                    }
            )
        }
        if (video.playlist.isNotEmpty()) {
            add(stringResource(CoreR.string.ta_playlists) to video.playlist.size.toString())
        }
        add(stringResource(CoreR.string.ta_info_video_id) to video.youtubeId)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.medium,
                // Clear of the system's navigation buttons at the end
                bottom =
                    MaterialTheme.spacings.large +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
    ) {
        item(key = "actions") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
            ) {
                TaServerSquare(
                    icon = CoreR.drawable.ic_eye_off,
                    label = stringResource(CoreR.string.ta_server_unseen),
                    description = stringResource(CoreR.string.ta_mark_unseen),
                    onClick = onMarkUnseen,
                )
                TaServerSquare(
                    icon = CoreR.drawable.ic_external_link,
                    label = stringResource(CoreR.string.ta_server_youtube),
                    description = stringResource(CoreR.string.ta_open_on_youtube),
                    onClick = {
                        val url = "https://www.youtube.com/watch?v=${video.youtubeId}"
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
                    onClick = { onAction(TaVideoAction.REINDEX) },
                    enabled = !offline,
                )
                TaServerSquare(
                    icon = CoreR.drawable.ic_download,
                    label = stringResource(CoreR.string.ta_action_redownload),
                    onClick = { onAction(TaVideoAction.REDOWNLOAD) },
                    enabled = !offline,
                )
                TaServerSquare(
                    icon = CoreR.drawable.ic_trash,
                    label = stringResource(CoreR.string.ta_action_delete),
                    onClick = { onAction(TaVideoAction.DELETE) },
                    enabled = !offline,
                    danger = true,
                )
            }
        }
        if (offline) {
            item(key = "offline") {
                Text(
                    text = stringResource(CoreR.string.ta_offline_copy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        if (file.isNotEmpty() || video.mediaUrl != null) {
            item(key = "file") {
                Column {
                    TaServerLabel(stringResource(CoreR.string.ta_info_file))
                    if (file.isNotEmpty()) TaServerInfoCard(file)
                    video.mediaUrl?.let { path ->
                        Text(
                            text = path,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    // Wraps anywhere, not only at the slashes
                                    lineBreak = LineBreak.Simple,
                                    hyphens = Hyphens.None,
                                ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
                        )
                    }
                }
            }
        }
        if (video.subtitles.isNotEmpty()) {
            item(key = "subtitles") {
                Column {
                    TaServerLabel(stringResource(CoreR.string.ta_info_subtitles))
                    TaServerInfoCard(
                        video.subtitles.map { subtitle ->
                            (subtitle.name ?: subtitle.lang) to
                                stringResource(
                                    if (subtitle.source == "auto") {
                                        CoreR.string.ta_info_subtitle_auto
                                    } else {
                                        CoreR.string.ta_info_subtitle_user
                                    }
                                )
                        }
                    )
                }
            }
        }
        item(key = "details") {
            Column {
                TaServerLabel(stringResource(CoreR.string.ta_info_details))
                TaServerInfoCard(details)
                if (video.tags.isNotEmpty()) {
                    Text(
                        text = video.tags.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
                    )
                }
            }
        }
    }
}

/** TubeArchivist's video types by name: "videos" as Video. */
@Composable
private fun videoTypeName(type: String): String =
    when (type) {
        "videos" -> stringResource(CoreR.string.ta_type_video)
        "streams" -> stringResource(CoreR.string.ta_type_stream)
        "shorts" -> stringResource(CoreR.string.ta_type_short)
        else -> type
    }

/** A stream as "AV1 · 1080p · 1.1 Mbit/s", or "Opus · 111 kbit/s" for audio. */
private fun streamText(stream: TaStream, video: Boolean): String {
    val parts = mutableListOf(codecName(stream.codec))
    if (video) stream.height?.let { parts.add("${it}p") }
    stream.bitrate?.takeIf { it > 0 }?.let { parts.add(formatBitrate(it)) }
    return parts.joinToString(" · ")
}

/** avc1.640028 as H.264, av01 or av1 as AV1, opus as Opus; one it doesn't know as it is. */
private fun codecName(codec: String): String =
    when {
        codec.startsWith("avc") -> "H.264"
        codec.startsWith("hev") || codec.startsWith("hvc") -> "H.265"
        codec.startsWith("vp09") || codec.startsWith("vp9") -> "VP9"
        codec.startsWith("av01") || codec.startsWith("av1") -> "AV1"
        codec.startsWith("mp4a") || codec == "aac" -> "AAC"
        codec.startsWith("opus") -> "Opus"
        else -> codec
    }

/** Bits per second as 4.5 Mbit/s or 128 kbit/s. */
private fun formatBitrate(bitsPerSecond: Long): String =
    if (bitsPerSecond >= 1_000_000) {
        String.format(java.util.Locale.getDefault(), "%.1f Mbit/s", bitsPerSecond / 1_000_000.0)
    } else {
        "${bitsPerSecond / 1000} kbit/s"
    }
