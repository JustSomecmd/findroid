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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadEntry
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemEvent
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemState
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiLinePlace
import dev.jdtech.jellyfin.film.presentation.jrwi.toQueueEntry
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.jrwi.JrwiComment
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

/**
 * One post: its video and audio behind one switch and one Play button, then its text, pictures,
 * files, links and comments.
 */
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
    // Opened from a line found in the search, to play from there
    playLineOnOpen: JrwiLinePlace? = null,
    // Opened from a comment found in the search: its ID
    commentToShow: String? = null,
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
        // What it was opened to play plays once, not again on coming back
        var autoPlayed by rememberSaveable { mutableStateOf(false) }
        // Loaded again on coming back from the player, for the new position
        LifecycleResumeEffect(postId) {
            viewModel.load(
                postId,
                startVideo = playVideoOnOpen && !autoPlayed,
                startAudio = playAudioOnOpen && !autoPlayed,
                startLine = playLineOnOpen.takeIf { !autoPlayed },
            )
            autoPlayed = true
            onPauseOrDispose {}
        }
        val scope = rememberCoroutineScope()
        val audioState = audioViewModel.player.state.collectAsStateWithLifecycle()
        ObserveAsEvents(viewModel.events) { event ->
            when (event) {
                is JrwiItemEvent.PlayVideo ->
                    startTaPlayback(
                        context,
                        event.episodeId,
                        startFromBeginning = event.fromStart,
                        positionSeconds = event.positionSeconds,
                        videoId = event.videoId,
                        leftAtSeconds = event.leftAtSeconds,
                    )
                // In the app's own audio player, which opens with it
                is JrwiItemEvent.PlayAudio -> {
                    audioViewModel.player.playJrwi(event.postId, event.fromStart)
                    onOpenAudioPlayer()
                }
                is JrwiItemEvent.PlayAudioAt -> {
                    audioViewModel.player.playJrwi(
                        event.postId,
                        startMs = (event.startSeconds * 1000).toLong(),
                        leftAtMs = (event.leftAtSeconds * 1000).toLong(),
                    )
                    onOpenAudioPlayer()
                }
                is JrwiItemEvent.Message -> {
                    val text = jrwiMessageText(context, event.message)
                    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                }
            }
        }
        val item = state.item
        val playsAudio = state.playsAudio
        // Where the audio player is in this episode, to the second, while it has it
        val livePosition by
            remember(item?.id) {
                derivedStateOf {
                    audioState.value
                        .takeIf { item != null && it.jrwiItem?.id == item.id }
                        ?.let { (it.positionMs / 1000).toDouble() }
                }
            }
        // Asked for where it's shown, so only that is drawn again each second
        val position = {
            if (playsAudio) livePosition ?: state.audioPosition else state.videoPosition
        }
        // From where the audio player was, when it lets go of this episode for its video
        fun playVideo(fromStart: Boolean = false) =
            audioViewModel.handOver(item?.id) { handedOver ->
                viewModel.playVideo(fromStart, freshPosition = handedOver)
            }
        fun openElsewhere(file: JrwiPostFile) =
            openJrwiFileElsewhere(context, scope, file, viewModel::fileOnPhone)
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
                onOpenElsewhere = ::openElsewhere,
            )
        }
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
                JrwiItemTopBar(
                    item = item,
                    postId = post?.id ?: item?.id,
                    offline = state.offline,
                    download = download,
                    onOpenYoutube = onOpenYoutube,
                    onDownload = { viewModel.startDownload() },
                    onRemoveDownload = viewModel::removeDownload,
                    navigateBack = navigateBack,
                )
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            if (item == null) {
                JrwiItemLoading(state.error, Modifier.padding(innerPadding))
                return@JrwiScaffold
            }
            val comments = state.content.comments
            val flatComments = remember(comments.items) { comments.items.withReplies() }
            val offlineMode = LocalOfflineMode.current
            val listState = rememberLazyListState()
            val found = rememberFoundComment(commentToShow, comments, flatComments, listState)
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = MaterialTheme.spacings.large),
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
            ) {
                item(key = "header") {
                    JrwiItemHeader(
                        item = item,
                        position = position(),
                        finished = state.finished,
                        playsAudio = playsAudio,
                        onChoose = viewModel::choose,
                        show = state.show,
                        onShowClick = { state.show?.let { onShowClick(it.id) } },
                    )
                }
                val underHeader =
                    Modifier.padding(horizontal = MaterialTheme.spacings.medium)
                        .padding(bottom = MaterialTheme.spacings.medium)
                if (item.video != null || item.audio != null) {
                    item(key = "buttons") {
                        JrwiPlayButtons(
                            item = item,
                            state = state,
                            position = position(),
                            onPlay = { fromStart ->
                                if (playsAudio) viewModel.playAudio(fromStart)
                                else playVideo(fromStart)
                            },
                            onToggleWatched = { viewModel.setWatched(!state.finished) },
                            audioDownload = download,
                            onDownloadAudio = viewModel::startDownload,
                            onRemoveAudio = viewModel::removeDownload,
                            videoDownload = videoDownload,
                            onVideoAction = { action, withFiles ->
                                viewModel.onVideoDownload(action, withFiles)
                                downloaderViewModel.onAction(action)
                            },
                            modifier = underHeader,
                        )
                    }
                } else if (download?.download?.done == false) {
                    item(key = "download") { JrwiDownloadProgress(download, underHeader) }
                }
                // In offline mode every page is a copy, so it goes without saying
                jrwiNotices(
                    offlineCopy = state.offline && !offlineMode,
                    heldElsewhere = state.heldElsewhere,
                )
                if (post == null) {
                    jrwiPostMissing(state.content.error)
                } else {
                    jrwiPostContent(
                        post = post,
                        files = shownFiles,
                        onOpen = { openUrl(context, it) },
                        // The post's pictures come first among what the viewer goes through
                        onPicture = { picked ->
                            pictures =
                                JrwiPictures(viewerItems.ifEmpty { picked.items }, picked.start)
                        },
                        onFile = { file ->
                            when (val tap = tapOn(file, viewerItems, viewModel::showFrom)) {
                                is FileTap.Show -> pictures = tap.pictures
                                is FileTap.Youtube -> onOpenYoutube(tap.videoId)
                                FileTap.Link -> openUrl(context, file.source)
                                FileTap.PlayVideo -> playVideo()
                                FileTap.PlayAudio -> viewModel.playAudio()
                                FileTap.Elsewhere -> openElsewhere(file)
                                FileTap.Inspect -> inspected = file
                                FileTap.None -> Unit
                            }
                        },
                        onOpenFile = ::openElsewhere,
                    )
                }
                jrwiComments(
                    comments = comments,
                    kept = state.content.commentsKept,
                    shown = flatComments,
                    // The archive's comment_count counts replies too, as the feed's cards do; the
                    // list's total counts only the comments that aren't replies
                    count = (if (item.hasBoth) post else item)?.commentCount ?: comments.total,
                    onOpen = { openUrl(context, it) },
                    onMore = viewModel::loadMoreComments,
                    lit = found,
                )
            }
        }
    }
}

