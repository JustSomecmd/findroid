package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.ChannelActionsViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TopicPick
import dev.jdtech.jellyfin.film.presentation.tube.TopicPickViewModel
import dev.jdtech.jellyfin.film.presentation.tube.VideoActionsViewModel
import dev.jdtech.jellyfin.film.presentation.tube.VideoMarks
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.playqueue.PlayQueue
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.presentation.jrwi.JrwiItemPicture
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.toQueueEntry
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind

/** Something a menu does besides what it does for every video, such as leaving a playlist. */
class VideoMenuAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val onClick: () -> Unit,
)

/** What a menu is opened for: one video, or several under one [title], such as a playlist's. */
class VideoMenuRequest(
    val title: String,
    val subtitle: String?,
    val thumbUrl: String?,
    val entries: List<PlayQueueEntry>,
    val extra: List<VideoMenuAction> = emptyList(),
    /** What Share sends, for something that's on YouTube. */
    val link: String? = null,
    /** The JRWI episode it's opened for, which gives the menu JRWI's look and its picture. */
    val jrwi: JrwiItem? = null,
    /** Still looking up what the [jrwi] episode has to play, so without [entries] yet. */
    val loading: Boolean = false,
    /** Opened from the play queue itself, whose own [extra] takes it out. */
    val fromQueue: Boolean = false,
    /** The one TubeArchivist video it's for, which can be marked and put in a topic. */
    val video: TaVideo? = null,
    /** Without the marks, on the video's own page, which has buttons for them. */
    val marks: Boolean = true,
) {
    /** Those that are TubeArchivist's, which its playlists can hold. */
    val videoIds: List<String>
        get() = entries.mapNotNull { it.videoId }

    companion object {
        fun of(
            video: TaVideo,
            extra: List<VideoMenuAction> = emptyList(),
            marks: Boolean = true,
        ) = of(video.toQueueEntry(), extra, video = video, marks = marks)

        fun of(
            entry: PlayQueueEntry,
            extra: List<VideoMenuAction> = emptyList(),
            fromQueue: Boolean = false,
            video: TaVideo? = null,
            marks: Boolean = true,
        ) =
            VideoMenuRequest(
                title = entry.title,
                subtitle = entry.subtitle,
                thumbUrl = entry.thumbUrl,
                entries = listOf(entry),
                extra = extra,
                link = entry.videoId?.let(::youtubeLink),
                fromQueue = fromQueue,
                video = video,
                marks = marks,
            )

        private fun youtubeLink(videoId: String) = "https://youtu.be/$videoId"

        /**
         * For a JRWI episode, whose [entry] is null while it's looked up or when it has none. What
         * TubeArchivist and YouTube do with a video, such as playlists and sharing, stays out of
         * it: JRWI's side is apart from them.
         */
        internal fun of(
            item: JrwiItem,
            showName: String?,
            entry: PlayQueueEntry?,
            loading: Boolean,
            extra: List<VideoMenuAction>,
        ) =
            VideoMenuRequest(
                title = item.title,
                subtitle = showName,
                thumbUrl = null,
                entries = listOfNotNull(entry),
                extra = extra,
                jrwi = item,
                loading = loading,
            )
    }
}

/** A Jellyfin movie or episode to wait in the play queue, or null for anything else. */
fun FindroidItem.toQueueEntry(videoId: String? = null): PlayQueueEntry? {
    val kind =
        when (this) {
            is FindroidMovie -> BaseItemKind.MOVIE
            is FindroidEpisode -> BaseItemKind.EPISODE
            else -> return null
        }
    return PlayQueueEntry(
        videoId = videoId,
        itemId = id.toString(),
        kind = kind.serialName,
        title = name,
        subtitle = (this as? FindroidEpisode)?.seriesName,
        thumbUrl =
            (images.primary.takeIf { this is FindroidEpisode } ?: images.backdrop)?.toString(),
        duration = (runtimeTicks / TICKS_PER_SECOND).takeIf { it > 0 },
    )
}

