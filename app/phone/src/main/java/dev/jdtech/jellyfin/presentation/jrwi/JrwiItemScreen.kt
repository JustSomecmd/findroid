package dev.jdtech.jellyfin.presentation.jrwi

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemEvent
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.toQueueEntry
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPostFile
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.presentation.audio.AudioViewModel
import dev.jdtech.jellyfin.presentation.components.AlsoDownloadedOn
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalVideoMenu
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import dev.jdtech.jellyfin.presentation.tube.fullDate
import dev.jdtech.jellyfin.presentation.tube.startTaPlayback
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.openUrl
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One post: its video and audio behind one switch and one Play button, then its text, pictures,
 * files, links and comments.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiItemScreen(
    postId: Long,
    onOpenYoutube: (String) -> Unit,
    /** Opens the page of the show the episode is from. */
    onShowClick: (showId: String) -> Unit,
    onOpenAudioPlayer: () -> Unit,
    navigateBack: () -> Unit,
    // Opened from the audio player to watch the video from where the audio was
    playVideoOnOpen: Boolean = false,
    // Opened from Home's hero to carry on with the audio
    playAudioOnOpen: Boolean = false,
    viewModel: JrwiItemViewModel = hiltViewModel(),
    audioViewModel: AudioViewModel = hiltViewModel(),
    // The video downloads through Jellyfin, as the app's other downloads
    downloaderViewModel: DownloaderViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        val context = LocalContext.current
        val state by viewModel.state.collectAsStateWithLifecycle()
        val download by viewModel.download.collectAsStateWithLifecycle()
        val videoDownload by downloaderViewModel.state.collectAsStateWithLifecycle()
        ReadShowColors(remember(state.show) { listOfNotNull(state.show) })
        LaunchedEffect(state.jellyfinEpisode) {
            state.jellyfinEpisode?.let { downloaderViewModel.update(it) }
        }
        ObserveAsEvents(downloaderViewModel.events) { event ->
            when (event) {
                is DownloaderEvent.Successful,
                is DownloaderEvent.Deleted -> viewModel.reloadEpisode()
            }
        }
        // Opened from the audio player to watch the video, it plays once, not again on coming back
        var autoPlayed by rememberSaveable { mutableStateOf(false) }
        // Loaded again on coming back from the player, for the new position
        LifecycleResumeEffect(postId) {
            viewModel.load(
                postId,
                startVideo = playVideoOnOpen && !autoPlayed,
                startAudio = playAudioOnOpen && !autoPlayed,
            )
            autoPlayed = true
            onPauseOrDispose {}
        }
        val scope = rememberCoroutineScope()
        val audioPlayer = audioViewModel.player
        val audioState = audioPlayer.state.collectAsStateWithLifecycle()
        ObserveAsEvents(viewModel.events) { event ->
            when (event) {
                is JrwiItemEvent.PlayVideo ->
                    startTaPlayback(
                        context,
                        event.episodeId,
                        startFromBeginning = event.fromStart,
                        positionSeconds = event.positionSeconds,
                        videoId = event.videoId,
                    )
                // In the app's own audio player, which opens with it
                is JrwiItemEvent.PlayAudio -> {
                    audioViewModel.player.playJrwi(event.postId, event.fromStart)
                    onOpenAudioPlayer()
                }
                is JrwiItemEvent.Message ->
                    Toast.makeText(context, jrwiMessageText(context, event.text), Toast.LENGTH_LONG)
                        .show()
            }
        }
        val item = state.item
        // Where the audio player is in this episode, to the second, while it has it
        val livePosition by
            remember(item?.id) {
                derivedStateOf {
                    audioState.value
                        .takeIf { item != null && it.jrwiItem?.id == item.id }
                        ?.let { (it.positionMs / 1000).toDouble() }
                }
            }
        // The video, after the audio player hands this episode over to it, when it has it
        fun playVideo(fromStart: Boolean = false) {
            if (item != null && audioState.value.jrwiItem?.id == item.id) {
                scope.launch {
                    audioPlayer.closeForVideo()
                    viewModel.playVideo(fromStart, freshPosition = true)
                }
            } else {
                viewModel.playVideo(fromStart)
            }
        }
        // A post's pictures, full screen, after one is tapped
        var pictures by remember { mutableStateOf<JrwiPictures?>(null) }
        // A file shown in the file inspector, after it's tapped
        var inspected by remember { mutableStateOf<JrwiPostFile?>(null) }
        inspected?.let { file ->
            JrwiFileInspector(
                file = file,
                hasLocalCopy = remember(file) { viewModel.localCopy(file) != null },
                loadPreview = viewModel::preview,
                fileOnPhone = viewModel::fileOnPhone,
                fileUrl = viewModel::fileUrl,
                onClose = { inspected = null },
            )
        }
        pictures?.let { shown ->
            JrwiPictureViewer(
                pictures = shown,
                onClose = { pictures = null },
                fileUrl = viewModel::fileUrl,
                pdfSource = viewModel::pdfSource,
                // Through a copy in the app, so the other app gets no token
                onOpenElsewhere = { file ->
                    openJrwiFileElsewhere(context, scope, file, viewModel::fileOnPhone)
                },
            )
        }
        val playsAudio = state.playsAudio
        // The picked version's own post, or the whole item when there's one version
        val post = state.content.post
        // Its pictures, then its picture files and PDFs, in one viewer (decision 19)
        val shownFiles = state.content.files
        val viewerItems =
            remember(post, shownFiles) {
                post?.let { jrwiViewerItems(it, shownFiles, viewModel::showFrom) }.orEmpty()
            }

        JrwiScaffold(
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = { BackButton(onClick = navigateBack) },
                    actions = {
                        // An episode on YouTube plays from here; its TubeArchivist page is a
                        // button of its own
                        item
                            ?.video
                            ?.takeIf { it.isYoutube }
                            ?.youtubeId
                            ?.let { youtubeId ->
                                IconButton(onClick = { onOpenYoutube(youtubeId) }) {
                                    Icon(
                                        painterResource(CoreR.drawable.ic_ta_ring_icon),
                                        contentDescription =
                                            stringResource(CoreR.string.jrwi_open_ta_page),
                                    )
                                }
                            }
                        // A post with nothing to play has its download here, to read it without a
                        // connection
                        if (
                            item != null &&
                                item.video == null &&
                                item.audio == null &&
                                (!state.offline || download != null)
                        ) {
                            JrwiPostDownloadButton(
                                entry = download,
                                onDownload = { viewModel.startDownload() },
                                onRemove = viewModel::removeDownload,
                            )
                        }
                        // The shown version's post in the archiver's web app, as a TubeArchivist
                        // video's page opens it in TubeArchivist
                        if (item != null) {
                            val archiveUrl = jrwiUrl("/items/${post?.id ?: item.id}")
                            if (archiveUrl != null) {
                                IconButton(onClick = { openUrl(context, archiveUrl) }) {
                                    Icon(
                                        painterResource(CoreR.drawable.ic_external_link),
                                        contentDescription =
                                            stringResource(CoreR.string.jrwi_open_in_archiver),
                                    )
                                }
                            }
                        }
                    },
                    windowInsets = TopBarInsets,
                    colors = jrwiTopBarColors(),
                )
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            if (item == null) {
                Box(
                    Modifier.padding(innerPadding).fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val error = state.error
                    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                    else CircularProgressIndicator()
                }
                return@JrwiScaffold
            }
            val comments = state.content.comments
            val flatComments = remember(comments.items) { comments.items.withReplies() }
            val offlineMode = LocalOfflineMode.current
            LazyColumn(
                contentPadding = PaddingValues(bottom = MaterialTheme.spacings.large),
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
            ) {
                item(key = "header") {
                    JrwiItemHeader(
                        item = item,
                        position =
                            if (playsAudio) livePosition ?: state.audioPosition
                            else state.videoPosition,
                        finished = state.finished,
                        playsAudio = playsAudio,
                        onChoose = viewModel::choose,
                        show = state.show,
                        onShowClick = { state.show?.let { onShowClick(it.id) } },
                    )
                }
                if (item.video != null || item.audio != null) {
                    item(key = "buttons") {
                        // Its video can wait in the play queue, and one on YouTube goes in
                        // TubeArchivist's playlists
                        val menu = LocalVideoMenu.current
                        val queue = menu?.queue?.collectAsStateWithLifecycle()?.value
                        val entry =
                            remember(item, state.jellyfinEpisode, state.show) {
                                item.toQueueEntry(state.jellyfinEpisode, state.show?.name)
                            }
                        JrwiItemButtons(
                            item = item,
                            playsAudio = playsAudio,
                            position =
                                if (playsAudio) livePosition ?: state.audioPosition
                                else state.videoPosition,
                            finished = state.finished,
                            lookingUp = state.lookingUp,
                            onPlay = { fromStart ->
                                if (playsAudio) viewModel.playAudio(fromStart)
                                else playVideo(fromStart)
                            },
                            onToggleWatched = { viewModel.setWatched(!state.finished) },
                            queued = queue != null && entry != null && entry.key in queue,
                            onQueue =
                                menu
                                    ?.takeIf { item.video != null }
                                    ?.let {
                                        {
                                            // Looked up in the menu while Jellyfin's copy isn't in
                                            it.openJrwi(
                                                item,
                                                state.show?.name,
                                                entry.takeIf { state.jellyfinEpisode != null },
                                            )
                                        }
                                    },
                            audioDownload = download,
                            onDownloadAudio = viewModel::startDownload,
                            onRemoveAudio = viewModel::removeDownload,
                            episode = state.jellyfinEpisode,
                            // Only then is there a choice to make about the post's files
                            hasFiles =
                                item.images.isNotEmpty() ||
                                    item.attachments.isNotEmpty() ||
                                    item.documents.isNotEmpty(),
                            videoDownload = videoDownload,
                            onDownloadVideo = { storageIndex, withFiles ->
                                state.jellyfinEpisode?.let { episode ->
                                    viewModel.keepVideo(withFiles)
                                    downloaderViewModel.onAction(
                                        DownloaderAction.Download(episode, storageIndex)
                                    )
                                }
                            },
                            onVideoAction = { action ->
                                when (action) {
                                    is DownloaderAction.Download -> viewModel.keepVideo()
                                    is DownloaderAction.DeleteDownload,
                                    is DownloaderAction.CancelDownload -> viewModel.forgetVideo()
                                    else -> {}
                                }
                                downloaderViewModel.onAction(action)
                            },
                            modifier =
                                Modifier.padding(
                                    start = MaterialTheme.spacings.medium,
                                    end = MaterialTheme.spacings.medium,
                                    bottom = MaterialTheme.spacings.medium,
                                ),
                        )
                    }
                } else if (download?.download?.done == false) {
                    item(key = "download") {
                        JrwiDownloadProgress(
                            entry = download,
                            modifier =
                                Modifier.padding(
                                    start = MaterialTheme.spacings.medium,
                                    end = MaterialTheme.spacings.medium,
                                    bottom = MaterialTheme.spacings.medium,
                                ),
                        )
                    }
                }
                // In offline mode every page is a copy, so it goes without saying
                if (state.offline && !offlineMode) {
                    item(key = "offline") {
                        Text(
                            text = stringResource(CoreR.string.jrwi_offline_copy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier =
                                Modifier.padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                        )
                    }
                }
                if (state.heldElsewhere.isNotEmpty()) {
                    item(key = "held_elsewhere") {
                        AlsoDownloadedOn(
                            state.heldElsewhere,
                            modifier =
                                Modifier.padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                        )
                    }
                }
                val error = state.content.error
                when {
                    post == null && error != null ->
                        item(key = "post_error") {
                            Text(
                                text = jrwiMessageText(context, error),
                                color = MaterialTheme.colorScheme.error,
                                modifier =
                                    Modifier.padding(horizontal = MaterialTheme.spacings.medium),
                            )
                        }
                    post == null ->
                        item(key = "post_loading") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    else ->
                        jrwiPostContent(
                            post = post,
                            files = state.content.files,
                            onOpen = { openUrl(context, it) },
                            // The post's pictures come first among what the viewer goes through
                            onPicture = { picked ->
                                pictures =
                                    JrwiPictures(viewerItems.ifEmpty { picked.items }, picked.start)
                            },
                            onFile = { file ->
                                val shownAt = viewerItems.indexOfFile(file)
                                when {
                                    shownAt >= 0 && (file.type == "image" || file.type == "pdf") ->
                                        pictures = JrwiPictures(viewerItems, shownAt)
                                    file.type == "youtube" -> file.youtubeId?.let(onOpenYoutube)
                                    file.type == "link" -> openUrl(context, file.source)
                                    // The episode's own video and audio play as Play does
                                    file.role == "video" -> playVideo()
                                    file.role == "audio" -> viewModel.playAudio()
                                    file.type == "image" ->
                                        viewModel.showFrom(file)?.let {
                                            pictures = jrwiPictures(listOf(it), 0)
                                        }
                                    // Other sound and video open in another app, which gets
                                    // the file itself and not the archiver's token
                                    file.type == "audio" || file.type == "video" ->
                                        openJrwiFileElsewhere(
                                            context,
                                            scope,
                                            file,
                                            viewModel::fileOnPhone,
                                        )
                                    else -> inspected = file
                                }
                            },
                            onOpenFile = { file ->
                                openJrwiFileElsewhere(context, scope, file, viewModel::fileOnPhone)
                            },
                        )
                }
                item(key = "comments_title") {
                    // The archive's comment_count counts replies too, as the feed's cards do;
                    // the list's total counts only the comments that aren't replies
                    val count =
                        (if (item.hasBoth) state.content.post else item)?.commentCount
                            ?: comments.total
                    JrwiSectionTitle(
                        stringResource(CoreR.string.jrwi_comments) + (count?.let { " ($it)" } ?: "")
                    )
                }
                items(
                    flatComments,
                    key = { "comment:" + it.comment.id },
                    contentType = { "comment" },
                ) { flat ->
                    JrwiCommentRow(
                        comment = flat.comment,
                        depth = flat.depth,
                        onOpen = { openUrl(context, it) },
                    )
                }
                when {
                    comments.error != null ->
                        item(key = "comments_error") {
                            Text(
                                text = jrwiMessageText(context, comments.error.orEmpty()),
                                color = MaterialTheme.colorScheme.error,
                                modifier =
                                    Modifier.padding(horizontal = MaterialTheme.spacings.medium),
                            )
                        }
                    comments.hasMore && comments.page > 0 ->
                        item(key = "more_comments") {
                            TextButton(
                                onClick = viewModel::loadMoreComments,
                                modifier =
                                    Modifier.padding(horizontal = MaterialTheme.spacings.small),
                            ) {
                                Text(stringResource(CoreR.string.jrwi_more_comments))
                            }
                        }
                    comments.items.isEmpty() && !comments.loading ->
                        item(key = "no_comments") {
                            Text(
                                text = stringResource(CoreR.string.jrwi_no_comments),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier.padding(horizontal = MaterialTheme.spacings.medium),
                            )
                        }
                }
            }
        }
    }
}