/** What a tap on one of a post's files does. */
private sealed interface FileTap {
    /** In the viewer. */
    class Show(val pictures: JrwiPictures) : FileTap

    class Youtube(val videoId: String) : FileTap

    data object Link : FileTap

    data object PlayVideo : FileTap

    data object PlayAudio : FileTap

    /** In another app, which gets the file itself and not the archiver's token. */
    data object Elsewhere : FileTap

    /** In the file inspector. */
    data object Inspect : FileTap

    data object None : FileTap
}

/** What a tap on [file] does, with [viewerItems] what the viewer goes through. */
private fun tapOn(
    file: JrwiPostFile,
    viewerItems: List<JrwiShown>,
    showFrom: (JrwiPostFile) -> String?,
): FileTap {
    val shownAt = viewerItems.indexOfFile(file)
    return when {
        shownAt >= 0 && (file.type == "image" || file.type == "pdf") ->
            FileTap.Show(JrwiPictures(viewerItems, shownAt))
        file.type == "youtube" -> file.youtubeId?.let { FileTap.Youtube(it) } ?: FileTap.None
        file.type == "link" -> FileTap.Link
        // The episode's own video and audio play as Play does
        file.role == "video" -> FileTap.PlayVideo
        file.role == "audio" -> FileTap.PlayAudio
        file.type == "image" ->
            showFrom(file)?.let { FileTap.Show(jrwiPictures(listOf(it), 0)) } ?: FileTap.None
        file.type == "audio" || file.type == "video" -> FileTap.Elsewhere
        else -> FileTap.Inspect
    }
}

/** What can be done with the whole [item]; [postId] is the shown version's own post. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiItemTopBar(
    item: JrwiItem?,
    postId: Long?,
    offline: Boolean,
    download: JrwiDownloadEntry?,
    onOpenYoutube: (String) -> Unit,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    navigateBack: () -> Unit,
) {
    val context = LocalContext.current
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
                            contentDescription = stringResource(CoreR.string.jrwi_open_ta_page),
                        )
                    }
                }
            // A post with nothing to play has its download here, to read it without a
            // connection
            if (
                item != null &&
                    item.video == null &&
                    item.audio == null &&
                    (!offline || download != null)
            ) {
                JrwiPostDownloadButton(
                    entry = download,
                    onDownload = onDownload,
                    onRemove = onRemoveDownload,
                )
            }
            // The shown version's post in the archiver's web app, as a TubeArchivist
            // video's page opens it in TubeArchivist
            if (item != null) {
                val archiveUrl = jrwiUrl("/items/$postId")
                if (archiveUrl != null) {
                    IconButton(onClick = { openUrl(context, archiveUrl) }) {
                        Icon(
                            painterResource(CoreR.drawable.ic_external_link),
                            contentDescription = stringResource(CoreR.string.jrwi_open_in_archiver),
                        )
                    }
                }
            }
        },
        windowInsets = TopBarInsets,
        colors = jrwiTopBarColors(),
    )
}

@Composable
private fun JrwiItemLoading(error: String?, modifier: Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        else CircularProgressIndicator()
    }
}

/**
 * Play and what's beside it, for the version picked. [onVideoAction] also says whether the post's
 * files go with a video's download, or null where that isn't asked.
 */