/** Opens the menu of a video or a channel, from anywhere in the app that shows one. */
class VideoMenu
internal constructor(
    /** What waits in the play queue, for a page to show what's in it. */
    val queue: StateFlow<PlayQueue>,
    /** Opens the play queue's page. */
    val openQueue: () -> Unit,
    private val showJrwi: (JrwiItem, String?, PlayQueueEntry?, List<VideoMenuAction>) -> Unit,
    private val showDownload: (FindroidItem, PlayQueueEntry, List<VideoMenuAction>) -> Unit,
    private val showTopics: (TopicPick) -> Unit,
    private val showChannel: (ChannelMenuRequest) -> Unit,
    private val show: (VideoMenuRequest, Boolean) -> Unit,
) {
    fun open(request: VideoMenuRequest) = show(request, false)

    /** The menu of a download, as TubeArchivist's video when it's one. */
    fun openDownload(
        item: FindroidItem,
        entry: PlayQueueEntry,
        extra: List<VideoMenuAction> = emptyList(),
    ) = showDownload(item, entry, extra)

    fun openChannel(request: ChannelMenuRequest) = showChannel(request)

    /**
     * The menu of the JRWI episode [item], in JRWI's look. What it has to play is looked up while
     * the menu is open, unless the page has it already ([entry]).
     */
    fun openJrwi(
        item: JrwiItem,
        showName: String?,
        entry: PlayQueueEntry? = null,
        extra: List<VideoMenuAction> = emptyList(),
    ) = showJrwi(item, showName, entry, extra)

    /** Straight to the playlists to save the videos to. */
    fun saveToPlaylist(request: VideoMenuRequest) = show(request, true)

    /** The topics to put a video or a whole channel in. */
    fun moveToTopic(pick: TopicPick) = showTopics(pick)
}

/** The menu of the videos shown, or null where there's none, as in the player. */
val LocalVideoMenu = staticCompositionLocalOf<VideoMenu?> { null }

/** A tap opens the video, and holding it its menu, where the page has one. */
@Composable
fun Modifier.videoClickable(request: VideoMenuRequest, onClick: () -> Unit): Modifier {
    val menu = LocalVideoMenu.current ?: return clickable(onClick = onClick)
    val haptic = LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick,
        onLongClickLabel = stringResource(CoreR.string.video_menu),
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            menu.open(request)
        },
    )
}

/**
 * A tap opens the JRWI episode, and holding it its menu, with [extra] besides the play queue. One
 * that has neither a video nor an [extra] only opens.
 */
@Composable
fun Modifier.jrwiClickable(
    item: JrwiItem,
    showName: String?,
    extra: List<VideoMenuAction> = emptyList(),
    onClick: () -> Unit,
): Modifier {
    val menu = LocalVideoMenu.current
    if (menu == null || (item.video == null && extra.isEmpty())) return clickable(onClick = onClick)
    val haptic = LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick,
        onLongClickLabel = stringResource(CoreR.string.video_menu),
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            menu.openJrwi(item, showName, extra = extra)
        },
    )
}

/** The three dots of a video, or nothing where the page has no menu. */
@Composable
fun VideoMenuButton(request: VideoMenuRequest, modifier: Modifier = Modifier) {
    val menu = LocalVideoMenu.current ?: return
    IconButton(onClick = { menu.open(request) }, modifier = modifier.size(40.dp)) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_more_vertical),
            contentDescription = stringResource(CoreR.string.video_menu),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Has [LocalVideoMenu] for [content], and shows the menu and the playlists and topics it opens. */