/**
 * A post's own text, pictures, files and links. [onOpen] opens an address in the browser, and
 * [fileUrl] gives an archived file's full address.
 */
private fun LazyListScope.jrwiPostContent(
    post: JrwiItem,
    files: List<JrwiPostFile>?,
    onOpen: (String?) -> Unit,
    onPicture: (JrwiPictures) -> Unit,
    onFile: (JrwiPostFile) -> Unit,
    /** Opens a file in another app, for archivers that list no files. */
    onOpenFile: (JrwiPostFile) -> Unit,
) {
    // Keyed by post, so switching versions never mixes the two
    val id = post.id
    // The site took it down, such as a members-only episode once it's on YouTube (v0.15)
    val removed =
        post.removedFromSite ?: post.versions.firstOrNull { it.postId == id }?.removedFromSite
    if (removed != null) {
        item(key = "removed:$id") {
            Text(
                text =
                    stringResource(
                        CoreR.string.jrwi_removed_from_site,
                        fullDate(removed) ?: removed,
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
            )
        }
    }
    val body = post.bodyHtml?.takeIf { it.isNotBlank() }
    if (body != null || !post.bodyText.isNullOrBlank()) {
        item(key = "body:$id") {
            JrwiHtmlText(
                html = body,
                text = post.bodyText.orEmpty(),
                modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
            )
        }
    }
    if (post.tags.isNotEmpty()) {
        item(key = "tags:$id") { JrwiTags(post.tags) }
    }
    if (post.images.isNotEmpty()) {
        item(key = "images:$id") {
            LazyRow(
                contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            ) {
                itemsIndexed(post.images) { index, image ->
                    JrwiPostPicture(
                        path = image.url,
                        modifier =
                            Modifier.height(220.dp)
                                .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                .clip(JrwiShape)
                                .clickable {
                                    onPicture(jrwiPictures(post.images.map { it.url }, index))
                                },
                    )
                }
            }
        }
    }
    // What the post has in it, to open in the file inspector (archiver 0.9.0 and newer): not the
    // episode's own video and audio, whose size shows under the title, nor the pictures, which are
    // in their row above
    val listed = files?.filter {
        it.role != "image" && it.role != "thumbnail" && it.role != "video" && it.role != "audio"
    }
    if (listed != null) {
        if (listed.isNotEmpty()) {
            item(key = "files_title:$id") {
                JrwiSectionTitle(stringResource(CoreR.string.jrwi_files))
            }
            itemsIndexed(listed, key = { index, _ -> "postfile:$id:$index" }) { _, file ->
                JrwiLinkRow(
                    icon = jrwiFileIcon(file.type),
                    text = file.name,
                    detail = jrwiFileDetail(file),
                    onClick = { onFile(file) },
                )
            }
        }
    } else {
        // Older archivers list a post's attachments and documents, which open in another app
        val attached = (post.attachments + post.documents).distinctBy { it.url }
        if (attached.isNotEmpty()) {
            item(key = "files_title:$id") {
                JrwiSectionTitle(stringResource(CoreR.string.jrwi_files))
            }
            items(attached, key = { "file:$id:" + it.url }) { file ->
                JrwiLinkRow(
                    icon = CoreR.drawable.ic_download,
                    text = file.name,
                    detail = file.size?.let { formatBytes(it) },
                    onClick = {
                        onOpenFile(JrwiPostFile(name = file.name, url = file.url, size = file.size))
                    },
                )
            }
        }
    }
    if (post.links.isNotEmpty()) {
        item(key = "links_title:$id") { JrwiSectionTitle(stringResource(CoreR.string.jrwi_links)) }
        items(post.links.distinctBy { it.url }, key = { "link:$id:" + it.url }) { link ->
            JrwiLinkRow(
                icon = CoreR.drawable.ic_external_link,
                text = link.text.ifBlank { link.url },
                detail = link.url.takeIf { link.text.isNotBlank() },
                onClick = { onOpen(link.url) },
            )
        }
    }
}

/**
 * The picture across the page, then over the title one line with the show it's from (its picture
 * and name, which open it) and the episode's details, then the title and the switch between the
 * video and the audio. [position] is in the timeline of the version that's picked. A post with
 * neither starts with that line and its title, its pictures being under its text, as on the web
 * app.
 */
@Composable
private fun JrwiItemHeader(
    item: JrwiItem,
    position: Double,
    finished: Boolean,
    playsAudio: Boolean,
    onChoose: (audio: Boolean) -> Unit,
    show: JrwiShow?,
    onShowClick: () -> Unit,
) {
    Column {
        if (item.video != null || item.audio != null)
            Box {
                // With its own bar, for the version that's picked
                JrwiThumbnail(item = item, modifier = Modifier.fillMaxWidth(), marks = false)
                val length =
                    (if (playsAudio) item.audio?.duration else item.video?.duration)
                        ?: item.duration
                if (!finished && position > 0 && length != null && length > 0) {
                    LinearProgressIndicator(
                        progress = { (position / length).toFloat().coerceIn(0f, 1f) },
                        trackColor = JrwiBarTrack,
                        modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    )
                }
            }
        Column(
            modifier =
                Modifier.padding(
                    start = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.medium,
                    bottom = MaterialTheme.spacings.small,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            // With the size of the version that's picked, which the files no longer list
            val size =
                if (playsAudio) item.audio?.size else item.video?.takeIf { !it.isYoutube }?.size
            val details =
                listOfNotNull(show?.name, itemDetails(item), size?.let { formatBytes(it) })
                    .joinToString(" · ")
            if (details.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.clip(JrwiShape)
                            .then(
                                if (show != null) Modifier.clickable(onClick = onShowClick)
                                else Modifier
                            )
                            .heightIn(min = 32.dp),
                ) {
                    if (show != null) {
                        val ownPicture = show.poster ?: show.banner
                        // The logo is shown whole, as on the show's spread
                        val logo = ownPicture == null && show.image != null
                        JrwiImage(
                            path = rememberShowPicture(show.id, show.image ?: ownPicture),
                            contentScale = if (logo) ContentScale.Fit else ContentScale.Crop,
                            modifier = Modifier.width(40.dp).aspectRatio(16f / 9f).clip(JrwiShape),
                        )
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                    }
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Bold, as in the feed
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = JrwiColors.Text,
            )
            if (item.locked) {
                Text(
                    text = stringResource(CoreR.string.jrwi_locked),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // The archived video was deleted once TubeArchivist had it from YouTube (v0.15)
            item.video?.handedOver?.let { handedOver ->
                Text(
                    text =
                        stringResource(
                            CoreR.string.jrwi_handed_over,
                            fullDate(handedOver.at) ?: handedOver.at.orEmpty(),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.video != null && item.audio != null) {
                JrwiVersionSwitch(
                    playsAudio = playsAudio,
                    onChoose = onChoose,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                )
            }
            if (!playsAudio && item.video?.isYoutube == true) {
                Text(
                    text = stringResource(CoreR.string.jrwi_youtube_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The switch between the video and the audio: two slim halves side by side, the picked one outlined
 * and lit in yellow, the other quiet.
 */
@Composable
private fun JrwiVersionSwitch(
    playsAudio: Boolean,
    onChoose: (audio: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.fillMaxWidth().selectableGroup(),
    ) {
        listOf(false, true).forEach { audio ->
            val picked = audio == playsAudio
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(JrwiShape)
                        .background(if (picked) JrwiTonal else Color.Transparent)
                        .border(
                            1.dp,
                            if (picked) JrwiColors.Accent else JrwiColors.Line,
                            JrwiShape,
                        )
                        .selectable(
                            selected = picked,
                            onClick = { onChoose(audio) },
                            role = Role.RadioButton,
                        ),
            ) {
                val color = if (picked) JrwiColors.Accent else JrwiColors.Muted
                Icon(
                    painterResource(
                        if (audio) CoreR.drawable.ic_headphones else CoreR.drawable.ic_film
                    ),
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    text =
                        stringResource(
                            if (audio) CoreR.string.jrwi_audio else CoreR.string.jrwi_video
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                )
            }
        }
    }
}

@Composable
internal fun JrwiLinkRow(icon: Int, text: String, detail: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(
                    horizontal = MaterialTheme.spacings.medium,
                    vertical = MaterialTheme.spacings.small,
                ),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            detail?.let {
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
}

/** A post's tags under its description, as the web app shows them. */
@Composable
internal fun JrwiTags(tags: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.spacings.medium,
                    vertical = MaterialTheme.spacings.small,
                ),
    ) {
        tags.forEach { tag ->
            Text(
                text = tag,
                style = MaterialTheme.typography.bodySmall,
                color = JrwiColors.ChipText,
                modifier =
                    Modifier.background(JrwiColors.Chip, JrwiLabelShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
