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
import dev.jdtech.jellyfin.film.presentation.tube.VideoActionsViewModel
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.toQueueEntry
import dev.jdtech.jellyfin.utils.ObserveAsEvents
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
) {
    /** Those that are TubeArchivist's, which its playlists can hold. */
    val videoIds: List<String>
        get() = entries.mapNotNull { it.videoId }

    companion object {
        fun of(video: TaVideo, extra: List<VideoMenuAction> = emptyList()) =
            of(video.toQueueEntry(), extra)

        fun of(entry: PlayQueueEntry, extra: List<VideoMenuAction> = emptyList()) =
            VideoMenuRequest(
                title = entry.title,
                subtitle = entry.subtitle,
                thumbUrl = entry.thumbUrl,
                entries = listOf(entry),
                extra = extra,
                link = entry.videoId?.let { "https://youtu.be/$it" },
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

private const val TICKS_PER_SECOND = 10_000_000.0

/** Opens the menu of a video, from anywhere in the app that shows one. */
class VideoMenu internal constructor(private val show: (VideoMenuRequest, Boolean) -> Unit) {
    fun open(request: VideoMenuRequest) = show(request, false)

    /** Straight to the playlists to save the videos to. */
    fun saveToPlaylist(request: VideoMenuRequest) = show(request, true)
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

/** Has [LocalVideoMenu] for [content], and shows the menu and the playlists it opens. */
@Composable
fun VideoMenuHost(
    viewModel: VideoActionsViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var request by remember { mutableStateOf<VideoMenuRequest?>(null) }
    var saving by remember { mutableStateOf<VideoMenuRequest?>(null) }
    val menu = remember {
        VideoMenu { asked, toPlaylist ->
            if (toPlaylist) {
                viewModel.loadOwn()
                saving = asked
            } else {
                request = asked
            }
        }
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_SHORT).show()
    }

    CompositionLocalProvider(LocalVideoMenu provides menu, content = content)

    request?.let { asked ->
        VideoMenuSheet(
            request = asked,
            actions =
                videoActions(context, asked, viewModel) { menu.saveToPlaylist(asked) } +
                    asked.extra,
            onDismiss = { request = null },
        )
    }
    saving?.let { asked ->
        val own by viewModel.own.collectAsStateWithLifecycle()
        SaveToPlaylistDialog(
            playlists = own,
            videoIds = asked.videoIds,
            onToggle = { playlist, on -> viewModel.setInPlaylist(playlist, asked.videoIds, on) },
            onCreate = { name -> viewModel.create(name, asked.videoIds) },
            onDismiss = { saving = null },
        )
    }
}

private fun videoActions(
    context: Context,
    request: VideoMenuRequest,
    viewModel: VideoActionsViewModel,
    onSaveToPlaylist: () -> Unit,
): List<VideoMenuAction> = buildList {
    fun add(@DrawableRes icon: Int, label: Int, onClick: () -> Unit) =
        add(VideoMenuAction(icon, context.getString(label), onClick))
    add(CoreR.drawable.ic_list_start, CoreR.string.play_queue_next) {
        viewModel.playNext(request.entries)
    }
    add(CoreR.drawable.ic_list_end, CoreR.string.play_queue_add) {
        viewModel.addToQueue(request.entries)
    }
    val videoIds = request.videoIds
    if (videoIds.isNotEmpty() && viewModel.online) {
        if (videoIds.size == 1) {
            add(CoreR.drawable.ic_clock, CoreR.string.ta_save_watch_later) {
                viewModel.saveForLater(videoIds)
            }
        }
        add(
            CoreR.drawable.ic_list_plus,
            if (videoIds.size == 1) CoreR.string.ta_save_to_playlist
            else CoreR.string.ta_playlist_add_all,
            onSaveToPlaylist,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoMenuSheet(
    request: VideoMenuRequest,
    actions: List<VideoMenuAction>,
    onDismiss: () -> Unit,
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
                TaImage(
                    path = request.thumbUrl,
                    modifier =
                        Modifier.width(96.dp)
                            .aspectRatio(16f / 9f)
                            .clip(MaterialTheme.shapes.small),
                )
                Spacer(Modifier.width(MaterialTheme.spacings.medium))
                Column {
                    Text(
                        text = request.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    request.subtitle?.let {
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