@Composable
fun VideoMenuHost(
    onOpenQueue: () -> Unit,
    viewModel: VideoActionsViewModel = hiltViewModel(),
    topicViewModel: TopicPickViewModel = hiltViewModel(),
    channelViewModel: ChannelActionsViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var request by remember { mutableStateOf<VideoMenuRequest?>(null) }
    var saving by remember { mutableStateOf<VideoMenuRequest?>(null) }
    var moving by remember { mutableStateOf<TopicPick?>(null) }
    var channel by remember { mutableStateOf<ChannelMenuRequest?>(null) }
    val scope = rememberCoroutineScope()
    val openQueue by rememberUpdatedState(onOpenQueue)
    val menu = remember {
        VideoMenu(
            queue = viewModel.queue,
            openQueue = { openQueue() },
            showJrwi = { item, showName, known, extra ->
                val lookUp = known == null && item.video != null
                val asked = VideoMenuRequest.of(item, showName, known, loading = lookUp, extra)
                request = asked
                if (lookUp) {
                    scope.launch {
                        val found = viewModel.jrwiEntry(item, showName)
                        // Closed meanwhile, or opened for something else
                        if (request === asked) {
                            request =
                                VideoMenuRequest.of(item, showName, found, loading = false, extra)
                        }
                    }
                }
            },
            showDownload = { item, entry, extra ->
                scope.launch {
                    val video = viewModel.videoOf(item)
                    video?.let(viewModel::lookUp)
                    request = VideoMenuRequest.of(entry, extra, video = video)
                }
            },
            showTopics = { pick ->
                topicViewModel.open(pick)
                moving = pick
            },
            showChannel = { channel = it },
        ) { asked, toPlaylist ->
            if (toPlaylist) {
                viewModel.loadOwn()
                saving = asked
            } else {
                asked.video?.let(viewModel::lookUp)
                request = asked
            }
        }
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_SHORT).show()
    }
    ObserveAsEvents(channelViewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_SHORT).show()
    }
    ObserveAsEvents(topicViewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_SHORT).show()
    }

    CompositionLocalProvider(LocalVideoMenu provides menu, content = content)

    request?.let { asked ->
        val queue by viewModel.queue.collectAsStateWithLifecycle()
        val marks by viewModel.marks.collectAsStateWithLifecycle()
        val topics by topicViewModel.all.collectAsStateWithLifecycle()
        VideoMenuLook(asked) {
            VideoMenuSheet(
                request = asked,
                actions =
                    videoActions(context, asked, viewModel, queue, marks, topics != null, menu) +
                        asked.extra,
                onDismiss = { request = null },
            )
        }
    }
    channel?.let { asked ->
        ChannelMenuSheet(
            request = asked,
            viewModel = channelViewModel,
            onMove = { menu.moveToTopic(TopicPick(asked.channel.name, channel = asked.channel)) },
            onDismiss = { channel = null },
        )
    }
    MarkChannelWatchedDialog(channelViewModel)
    moving?.let { pick ->
        TopicPickSheet(pick = pick, viewModel = topicViewModel, onDismiss = { moving = null })
    }
    saving?.let { asked ->
        val own by viewModel.own.collectAsStateWithLifecycle()
        VideoMenuLook(asked) {
            SaveToPlaylistDialog(
                playlists = own,
                videoIds = asked.videoIds,
                onToggle = { playlist, on ->
                    viewModel.setInPlaylist(playlist, asked.videoIds, on)
                },
                onCreate = { name -> viewModel.create(name, asked.videoIds) },
                onDismiss = { saving = null },
            )
        }
    }
}

/** A JRWI episode's menu in the archiver's colours, as its page is; others in the app's. */
@Composable
private fun VideoMenuLook(request: VideoMenuRequest, content: @Composable () -> Unit) {
    if (request.jrwi != null) JrwiTheme(content) else content()
}

private fun videoActions(
    context: Context,
    request: VideoMenuRequest,
    viewModel: VideoActionsViewModel,
    queue: PlayQueue,
    marks: VideoMarks?,
    hasTopics: Boolean,
    menu: VideoMenu,
): List<VideoMenuAction> = buildList {
    fun add(@DrawableRes icon: Int, label: Int, onClick: () -> Unit) =
        add(VideoMenuAction(icon, context.getString(label), onClick))
    val entries = request.entries
    if (entries.isNotEmpty()) {
        add(CoreR.drawable.ic_list_start, CoreR.string.play_queue_next) {
            viewModel.playNext(entries)
        }
        if (!request.fromQueue && entries.all { it.key in queue }) {
            add(CoreR.drawable.ic_x, CoreR.string.play_queue_remove) {
                viewModel.removeFromQueue(entries)
            }
        } else {
            add(CoreR.drawable.ic_list_end, CoreR.string.play_queue_add) {
                viewModel.addToQueue(entries)
            }
        }
    }
    if (!request.fromQueue && !queue.isEmpty) {
        add(
            VideoMenuAction(
                CoreR.drawable.ic_list_video,
                context.getString(CoreR.string.play_queue_open, queue.entries.size),
                menu.openQueue,
            )
        )
    }
    request.video?.let { video ->
        val marked = marks?.takeIf { request.marks && it.videoId == video.youtubeId }
        if (marked != null) {
            add(
                CoreR.drawable.ic_check,
                if (marked.watched) CoreR.string.ta_mark_unwatched
                else CoreR.string.ta_mark_watched,
            ) {
                viewModel.setWatched(video, !marked.watched)
            }
            add(
                if (marked.seen) CoreR.drawable.ic_eye_off else CoreR.drawable.ic_eye,
                if (marked.seen) CoreR.string.ta_mark_unseen else CoreR.string.ta_mark_seen,
            ) {
                viewModel.setSeen(video, !marked.seen)
            }
        }
        if (hasTopics && viewModel.online) {
            add(CoreR.drawable.ic_folder, CoreR.string.ta_topic_move) {
                menu.moveToTopic(TopicPick(video.title, video.youtubeId, video.channel))
            }
        }
    }
    val videoIds = request.videoIds
    // JRWI's side has nothing of TubeArchivist's playlists
    if (videoIds.isNotEmpty() && request.jrwi == null && viewModel.online) {
        if (videoIds.size == 1) {
            add(CoreR.drawable.ic_clock, CoreR.string.ta_save_watch_later) {
                viewModel.saveForLater(videoIds)
            }
        }
        add(
            CoreR.drawable.ic_list_plus,
            if (videoIds.size == 1) CoreR.string.ta_save_to_playlist
            else CoreR.string.ta_playlist_add_all,
            { menu.saveToPlaylist(request) },
        )
    }
    request.link?.let { link ->
        add(CoreR.drawable.ic_share, CoreR.string.video_menu_share) {
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, request.title)
                    .putExtra(Intent.EXTRA_TEXT, link)
            context.startActivity(Intent.createChooser(send, null))
        }
    }
}