@Composable
private fun JrwiPlayButtons(
    item: JrwiItem,
    state: JrwiItemState,
    position: Double,
    onPlay: (fromStart: Boolean) -> Unit,
    onToggleWatched: () -> Unit,
    audioDownload: JrwiDownloadEntry?,
    onDownloadAudio: (withFiles: Boolean) -> Unit,
    onRemoveAudio: () -> Unit,
    videoDownload: DownloaderState,
    onVideoAction: (DownloaderAction, withFiles: Boolean?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Its video can wait in the play queue
    val menu = LocalVideoMenu.current
    val queue = menu?.queue?.collectAsStateWithLifecycle()?.value
    val episode = state.jellyfinEpisode
    val entry = remember(item, episode, state.show) { item.toQueueEntry(episode, state.show?.name) }
    JrwiItemButtons(
        item = item,
        playsAudio = state.playsAudio,
        position = position,
        finished = state.finished,
        lookingUp = state.lookingUp,
        onPlay = onPlay,
        onToggleWatched = onToggleWatched,
        queued = queue != null && entry != null && entry.key in queue,
        onQueue =
            menu
                ?.takeIf { item.video != null }
                ?.let {
                    // Looked up in the menu while Jellyfin's copy isn't in
                    { it.openJrwi(item, state.show?.name, entry.takeIf { episode != null }) }
                },
        audioDownload = audioDownload,
        onDownloadAudio = onDownloadAudio,
        onRemoveAudio = onRemoveAudio,
        episode = episode,
        // Only then is there a choice to make about the post's files
        hasFiles =
            item.images.isNotEmpty() ||
                item.attachments.isNotEmpty() ||
                item.documents.isNotEmpty(),
        videoDownload = videoDownload,
        onDownloadVideo = { storageIndex, withFiles ->
            episode?.let { onVideoAction(DownloaderAction.Download(it, storageIndex), withFiles) }
        },
        onVideoAction = { onVideoAction(it, null) },
        modifier = modifier,
    )
}

/** That this is the phone's copy, and which other devices have one. */
private fun LazyListScope.jrwiNotices(
    offlineCopy: Boolean,
    heldElsewhere: List<CoordinatorHolder>,
) {
    if (offlineCopy) {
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
    if (heldElsewhere.isNotEmpty()) {
        item(key = "held_elsewhere") {
            AlsoDownloadedOn(
                heldElsewhere,
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacings.medium,
                        vertical = MaterialTheme.spacings.small,
                    ),
            )
        }
    }
}

/** In the place of the picked version's post: that it's loading, or the [error] it gave. */
private fun LazyListScope.jrwiPostMissing(error: String?) {
    if (error != null) {
        item(key = "post_error") { JrwiErrorLine(error) }
    } else {
        item(key = "post_loading") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun JrwiErrorLine(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
    )
}

/**
 * The post's comments, [shown] with their replies under them, and [count] of them in all; or that
 * there are none here, when they weren't [kept].
 */
private fun LazyListScope.jrwiComments(
    comments: TaListState<JrwiComment>,
    kept: Boolean,
    shown: List<FlatComment>,
    count: Int?,
    onOpen: (String) -> Unit,
    onMore: () -> Unit,
    /** The one the page was opened at. */
    lit: FoundComment?,
) {
    item(key = "comments_title") {
        JrwiSectionTitle(
            count?.let { stringResource(CoreR.string.ta_comments_count, it) }
                ?: stringResource(CoreR.string.jrwi_comments)
        )
    }
    items(shown, key = { "comment:" + it.comment.id }, contentType = { "comment" }) { flat ->
        JrwiCommentRow(
            comment = flat.comment,
            depth = flat.depth,
            onOpen = onOpen,
            modifier = lit?.takeIf { it.id == flat.comment.id }?.lit() ?: Modifier,
        )
    }
    val error = comments.error
    when {
        !kept ->
            item(key = "comments_error") {
                JrwiErrorLine(stringResource(CoreR.string.jrwi_not_saved))
            }
        error != null -> item(key = "comments_error") { JrwiErrorLine(error) }
        comments.hasMore && comments.page > 0 ->
            item(key = "more_comments") {
                TextButton(
                    onClick = onMore,
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacings.small),
                ) {
                    Text(stringResource(CoreR.string.jrwi_more_comments))
                }
            }
        comments.items.isEmpty() && !comments.loading ->
            item(key = "no_comments") {
                Text(
                    text = stringResource(CoreR.string.jrwi_no_comments),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
                )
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