@Composable
private fun VideoMenuSheet(
    request: VideoMenuRequest,
    actions: List<VideoMenuAction>,
    onDismiss: () -> Unit,
) {
    MenuSheet(
        title = request.title,
        subtitle = request.subtitle,
        actions = actions,
        onDismiss = onDismiss,
        picture = {
            val picture =
                Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)
            if (request.jrwi != null) JrwiItemPicture(request.jrwi, picture)
            else TaImage(path = request.thumbUrl, modifier = picture)
        },
    ) {
        if (request.loading) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        } else if (request.jrwi?.video != null && request.entries.isEmpty()) {
            Text(
                text = stringResource(CoreR.string.jrwi_not_in_jellyfin),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacings.default,
                        vertical = 14.dp,
                    ),
            )
        }
    }
}

/**
 * A menu from the foot of the screen: what it's for at its top, with its [picture], then [note] and
 * the [actions]. A tap does one and closes it.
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
            HorizontalDivider()
            note()
            actions.forEach { action ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable {
                                action.onClick()
                                scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                            }
                            .padding(horizontal = MaterialTheme.spacings.default, vertical = 14.dp),
                ) {
                    Icon(
                        painter = painterResource(action.icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(MaterialTheme.spacings.default))
                    Text(text = action.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.size(MaterialTheme.spacings.medium))
        }
    }
}

/**
 * The playlists made in TubeArchivist, ticked where [videoIds] are all in them. Ticking adds the
 * videos and unticking takes them out; a new playlist can be made here too, with them in it.
 */
@Composable
private fun SaveToPlaylistDialog(
    playlists: List<TaPlaylist>?,
    videoIds: List<String>,
    onToggle: (TaPlaylist, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CoreR.string.ta_save_to_playlist)) },
        text = {
            Column {
                when {
                    playlists == null ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
                        ) {
                            CircularProgressIndicator()
                        }
                    playlists.isEmpty() ->
                        Text(
                            text = stringResource(CoreR.string.ta_no_custom_playlists),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    else ->
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                            items(playlists, key = { it.id }) { playlist ->
                                val inside =
                                    remember(playlist, videoIds) {
                                        val ids = playlist.entries.mapTo(HashSet()) { it.youtubeId }
                                        ids.containsAll(videoIds)
                                    }
                                // At once, until TubeArchivist's answer brings the playlist anew
                                var checked by remember(playlist, inside) { mutableStateOf(inside) }
                                val toggle: (Boolean) -> Unit = {
                                    checked = it
                                    onToggle(playlist, it)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { toggle(!checked) },
                                ) {
                                    Checkbox(checked = checked, onCheckedChange = toggle)
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(CoreR.string.ta_new_playlist)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            onCreate(newName)
                            newName = ""
                        },
                        enabled = newName.isNotBlank() && playlists != null,
                    ) {
                        Text(stringResource(CoreR.string.ta_create))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.ta_done)) }
        },
    )
}
