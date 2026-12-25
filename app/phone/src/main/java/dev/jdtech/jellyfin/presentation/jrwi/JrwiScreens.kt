package dev.jdtech.jellyfin.presentation.jrwi

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiFeedPost
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemEvent
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiItemViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiMessages
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiPageDownload
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiPageDownloadResult
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiServerViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiSettingsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowPage
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsState
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiStatsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.pages
import dev.jdtech.jellyfin.film.presentation.jrwi.toQueueEntry
import dev.jdtech.jellyfin.jrwi.JrwiAuthor
import dev.jdtech.jellyfin.jrwi.JrwiBadge
import dev.jdtech.jellyfin.jrwi.JrwiCheckRun
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiContinue
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPostFile
import dev.jdtech.jellyfin.jrwi.JrwiProblem
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.jrwi.JrwiStatus
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptsCheck
import dev.jdtech.jellyfin.jrwi.JrwiUpNext
import dev.jdtech.jellyfin.jrwi.asPostFile
import dev.jdtech.jellyfin.presentation.audio.AudioViewModel
import dev.jdtech.jellyfin.presentation.audio.averageColor
import dev.jdtech.jellyfin.presentation.components.AlsoDownloadedOn
import dev.jdtech.jellyfin.presentation.components.MediaHero
import dev.jdtech.jellyfin.presentation.components.heroBleed
import dev.jdtech.jellyfin.presentation.components.heroTimeLeft
import dev.jdtech.jellyfin.presentation.components.openInApp
import dev.jdtech.jellyfin.presentation.components.pageSwipes
import dev.jdtech.jellyfin.presentation.components.rememberPageSwiper
import dev.jdtech.jellyfin.presentation.film.components.HomeTitleHeader
import dev.jdtech.jellyfin.presentation.film.components.LocalMainBarActions
import dev.jdtech.jellyfin.presentation.film.components.StorageSelectionDialog
import dev.jdtech.jellyfin.presentation.film.components.TabTopBar
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalVideoMenu
import dev.jdtech.jellyfin.presentation.tube.PlayQueueCard
import dev.jdtech.jellyfin.presentation.tube.TA_CARD_MIN_WIDTH
import dev.jdtech.jellyfin.presentation.tube.TaSectionTitle
import dev.jdtech.jellyfin.presentation.tube.TaServerCard
import dev.jdtech.jellyfin.presentation.tube.TaSidePager
import dev.jdtech.jellyfin.presentation.tube.TaSideSwitch
import dev.jdtech.jellyfin.presentation.tube.VideoMenuAction
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import dev.jdtech.jellyfin.presentation.tube.fullDate
import dev.jdtech.jellyfin.presentation.tube.jrwiClickable
import dev.jdtech.jellyfin.presentation.tube.recalculateWindowInsetsUnlessPaged
import dev.jdtech.jellyfin.presentation.tube.relativeDate
import dev.jdtech.jellyfin.presentation.tube.rememberSeparateRowScroll
import dev.jdtech.jellyfin.presentation.tube.serverSideShown
import dev.jdtech.jellyfin.presentation.tube.startTaPlayback
import dev.jdtech.jellyfin.presentation.tube.switchSide
import dev.jdtech.jellyfin.presentation.tube.taUrl
import dev.jdtech.jellyfin.thumbs.JellyfinUserPicture
import dev.jdtech.jellyfin.thumbs.JrwiShowPictures
import dev.jdtech.jellyfin.thumbs.JrwiSiteLook
import dev.jdtech.jellyfin.thumbs.JrwiTaThumbs
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Address of the JRWI archiver, for the images it serves. */
val LocalJrwiBaseUrl = staticCompositionLocalOf<String?> { null }

/** Full address of a path the archiver gives, such as /files/posts/300/thumbnail.webp. */
@Composable
internal fun jrwiUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    // Including a picture kept on the phone with a download
    if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file:")) {
        return path
    }
    val base = LocalJrwiBaseUrl.current ?: return null
    return base + (if (path.startsWith("/")) path else "/$path")
}

@Composable
internal fun JrwiImage(
    path: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** Behind the picture, before it loads and around it when it's fitted. */
    background: Color = JrwiColors.Picture,
    /** Told the picture's own size once it has loaded. */
    onLoaded: ((Size) -> Unit)? = null,
) {
    AsyncImage(
        model = jrwiUrl(path),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(background),
        onSuccess =
            onLoaded?.let { told ->
                { state: AsyncImagePainter.State.Success -> told(state.painter.intrinsicSize) }
            },
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface JrwiTaThumbsEntryPoint {
    fun jrwiTaThumbs(): JrwiTaThumbs

    fun jrwiShowPictures(): JrwiShowPictures

    fun jrwiSiteLook(): JrwiSiteLook

    fun jellyfinUserPicture(): JellyfinUserPicture
}

/**
 * Show [showId]'s picture at [path] as kept on the phone, so it shows at once and offline: the kept
 * copy while there is one, read again from the archiver in the background and swapped when it has
 * changed; the archiver's address until a copy is kept.
 */
@Composable
internal fun rememberShowPicture(showId: String, path: String?): String? {
    val context = LocalContext.current
    val pictures = remember {
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                JrwiTaThumbsEntryPoint::class.java,
            )
            .jrwiShowPictures()
    }
    val changes by pictures.changes.collectAsStateWithLifecycle()
    // A picture kept on the phone with a download, or another server's, is shown as it is
    val ours = path?.takeIf { !it.startsWith("file:") }
    LaunchedEffect(showId, ours) { if (ours != null) pictures.refresh(showId, ours) }
    val saved = remember(showId, changes) { pictures.saved(showId) }
    return if (ours != null) saved ?: ours else path
}

/**
 * An item's picture: TubeArchivist's full-size thumbnail when the episode is a YouTube upload
 * TubeArchivist has, else (and while that's asked for, or when it doesn't load) the archive's.
 */
@Composable
internal fun JrwiItemPicture(
    item: JrwiItem,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val thumbs = remember {
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                JrwiTaThumbsEntryPoint::class.java,
            )
            .jrwiTaThumbs()
    }
    val youtubeId = remember(item) { thumbs.youtubeIdOf(item) }
    // Held per video: produceState kept its value when the key changed, so a card reused for
    // another episode (the list moving, a new episode at the top) went on showing the one before's
    // thumbnail, as it never asked again
    var taPath by remember(youtubeId) { mutableStateOf(youtubeId?.let { thumbs.cached(it) }) }
    LaunchedEffect(youtubeId) {
        if (youtubeId != null && taPath == null) taPath = thumbs.resolve(youtubeId)
    }
    val ta = taUrl(taPath)
    if (ta == null) {
        JrwiImage(path = item.thumbnail, contentScale = contentScale, modifier = modifier)
        return
    }
    val archive = jrwiUrl(item.thumbnail)
    AsyncImage(
        model = ta,
        contentDescription = null,
        contentScale = contentScale,
        // TubeArchivist's can't be reached offline, or has gone: the archive's then
        error = archive?.let { rememberAsyncImagePainter(it) },
        modifier = modifier.background(JrwiColors.Picture),
    )
}

internal val TOP_BAR_INSETS
    @Composable get() = WindowInsets.statusBars.union(WindowInsets.displayCutout)

/**
 * A comment's date as the site shows it, once: the archive reads replies' dates with the time in
 * twice ("2d 2d"), so a text that's the same thing twice over is shown halved.
 */
private fun shownOnce(text: String): String {
    val words = text.trim().split(WHITESPACE)
    if (words.size % 2 != 0) return text
    val half = words.size / 2
    return if (words.subList(0, half) == words.subList(half, words.size)) {
        words.subList(0, half).joinToString(" ")
    } else {
        text
    }
}

private val WHITESPACE = Regex("\\s+")

/** Turns a message from a JRWI page into text. */
internal fun jrwiMessageText(context: Context, message: String): String =
    when (message) {
        JrwiMessages.SAVED -> context.getString(CoreR.string.jrwi_saved)
        JrwiMessages.CHECK_STARTED -> context.getString(CoreR.string.jrwi_check_started)
        JrwiMessages.CHECK_RUNNING -> context.getString(CoreR.string.jrwi_check_running)
        JrwiMessages.NOT_IN_JELLYFIN -> context.getString(CoreR.string.jrwi_not_in_jellyfin)
        JrwiMessages.NOT_SAVED -> context.getString(CoreR.string.jrwi_not_saved)
        JrwiMessages.STOPPING -> context.getString(CoreR.string.jrwi_stopping)
        JrwiMessages.NOTHING_RUNNING -> context.getString(CoreR.string.jrwi_nothing_running)
        JrwiMessages.REREAD_STARTED -> context.getString(CoreR.string.jrwi_reread_started)
        JrwiMessages.PODCAST_READING -> context.getString(CoreR.string.jrwi_podcast_reading)
        else -> message
    }

/**
 * Opens an address in the browser, or whatever app handles it. Only web and mail addresses: a link
 * in a post's text can be anything, and no other kind is handed on.
 */
internal fun openUrl(context: Context, url: String?) {
    if (url == null) return
    val uri = url.toUri()
    if (uri.scheme?.lowercase() !in OPENABLE_SCHEMES) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        return
    }
    // Inside the app, as Gmail opens links; YouTube's in its app
    openInApp(context, url)
}

private val OPENABLE_SCHEMES = setOf("http", "https", "mailto")

// The JRWI tab

/**
 * JRWI mode's Home: what was started and not finished, then the archive's feed, as the web app's
 * Home has it, with a search button in its bar. Its server side, to the left as with
 * TubeArchivist's Home, is the archive's numbers in purple, with a button in the bar to the
 * archiver's admin page. A swipe, a tap on the switch, or a double tap on the tab turns it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiHomeScreen(
    onItemClick: (Long) -> Unit,
    /** Opens a post's page and plays it: the post ID, and whether it's the audio. */
    onPlayItem: (Pair<Long, Boolean>) -> Unit,
    onShowClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    onSetUp: () -> Unit,
    sides: PagerState,
    viewModel: JrwiShowsViewModel = hiltViewModel(),
    // The server side's, loaded ahead from here (the same ones the server side uses)
    serverViewModel: JrwiServerViewModel = hiltViewModel(),
    statsViewModel: JrwiStatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // A post's pictures full screen, after one is tapped in the feed
    var pictures by remember { mutableStateOf<JrwiPictures?>(null) }
    pictures?.let { shown ->
        JrwiPictureViewer(
            pictures = shown,
            onClose = { pictures = null },
            fileUrl = viewModel::fileUrl,
            pdfSource = viewModel::pdfSource,
        )
    }
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose {}
    }
    val scope = rememberCoroutineScope()
    // Offline: Continue watching from what's on the phone, without the feed or the server side
    val offline = state.offline
    // The server side's numbers and status a moment after Home, and again every so often while
    // it's open, so turning to it shows them straight away rather than loading them then
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.configured, offline) {
        if (!state.configured || offline) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(SERVER_PRELOAD_DELAY_MS)
            while (true) {
                statsViewModel.preload(staleAfterMs = SERVER_PRELOAD_EVERY_MS)
                try {
                    serverViewModel.refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
                delay(SERVER_PRELOAD_EVERY_MS)
            }
        }
    }
    val onServer = !offline && sides.serverSideShown(serverFirst = true)
    val adminUrl = jrwiUrl(JRWI_ADMIN_PATH)
    // The archiver, from the header's pill, as TubeArchivist's servers from its Home
    var serverSheet by rememberSaveable { mutableStateOf(false) }
    // One page with the glow behind its bar, as the other JRWI pages, so the bar is one colour
    JrwiTheme {
        if (serverSheet) {
            val baseUrl = LocalJrwiBaseUrl.current
            JrwiServerSheet(
                address = baseUrl,
                version = state.version,
                error = state.error,
                offline = offline,
                onSettings = {
                    serverSheet = false
                    onSetUp()
                },
                onOpenWebApp = baseUrl?.let { url -> { openUrl(context, url) } },
                onDismiss = { serverSheet = false },
            )
        }
        JrwiScaffold(
            modifier = Modifier.fillMaxSize().recalculateWindowInsetsUnlessPaged(),
            topBar = {
                // As TubeArchivist Home's header: the archiver's pill with the side switch next to
                // it, and search at the other end, in the side's colours: the archiver's yellow,
                // or the purple of its server side, blending between them along with a swipe
                val header =
                    @Composable {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                            // The archiver's name as the title, and the search field holding the
                            // side switch
                            HomeTitleHeader(
                                serverName = stringResource(CoreR.string.jrwi_tab),
                                isLoading =
                                    state.configured &&
                                        state.loading &&
                                        state.shows.isEmpty() &&
                                        state.error == null,
                                isError = state.error != null,
                                onServerClick = { serverSheet = true },
                                onErrorClick = { serverSheet = true },
                                onRetryClick = { viewModel.load(force = true) },
                                onSearchClick = onSearchClick,
                                // The app's settings, as on every main tab
                                onUserClick = LocalMainBarActions.current?.onAccount,
                                barKey = onServer,
                                // On the archive's numbers, the archiver's admin page, as from
                                // JRWI's Downloads
                                endActions =
                                    if (state.configured && !offline) {
                                        {
                                            AnimatedVisibility(
                                                visible = onServer,
                                                enter = fadeIn(),
                                                exit = fadeOut(),
                                            ) {
                                                JrwiHeaderLinkButton(adminUrl)
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                actions =
                                    if (state.configured && !offline) {
                                        {
                                            TaSideSwitch(
                                                onServer = onServer,
                                                onToggle = { sides.switchSide(scope) },
                                                localIcon = CoreR.drawable.ic_home,
                                                localLabel =
                                                    stringResource(CoreR.string.ta_side_home),
                                                showLabel = false,
                                                serverFirst = true,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                modifier =
                                    Modifier.windowInsetsPadding(TOP_BAR_INSETS)
                                        .padding(
                                            horizontal = MaterialTheme.spacings.medium,
                                            vertical = MaterialTheme.spacings.small,
                                        ),
                            )
                        }
                    }
                JrwiSideTheme(sides = sides, serverFirst = true, content = header)
            },
            contentWindowInsets = TOP_BAR_INSETS,
        ) { innerPadding ->
            if (!state.configured) {
                JrwiSetUpPrompt(onSetUp, Modifier.padding(innerPadding))
                return@JrwiScaffold
            }
            if (offline) {
                JrwiHomeList(
                    state = state,
                    onItemClick = onItemClick,
                    onPlayItem = onPlayItem,
                    listState = viewModel.homeListState,
                    onPicture = { pictures = it },
                    onOpen = { openUrl(context, it) },
                    onLoadDetails = viewModel::loadFeedDetails,
                    onLoadMore = viewModel::loadMoreFeed,
                    modifier = Modifier.padding(innerPadding),
                )
                return@JrwiScaffold
            }
            TaSidePager(
                state = sides,
                serverFirst = true,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    PullToRefreshBox(
                        isRefreshing = state.loading,
                        onRefresh = { viewModel.load(force = true) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        JrwiHomeList(
                            state = state,
                            onItemClick = onItemClick,
                            onPlayItem = onPlayItem,
                            listState = viewModel.homeListState,
                            onPicture = { pictures = it },
                            onOpen = { openUrl(context, it) },
                            onLoadDetails = viewModel::loadFeedDetails,
                            onLoadMore = viewModel::loadMoreFeed,
                            onHideUpNext = viewModel::hideUpNext,
                        )
                    }
                },
                server = {
                    // Only while it's shown, so the archiver is asked only then
                    JrwiSheetTheme {
                        Box(
                            modifier =
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background)
                        ) {
                            JrwiServerContent(
                                onShowClick = onShowClick,
                                onItemClick = onItemClick,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                },
            )
        }
    }
}

// JRWI Home loads its server side this long after it shows, and again this often while open
private const val SERVER_PRELOAD_DELAY_MS = 2_000L
private const val SERVER_PRELOAD_EVERY_MS = 10 * 60_000L

/** The archiver JRWI mode is connected to, from its Home's pill: its address and version. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiServerSheet(
    address: String?,
    version: String?,
    error: String?,
    offline: Boolean,
    onSettings: () -> Unit,
    onOpenWebApp: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier.padding(
                    start = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    bottom = MaterialTheme.spacings.default,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            TaServerCard(
                logo = {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_dice),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                },
                kind = stringResource(CoreR.string.jrwi_archiver),
                name = address,
                lines = listOfNotNull(version?.let { "jrwi-archiver $it" }),
                status =
                    when {
                        offline -> stringResource(CoreR.string.offline_mode)
                        error != null -> error
                        else ->
                            stringResource(
                                if (version != null) CoreR.string.ta_connected
                                else CoreR.string.ta_checking
                            )
                    },
                isError = !offline && error != null,
                buttonText = stringResource(CoreR.string.title_settings),
                onButtonClick = onSettings,
            )
            onOpenWebApp?.let { open ->
                TextButton(onClick = open) { Text(stringResource(CoreR.string.jrwi_open_web_app)) }
            }
        }
    }
}

/** A square button in Home's header that opens [url], a page of the archiver's web app. */
@Composable
internal fun JrwiHeaderLinkButton(url: String?) {
    val context = LocalContext.current
    Surface(
        onClick = { openUrl(context, url) },
        enabled = url != null,
        modifier = Modifier.fillMaxHeight().aspectRatio(1f),
        shape = LocalPillShape.current,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_external_link),
                contentDescription = stringResource(CoreR.string.jrwi_open_in_archiver),
            )
        }
    }
}

/** A small outlined button at a card's top right that opens [url], a page of the archiver's. */
@Composable
private fun JrwiCardLinkButton(url: String) {
    val context = LocalContext.current
    val label = stringResource(CoreR.string.jrwi_open_in_archiver)
    OutlinedButton(
        onClick = { openUrl(context, url) },
        shape = LocalPillShape.current,
        border = BorderStroke(1.dp, JrwiPurple.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = JrwiColors.Text),
        contentPadding = PaddingValues(horizontal = 10.dp),
        modifier = Modifier.height(36.dp).semantics { contentDescription = label },
    ) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_external_link),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(CoreR.string.jrwi_open_short),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** The archiver's admin page: what it's doing, its controls, and the posts it couldn't save. */
internal const val JRWI_ADMIN_PATH = "/admin"

/**
 * Continue watching, then the archive's feed: every post on its own, newest first, loaded a page at
 * a time as it's scrolled, as the web app's Home. Offline, Continue watching alone, or a note that
 * nothing on the phone has been started.
 */
@Composable
private fun JrwiHomeList(
    state: JrwiShowsState,
    onItemClick: (Long) -> Unit,
    onPlayItem: (Pair<Long, Boolean>) -> Unit,
    listState: LazyListState,
    onPicture: (JrwiPictures) -> Unit,
    onOpen: (String?) -> Unit,
    onLoadDetails: (Long) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    onHideUpNext: (show: String) -> Unit = {},
) {
    val showNames = remember(state.shows) { state.shows.associate { it.id to it.name } }
    val menu = LocalVideoMenu.current
    val queue = menu?.queue?.collectAsStateWithLifecycle()?.value
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(MaterialTheme.spacings.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = modifier.fillMaxSize(),
    ) {
        // The hero: the first of Continue watching, else of Up next, else the newest post with
        // something to play
        val heroContinue = state.continueWatching.firstOrNull()
        val heroUpNext = if (heroContinue == null) state.upNext.firstOrNull() else null
        val heroItem =
            heroContinue?.item
                ?: heroUpNext?.item
                ?: state.latest.firstOrNull { it.video != null || it.audio != null }
        if (heroItem != null) {
            item(key = "hero") {
                val postId = heroContinue?.progress?.postId ?: heroUpNext?.postId ?: heroItem.id
                JrwiHomeHero(
                    item = heroItem,
                    postId = postId,
                    progress = heroContinue?.progress,
                    kicker =
                        stringResource(
                            when {
                                heroContinue != null -> CoreR.string.jrwi_continue_watching
                                heroUpNext != null -> CoreR.string.jrwi_up_next
                                else -> CoreR.string.hero_newest
                            }
                        ),
                    showName = showNames[heroItem.show],
                    onPlay = { audio -> onPlayItem(postId to audio) },
                    onOpen = { onItemClick(postId) },
                    modifier =
                        Modifier.heroBleed(
                            horizontal = MaterialTheme.spacings.medium,
                            top = MaterialTheme.spacings.medium,
                        ),
                )
            }
        }
        // What waits in the play queue, as TubeArchivist's Home has it
        if (menu != null && queue != null && !queue.isEmpty) {
            item(key = "play_queue") {
                PlayQueueCard(
                    queue = queue,
                    onClick = menu.openQueue,
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (state.offline && state.continueWatching.isEmpty()) {
            item(key = "offline") {
                Text(
                    text = stringResource(CoreR.string.jrwi_offline_home),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.error?.let { error ->
            item { Text(text = error, color = MaterialTheme.colorScheme.error) }
        }
        val continueRest = state.continueWatching.drop(1)
        val upNextRest = if (heroUpNext != null) state.upNext.drop(1) else state.upNext
        if (continueRest.isNotEmpty()) {
            item(key = "continue") {
                JrwiItemRow(title = stringResource(CoreR.string.jrwi_continue_watching)) {
                    items(continueRest, key = { "continue:" + it.item.id }) { entry ->
                        JrwiContinueCard(
                            entry = entry,
                            showName = showNames[entry.item.show],
                            // On the version it was played in
                            onClick = { onItemClick(entry.progress.postId ?: entry.item.id) },
                            modifier = Modifier.width(240.dp),
                        )
                    }
                }
            }
        }
        // Per show, what follows the last episode finished, as the archiver works it out
        if (upNextRest.isNotEmpty()) {
            item(key = "up_next") {
                JrwiItemRow(title = stringResource(CoreR.string.jrwi_up_next)) {
                    items(upNextRest, key = { "up_next:" + it.show }) { entry ->
                        JrwiUpNextCard(
                            entry = entry,
                            showName = showNames[entry.show],
                            // On the version played last in the show
                            onClick = { onItemClick(entry.postId ?: entry.item.id) },
                            onHide = { onHideUpNext(entry.show) },
                            modifier = Modifier.width(240.dp).animateItem(),
                        )
                    }
                }
            }
        }
        if (state.feed.isNotEmpty()) {
            item(key = "feed_title") { TaSectionTitle(stringResource(CoreR.string.jrwi_latest)) }
        }
        // Cards of one kind, so scrolling reuses them rather than building each anew
        itemsIndexed(
            state.feed,
            key = { _, entry -> "feed:" + entry.post.id },
            contentType = { _, _ -> "feed_post" },
        ) { index, entry ->
            val post = entry.post
            LaunchedEffect(post.id) { onLoadDetails(post.id) }
            // The next page, a few posts before the end
            if (index >= state.feed.size - FEED_PREFETCH) {
                LaunchedEffect(state.feed.size) { onLoadMore() }
            }
            JrwiFeedCard(
                entry = entry,
                showName = showNames[post.show],
                onClick = { onItemClick(post.id) },
                onPicture = onPicture,
                onOpen = onOpen,
            )
        }
        if (state.feedLoading) {
            item(key = "feed_loading") {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}

/**
 * JRWI Home's hero: [item] on [postId]'s version (the one played last), with how far it got when
 * it's from Continue watching. Resume plays that version: the video through its page, the audio in
 * the audio player.
 */
@Composable
private fun JrwiHomeHero(
    item: JrwiItem,
    postId: Long,
    progress: JrwiProgress?,
    kicker: String,
    showName: String?,
    onPlay: (audio: Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val audio = item.video == null || (item.audio != null && postId == item.audio?.postId)
    val length =
        progress?.duration
            ?: (if (audio) item.audio?.duration else item.video?.duration)
            ?: item.duration
    val position = progress?.position?.takeIf { it > 0 }
    val started = position != null && length != null && length > position
    MediaHero(
        picture = { pictureModifier ->
            JrwiItemPicture(
                item = item,
                contentScale = ContentScale.Crop,
                modifier = pictureModifier,
            )
        },
        kicker = kicker,
        title = item.title,
        subtitle = listOfNotNull(showName, itemDetails(item)).joinToString(" · "),
        progress = if (started) (position!! / length!!).toFloat() else null,
        timeLeft = if (started) heroTimeLeft(length!! - position!!) else null,
        started = started,
        onPlay = { onPlay(audio) },
        onOpen = onOpen,
        accent = JrwiColors.Accent,
        onAccent = JrwiColors.AccentInk,
        // The site's square corners, as the JRWI pages' other buttons
        buttonShape = JrwiShape,
        modifier = modifier,
    )
}

// How many posts before the end of the feed the next page is asked for
private const val FEED_PREFETCH = 5

/**
 * A post in the feed, laid out as the web app's feed has it: its media, then the show and date, its
 * title, a short preview of its text that opens in place, its files and tags, likes, comments, the
 * post in the archive's web app, and its first comments. A tap opens the post's page, and pictures
 * open full screen.
 */
@Composable
private fun JrwiFeedCard(
    entry: JrwiFeedPost,
    showName: String?,
    onClick: () -> Unit,
    onPicture: (JrwiPictures) -> Unit,
    onOpen: (String?) -> Unit,
) {
    val post = entry.post
    val full = entry.full
    // Its pictures, then its picture files and PDFs, in one viewer, as on the web app's feed
    val shown = remember(full) { full?.let { jrwiViewerItems(it) }.orEmpty() }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(JrwiShape)
                // See-through over the site's pattern, as the site's posts are
                .background(
                    if (LocalJrwiPattern.current != null) Color.Transparent else JrwiColors.Card
                )
                .border(1.dp, JrwiColors.Line, JrwiShape)
                .jrwiClickable(post, showName, onClick = onClick)
    ) {
        JrwiFeedMedia(
            post = post,
            pictures = full?.images.orEmpty().map { it.url },
            // The post's pictures come first among what the viewer goes through
            onPicture = { picked ->
                onPicture(JrwiPictures(shown.ifEmpty { picked.items }, picked.start))
            },
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier = Modifier.padding(vertical = MaterialTheme.spacings.medium),
        ) {
            val inset = Modifier.padding(horizontal = MaterialTheme.spacings.medium)
            JrwiFeedMeta(post = post, showName = showName, modifier = inset)
            Text(
                text = post.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = JrwiColors.Text,
                modifier = inset,
            )
            if (full != null) {
                JrwiFeedText(post = full, modifier = inset)
                JrwiFeedFiles(
                    post = full,
                    onClick = onClick,
                    onShow = { file ->
                        val at = shown.indexOfFile(file)
                        if (at >= 0) onPicture(JrwiPictures(shown, at)) else onClick()
                    },
                )
                if (full.tags.isNotEmpty()) JrwiTags(full.tags)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = inset.padding(top = MaterialTheme.spacings.small),
            ) {
                post.likeCount?.let { JrwiPill(CoreR.drawable.ic_heart, it.toString()) }
                JrwiPill(
                    icon = CoreR.drawable.ic_message_square,
                    text = (post.commentCount ?: 0).toString(),
                    onClick = onClick,
                )
                // The post in the archiver's web app, as the post's page opens it
                jrwiUrl("/items/${post.id}")?.let { url ->
                    JrwiPill(
                        icon = CoreR.drawable.ic_external_link,
                        text = stringResource(CoreR.string.jrwi_original_post),
                        onClick = { onOpen(url) },
                    )
                }
            }
            if (entry.comments.isNotEmpty()) {
                Column(modifier = Modifier.padding(top = MaterialTheme.spacings.small)) {
                    entry.comments.forEach { comment -> JrwiFeedComment(comment, onOpen) }
                    if (entry.moreComments) {
                        Text(
                            text = stringResource(CoreR.string.jrwi_more_comments),
                            style = MaterialTheme.typography.labelLarge,
                            color = JrwiColors.Accent,
                            modifier =
                                Modifier.clickable(onClick = onClick)
                                    .padding(
                                        horizontal = MaterialTheme.spacings.medium,
                                        vertical = MaterialTheme.spacings.small,
                                    ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * A feed post's media, as the web app's feed shows it: an audio or video post's picture with its
 * length and watched mark, or the post's pictures, up to four with how many more.
 */
@Composable
private fun JrwiFeedMedia(
    post: JrwiItem,
    pictures: List<String>,
    onPicture: (JrwiPictures) -> Unit,
) {
    val thumbnail = post.thumbnail
    when {
        post.audio != null || (post.video != null && thumbnail != null) ->
            JrwiThumbnail(
                item = post,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(),
            )
        pictures.isNotEmpty() -> JrwiImageGrid(paths = pictures, onPicture = onPicture)
        thumbnail != null ->
            JrwiImage(
                path = thumbnail,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
    }
}

/**
 * Up to four of a post's pictures, as the web app's feed lays them out: one whole, two or four side
 * by side, or three with the first across the top. The fourth says how many more there are. A tap
 * opens them all full screen.
 */
@Composable
private fun JrwiImageGrid(paths: List<String>, onPicture: (JrwiPictures) -> Unit) {
    if (paths.size == 1) {
        JrwiImage(
            path = paths[0],
            contentScale = ContentScale.Fit,
            modifier =
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clickable {
                    onPicture(jrwiPictures(paths, 0))
                },
        )
        return
    }
    val rows =
        if (paths.size == 3) listOf(listOf(0), listOf(1, 2))
        else listOf(listOf(0, 1), listOf(2, 3).filter { it < paths.size })
    Column(verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
        rows
            .filter { it.isNotEmpty() }
            .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(GRID_GAP)) {
                    row.forEach { index ->
                        // One across the top is twice as wide as it's tall
                        val ratio = if (row.size == 1) 2f else 1f
                        JrwiGridPicture(
                            paths = paths,
                            index = index,
                            onPicture = onPicture,
                            modifier = Modifier.weight(1f).aspectRatio(ratio),
                        )
                    }
                }
            }
    }
}

/** One picture of the grid; the last says how many more there are. */
@Composable
private fun JrwiGridPicture(
    paths: List<String>,
    index: Int,
    onPicture: (JrwiPictures) -> Unit,
    modifier: Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clickable { onPicture(jrwiPictures(paths, index)) },
    ) {
        JrwiImage(
            path = paths[index],
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val more = paths.size - MAX_GRID
        if (index == MAX_GRID - 1 && more > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = "+$more",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

private const val MAX_GRID = 4
private val GRID_GAP = 2.dp

/** The show and date of a feed post, and whether it's pinned and which version it is. */
@Composable
private fun JrwiFeedMeta(post: JrwiItem, showName: String?, modifier: Modifier = Modifier) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Text(
            text = listOfNotNull(showName, fullDate(post.date)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = JrwiColors.Muted,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        if (post.pinned) JrwiTag(stringResource(CoreR.string.jrwi_pinned))
        versionLabel(post)?.let { JrwiTag(it) }
    }
}

/** Which version of its episode a single post is, when the episode has more than one. */
@Composable
internal fun versionLabel(post: JrwiItem): String? {
    if (!post.paired) return null
    val version =
        when (post.version) {
            "video" -> CoreR.string.jrwi_video
            "audio" -> CoreR.string.jrwi_audio
            "youtube" -> CoreR.string.jrwi_youtube
            else -> return null
        }
    return stringResource(version)
}

/** A small label, as the web app's tags next to a post's date. */
@Composable
internal fun JrwiTag(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = JrwiColors.PillText,
        modifier =
            Modifier.background(JrwiColors.Pill, JrwiPillShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

/**
 * A short preview of a post's text, as the web app's feed has it, and "...Continue reading" to open
 * the rest in place, with its links.
 */
@Composable
private fun JrwiFeedText(post: JrwiItem, modifier: Modifier = Modifier) {
    val text = post.bodyText?.trim().orEmpty()
    if (text.isEmpty()) return
    var open by rememberSaveable(post.id) { mutableStateOf(false) }
    var cut by remember(post.id) { mutableStateOf(false) }
    if (open) {
        JrwiHtmlText(
            html = post.bodyHtml?.takeIf { it.isNotBlank() },
            text = text,
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = JrwiColors.BodyText,
            maxLines = PREVIEW_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow },
        )
        if (cut) {
            Text(
                text = stringResource(CoreR.string.jrwi_continue_reading),
                style = MaterialTheme.typography.labelLarge,
                color = JrwiColors.Accent,
                modifier =
                    Modifier.clickable { open = true }
                        .padding(vertical = MaterialTheme.spacings.small),
            )
        }
    }
}

private const val PREVIEW_LINES = 4

/**
 * A feed post's attachments and documents, the first few listed: pictures and PDFs open in the
 * picture viewer ([onShow]), the rest on the post's page.
 */
@Composable
private fun JrwiFeedFiles(post: JrwiItem, onClick: () -> Unit, onShow: (JrwiPostFile) -> Unit) {
    val files =
        (post.attachments.map { it.asPostFile("attachment") } +
                post.documents.map { it.asPostFile("document") })
            .distinctBy { it.url }
    if (files.isEmpty()) return
    Column {
        files.take(FEED_FILES).forEach { file ->
            JrwiLinkRow(
                icon =
                    jrwiFileIcon(
                        if (file.type == "other" && file.role == "document") "document"
                        else file.type
                    ),
                text = file.name,
                detail = file.size?.let { formatBytes(it) },
                onClick = { onShow(file) },
            )
        }
        if (files.size > FEED_FILES) {
            Text(
                text = stringResource(CoreR.string.jrwi_more_files, files.size - FEED_FILES),
                style = MaterialTheme.typography.labelLarge,
                color = JrwiColors.Accent,
                modifier =
                    Modifier.clickable(onClick = onClick)
                        .padding(
                            horizontal = MaterialTheme.spacings.medium,
                            vertical = MaterialTheme.spacings.small,
                        ),
            )
        }
    }
}

private const val FEED_FILES = 3

/** An outlined pill under a feed post, as the web app's: its likes, comments or a link. */
@Composable
private fun JrwiPill(icon: Int, text: String, onClick: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            Modifier.clip(JrwiPillShape)
                .border(1.dp, JrwiColors.Line, JrwiPillShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = JrwiColors.PillText,
            modifier = Modifier.size(16.dp),
        )
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = JrwiColors.PillText)
    }
}

/**
 * One of a feed post's first comments, as the web app's feed shows them: the name in its tier's
 * colour with its badges, Pinned, how long ago and a link to it on the site, the start of the text
 * with "Read more" to open the rest, its likes, and its replies, which open under it.
 */
@Composable
private fun JrwiFeedComment(comment: JrwiComment, onOpen: (String) -> Unit) {
    var open by rememberSaveable(comment.id) { mutableStateOf(false) }
    var cut by remember(comment.id) { mutableStateOf(false) }
    var replies by rememberSaveable(comment.id) { mutableStateOf(false) }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier =
                Modifier.fillMaxWidth()
                    .padding(
                        horizontal = MaterialTheme.spacings.medium,
                        vertical = MaterialTheme.spacings.small,
                    ),
        ) {
            JrwiCommentAvatar(comment.author, 36.dp)
            Column(modifier = Modifier.weight(1f)) {
                JrwiCommentHeader(comment, onOpen)
                if (open) {
                    JrwiHtmlText(
                        html = comment.bodyHtml?.takeIf { it.isNotBlank() },
                        text = comment.bodyText,
                        style = MaterialTheme.typography.bodyMedium,
                        gap = JRWI_COMMENT_PARAGRAPH_GAP,
                    )
                } else {
                    Text(
                        text = comment.bodyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = JrwiColors.BodyText,
                        maxLines = COMMENT_LINES,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { cut = it.hasVisualOverflow },
                    )
                    if (cut) {
                        Text(
                            text = stringResource(CoreR.string.jrwi_read_more),
                            style = MaterialTheme.typography.labelLarge,
                            color = JrwiColors.Accent,
                            modifier = Modifier.clickable { open = true }.padding(vertical = 4.dp),
                        )
                    }
                }
                // The web feed's foot: likes, and the replies, which open under the comment
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    JrwiCommentCount(
                        icon = CoreR.drawable.ic_heart,
                        text = comment.likeCount?.takeIf { it > 0 }?.toString(),
                    )
                    val count = comment.replies.size
                    if (count > 0) {
                        JrwiCommentCount(
                            icon = CoreR.drawable.ic_message_square,
                            text = count.toString(),
                            action =
                                stringResource(
                                    if (replies) CoreR.string.jrwi_hide_replies
                                    else CoreR.string.jrwi_load_replies
                                ),
                            onClick = { replies = !replies },
                        )
                    }
                }
            }
        }
        if (replies) {
            comment.replies.flattenReplies(depth = 1).forEach { (reply, depth) ->
                JrwiCommentRow(comment = reply, depth = depth, onOpen = onOpen)
            }
        }
    }
}

private const val COMMENT_LINES = 3

/** A count under a comment in the feed, with what a tap does, as the web feed's foot. */
@Composable
private fun JrwiCommentCount(
    icon: Int,
    text: String?,
    action: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier.clip(JrwiShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 4.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = JrwiColors.Muted,
            modifier = Modifier.size(14.dp),
        )
        text?.let {
            Text(text = it, style = MaterialTheme.typography.labelMedium, color = JrwiColors.Muted)
        }
        action?.let {
            Text(text = it, style = MaterialTheme.typography.labelMedium, color = JrwiColors.Accent)
        }
    }
}

/** For the JRWI pages before the archiver is set up in Settings. */
@Composable
private fun JrwiSetUpPrompt(onSetUp: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(CoreR.string.jrwi_not_set_up),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(MaterialTheme.spacings.medium))
        Button(shape = JrwiShape, onClick = onSetUp) {
            Text(stringResource(CoreR.string.jrwi_set_up))
        }
    }
}

/** JRWI mode's Shows: every show of the archive, as the Channels tab lists channels. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiShowsScreen(
    onShowClick: (String) -> Unit,
    onSetUp: () -> Unit,
    viewModel: JrwiShowsViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        val state by viewModel.state.collectAsStateWithLifecycle()
        LifecycleResumeEffect(Unit) {
            viewModel.load()
            onPauseOrDispose {}
        }
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
        JrwiScaffold(
            modifier =
                Modifier.fillMaxSize()
                    .recalculateWindowInsetsUnlessPaged()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                // As tall as Home's header, so the bar stays put between the tabs
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    TabTopBar(
                        title = stringResource(CoreR.string.jrwi_shows),
                        modifier =
                            Modifier.windowInsetsPadding(TOP_BAR_INSETS)
                                .padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                    )
                }
            },
            contentWindowInsets = TOP_BAR_INSETS,
        ) { innerPadding ->
            if (!state.configured) {
                JrwiSetUpPrompt(onSetUp, Modifier.padding(innerPadding))
                return@JrwiScaffold
            }
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = { viewModel.load(force = true) },
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
            ) {
                val showColors = rememberJrwiShowColors()
                LazyVerticalGrid(
                    // One band a row, wider in landscape
                    columns = GridCells.Fixed(1),
                    // Kept by the view model, so it's where it was left after a show's page
                    state = viewModel.showsGridState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    state.error?.let { error ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        }
                    }
                    items(state.shows, key = { show -> show.id }, contentType = { "show" }) { show
                        ->
                        JrwiShowBand(
                            show = show,
                            picture = state.showPictures[show.id],
                            colors = showColors,
                            onClick = { onShowClick(show.id) },
                        )
                    }
                }
            }
        }
    }
}

/** A titled row of cards, which scrolls apart from the main pages, as Continue watching does. */
@Composable
private fun JrwiItemRow(title: String, content: LazyListScope.() -> Unit) {
    Column {
        TaSectionTitle(title)
        val rowState = rememberLazyListState()
        LazyRow(
            state = rowState,
            userScrollEnabled = false,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = rememberSeparateRowScroll(rowState),
            content = content,
        )
    }
}

/**
 * An episode in Continue watching: its picture with how far it got and the version it was played
 * in, as the web app shows it, then its title and the minutes left.
 */
/**
 * A show's card in Up next: what comes next in it, with the version it opens on (the one played
 * last in the show) or a lock when it's above the user's tier, and under its title whether it's the
 * show's Just Rolled With It or its next episode. Its menu, on a long press, also offers to hide
 * the show until one of its episodes is played again.
 */
@Composable
private fun JrwiUpNextCard(
    entry: JrwiUpNext,
    showName: String?,
    onClick: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier,
) {
    val item = entry.item
    val hide =
        VideoMenuAction(
            CoreR.drawable.ic_eye_off,
            stringResource(CoreR.string.jrwi_up_next_hide),
            onHide,
        )
    Column(
        modifier =
            modifier
                .clip(JrwiShape)
                .jrwiClickable(item, showName, extra = listOf(hide), onClick = onClick)
    ) {
        JrwiThumbnail(item = item, modifier = Modifier.fillMaxWidth()) {
            val icon =
                when {
                    item.locked -> CoreR.drawable.ic_lock
                    entry.version == "audio" -> CoreR.drawable.ic_headphones
                    entry.version == "video" -> CoreR.drawable.ic_film
                    else -> null
                }
            if (icon != null) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription =
                        stringResource(
                            when {
                                item.locked -> CoreR.string.jrwi_locked
                                entry.version == "audio" -> CoreR.string.jrwi_audio
                                else -> CoreR.string.jrwi_video
                            }
                        ),
                    tint = JrwiColors.AccentInk,
                    modifier =
                        Modifier.align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(JrwiShape)
                            .background(JrwiColors.Accent)
                            .padding(4.dp)
                            .size(14.dp),
                )
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        Text(
            text =
                listOfNotNull(
                        if (entry.rolled) {
                            stringResource(CoreR.string.jrwi_up_next_rolled)
                        } else showName,
                        itemDetails(item),
                    )
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun JrwiContinueCard(
    entry: JrwiContinue,
    showName: String?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val item = entry.item
    val progress = entry.progress
    val audio = progress.postId != null && progress.postId == item.audio?.postId
    val length =
        progress.duration
            ?: (if (audio) item.audio?.duration else item.video?.duration)
            ?: item.duration
    Column(modifier = modifier.clip(JrwiShape).jrwiClickable(item, showName, onClick = onClick)) {
        JrwiThumbnail(item = item, marks = false, modifier = Modifier.fillMaxWidth()) {
            Icon(
                painter =
                    painterResource(
                        if (audio) CoreR.drawable.ic_headphones else CoreR.drawable.ic_film
                    ),
                contentDescription =
                    stringResource(if (audio) CoreR.string.jrwi_audio else CoreR.string.jrwi_video),
                tint = JrwiColors.AccentInk,
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(JrwiShape)
                        .background(JrwiColors.Accent)
                        .padding(4.dp)
                        .size(14.dp),
            )
            if (length != null && length > 0) {
                val played = (progress.position / length).toFloat().coerceIn(0f, 1f)
                val bar = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                Box(modifier = bar.background(Color.Black.copy(alpha = 0.4f))) {
                    Box(Modifier.fillMaxWidth(played).height(4.dp).background(JrwiColors.Accent))
                }
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        val left =
            length
                ?.takeIf { it > progress.position }
                ?.let { ceil((it - progress.position) / 60).toInt() }
        Text(
            text =
                listOfNotNull(
                        left?.let { stringResource(CoreR.string.runtime_minutes_left, it) },
                        itemDetails(item),
                    )
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A show as a band across the page in its own colour (F of the Shows mockups): its cover filling
 * the band's height at the start, a stripe of its accent, then its name in large type and how many
 * posts it has and when its newest came. The colours are picked in settings or taken from the
 * cover; a show without a cover of its own has the JRWI logo, shown whole, on the default colours.
 * [picture] stands in on archivers older than 0.6.0, which give neither of the show's own.
 */
@Composable
private fun JrwiShowBand(
    show: JrwiShow,
    picture: String?,
    colors: JrwiShowColors,
    onClick: () -> Unit,
) {
    val ownPicture = show.poster ?: show.banner
    val path = show.image ?: ownPicture ?: picture
    val shown = rememberShowPicture(show.id, path)
    // The logo is shown whole, as the web app does
    val logo = ownPicture == null && show.image != null
    rememberShowColor(path?.takeIf { !logo }, show.id, colors)
    val background by
        animateColorAsState(colors.main(show.id) ?: JrwiPurple.Card, label = "show colour")
    val highlight by
        animateColorAsState(colors.accent(show.id) ?: JrwiPurple.Accent, label = "show accent")
    // The picture in its own shape, as wide as that makes it within limits; square until it has
    // loaded once, and for the logo
    val ratio = path?.takeIf { !logo }?.let { showPictureRatios[it] }
    val pictureWidth by
        animateDpAsState(
            ratio?.let { (BAND_HEIGHT * it).coerceIn(BAND_PICTURE_MIN, BAND_PICTURE_MAX) }
                ?: BAND_HEIGHT,
            label = "show picture width",
        )
    // As tall as its text needs, never less than a band: the text sets the height, and the
    // picture and stripe fill it
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .background(background)
                // The site's pattern in the band's own colour, lined up with the next band's
                .jrwiPattern(LocalJrwiPattern.current, background)
                .clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.matchParentSize()) {
            Box(
                modifier =
                    Modifier.fillMaxHeight().width(pictureWidth).background(JrwiColors.Picture)
            ) {
                JrwiImage(
                    path = shown,
                    contentScale = if (logo) ContentScale.Fit else ContentScale.Crop,
                    modifier =
                        Modifier.fillMaxSize()
                            .then(
                                if (logo) Modifier.padding(MaterialTheme.spacings.small)
                                else Modifier
                            ),
                    onLoaded =
                        if (logo || path == null) null
                        else
                            { size ->
                                if (size.width > 0f && size.height > 0f && size.width.isFinite()) {
                                    showPictureRatios[path] = size.width / size.height
                                }
                            },
                )
            }
            Box(modifier = Modifier.fillMaxHeight().width(4.dp).background(highlight))
        }
        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = BAND_HEIGHT)
                    .padding(
                        start = pictureWidth + 4.dp + 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
        ) {
            // Nothing is cut short: a long name goes on to more lines, set closer, and the band
            // grows to hold them
            Text(
                text = show.name,
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        lineHeight = 26.sp,
                    ),
                color = Color.White,
            )
            val count =
                pluralStringResource(CoreR.plurals.jrwi_item_count, show.itemCount, show.itemCount)
            val newest =
                relativeDate(show.latest)?.let { stringResource(CoreR.string.jrwi_show_newest, it) }
            Text(
                text =
                    buildAnnotatedString {
                        // Each part kept whole (no-break spaces inside it), so when both don't
                        // fit on one line the newest post's age goes on to the next as a whole
                        withStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold)) {
                            append(count.uppercase().keptWhole())
                        }
                        if (newest != null) {
                            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.75f))) {
                                append(" · ")
                                append(newest.keptWhole())
                            }
                        }
                    },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * Finds the colour of the picture at [path] for the show [key], kept in [colors] so it's found
 * once, unless it's there already. None for a show without a picture of its own.
 */
@Composable
internal fun rememberShowColor(path: String?, key: String, colors: JrwiShowColors) {
    val context = LocalContext.current
    val url = jrwiUrl(path)
    LaunchedEffect(url, key) {
        if (url == null || colors.fromPicture[key] != null) return@LaunchedEffect
        val found =
            withContext(Dispatchers.IO) {
                try {
                    val request =
                        ImageRequest.Builder(context)
                            .data(url)
                            .size(SHOW_COLOR_SAMPLE)
                            .allowHardware(false)
                            .build()
                    (SingletonImageLoader.get(context).execute(request) as? SuccessResult)
                        ?.image
                        ?.let { averageColor(it.toBitmap()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        if (found != null) colors.fromPicture[key] = found
    }
}

// A show's band's height, and the narrowest one gets before two sit side by side
private val BAND_HEIGHT = 96.dp

/** [this] with its spaces made no-break spaces, so a line isn't broken inside it. */
private fun String.keptWhole(): String = replace(' ', '\u00A0')

// The narrowest and widest a show's picture gets in its band (a 2:3 poster is 64, 16:9 is 171)
private val BAND_PICTURE_MIN = 56.dp
private val BAND_PICTURE_MAX = 200.dp

// Each show picture's width over its height, by path, once it has loaded, so a band reused while
// scrolling is the right width at once
private val showPictureRatios = mutableStateMapOf<String, Float>()
private const val SHOW_COLOR_SAMPLE = 64

/**
 * An item's picture with its length, and whether it has a video, audio or both, each drawn yellow
 * when it's on the phone. With [marks], a check when it was watched and a bar when it was partly
 * played, as in the TubeArchivist lists. [contentScale] crops the picture to fill its 16:9 box, or
 * fits it whole inside. [overlay] draws more on the picture, such as Continue watching's marks.
 */
@Composable
private fun JrwiThumbnail(
    item: JrwiItem,
    modifier: Modifier = Modifier,
    marks: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier = modifier.aspectRatio(16f / 9f).clip(JrwiShape)) {
        JrwiItemPicture(
            item = item,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
        if (marks && item.progress?.finished == true) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_check),
                contentDescription = stringResource(CoreR.string.jrwi_watched),
                tint = JrwiColors.AccentInk,
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(JrwiShape)
                        .background(JrwiColors.Accent)
                        .padding(4.dp)
                        .size(14.dp),
            )
        }
        val played = item.playedFraction
        if (marks && played != null) {
            val bar = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
            Box(modifier = bar.background(Color.Black.copy(alpha = 0.4f))) {
                Box(Modifier.fillMaxWidth(played).height(4.dp).background(JrwiColors.Accent))
            }
        }
        overlay()
        JrwiVersionLabel(item = item, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

/** Such as "Episode 136 · 7 Nov 2026", or "Season 2, episode 1" after the first season. */
@Composable
private fun itemDetails(item: JrwiItem, otherShow: String? = null): String? {
    val episode = item.episode?.takeIf { "episodes" in item.ownTabs }
    val season = item.season ?: 1
    val number =
        when {
            episode == null -> null
            season > 1 -> stringResource(CoreR.string.jrwi_season_episode, season, episode)
            else -> stringResource(CoreR.string.jrwi_episode, episode)
        }
    val parts = listOfNotNull(otherShow, number, fullDate(item.date))
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

// A show

/**
 * A show: its picture across the top with its name, as the web app's show page has it, then a tab
 * for each kind of post it has, such as episodes and aftershows, or each season of them, and their
 * list. Scrolling a list folds the picture away into the top bar, which then shows the picture
 * small with the name, and keeps the tabs under it.
 */
@Composable
fun JrwiShowScreen(
    showId: String,
    onItemClick: (Long) -> Unit,
    navigateBack: () -> Unit,
    viewModel: JrwiShowViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        LaunchedEffect(showId) { viewModel.load(showId) }
        val show by viewModel.show.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()
        // A tab of a show with more than one season gets a page per season
        val tabs = remember(show) { show?.pages().orEmpty() }
        // Swiped between like the main tabs, with the same feel
        val pages = rememberPagerState { tabs.size }
        val swiper = rememberPageSwiper(pages)
        val shownTab =
            (swiper.target ?: pages.currentPage).coerceIn(0, tabs.lastIndex.coerceAtLeast(0))
        val collapse = remember { JrwiCollapse() }
        val context = LocalContext.current
        // A page downloaded whole, such as a season: its pop-up, and a note on what came of it
        val pageDownload by viewModel.pageDownload.collectAsStateWithLifecycle()
        val queueing by viewModel.queueing.collectAsStateWithLifecycle()
        ObserveAsEvents(viewModel.downloadResults) { result ->
            Toast.makeText(context, pageDownloadText(context, result), Toast.LENGTH_LONG).show()
        }
        pageDownload?.let { download ->
            JrwiPageDownloadDialog(
                download = download,
                onDownload = viewModel::download,
                onDismiss = viewModel::cancelDownload,
            )
        }
        val topInset = TOP_BAR_INSETS.asPaddingValues().calculateTopPadding()
        val barHeight = topInset + JRWI_SHOW_BAR_HEIGHT
        // The purple of the header, its tabs and its bar, in the show's accent's hue once that's
        // known: picked in settings, or from its picture
        val showColors = rememberJrwiShowColors()
        show?.let { shown ->
            val own = shown.poster ?: shown.banner
            rememberShowColor((shown.image ?: own)?.takeIf { own != null }, shown.id, showColors)
        }
        val headerColor by
            animateColorAsState(
                show?.let { showColors.accent(it.id) }?.let { showHeaderColor(it) }
                    ?: JrwiColors.Header,
                label = "show header colour",
            )
        // The whole page in the show's main colour, fading up into its accent behind the
        // picture, once both are known
        val pageMain = show?.let { showColors.main(it.id) }
        val pageAccent = show?.let { showColors.accent(it.id) }
        val tinted = pageMain != null && pageAccent != null
        val mainColor by
            animateColorAsState(pageMain ?: JrwiColors.Background, label = "show page colour")
        val accentColor by
            animateColorAsState(pageAccent ?: JrwiColors.Background, label = "show page accent")
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        val fadeEnd = heroHeight(topInset, screenHeight) * PAGE_FADE_END
        val fadeEndPx = with(LocalDensity.current) { fadeEnd.toPx() }
        // The page's colour where the picture ends, which the picture fades into
        val heroFade = lerp(accentColor, mainColor, pageFade(1f / PAGE_FADE_END))

        JrwiScaffold(contentWindowInsets = WindowInsets(0)) { innerPadding ->
            Box(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .then(
                            if (tinted)
                                Modifier.drawBehind {
                                        drawRect(
                                            // Eased, so it settles into the main colour
                                            // with no edge where it ends
                                            Brush.verticalGradient(
                                                *Array(PAGE_FADE_STOPS + 1) { i ->
                                                    val at = i / PAGE_FADE_STOPS.toFloat()
                                                    at to lerp(accentColor, mainColor, pageFade(at))
                                                },
                                                startY = 0f,
                                                endY = fadeEnd.toPx(),
                                            )
                                        )
                                    }
                                    // The site's pattern over it, in the page's colours
                                    .jrwiPattern(
                                        LocalJrwiPattern.current,
                                        mainColor,
                                        fadeFrom = accentColor,
                                        fadeEnd = { fadeEndPx },
                                        fadeEasing = ::pageFade,
                                    )
                            else Modifier
                        )
            ) {
                Column(modifier = Modifier.fillMaxSize().nestedScroll(collapse.connection)) {
                    show?.let { shown ->
                        JrwiShowHeader(
                            show = shown,
                            collapse = collapse,
                            topInset = topInset,
                            barHeight = barHeight,
                            // The picture fades into the page's colour, or the tabs' when they
                            // follow it
                            fadeTo =
                                when {
                                    tinted -> heroFade
                                    tabs.size > 1 -> headerColor
                                    else -> JrwiColors.Background
                                },
                            background = if (tinted) Color.Transparent else headerColor,
                        )
                    } ?: Spacer(Modifier.height(barHeight))
                    if (tabs.size > 1) {
                        JrwiShowTabs(
                            tabs = tabs,
                            selected = shownTab,
                            onSelect = { swiper.turnTo(it) },
                            color = if (tinted) Color.Transparent else headerColor,
                        )
                    }
                    when {
                        tabs.isNotEmpty() ->
                            HorizontalPager(
                                state = pages,
                                modifier = Modifier.weight(1f).fillMaxWidth().pageSwipes(swiper),
                                userScrollEnabled = false,
                                key = { page -> tabs[page].key },
                            ) { page ->
                                JrwiTabList(
                                    viewModel = viewModel,
                                    showId = showId,
                                    tab = tabs[page],
                                    onItemClick = onItemClick,
                                    queueing = queueing == tabs[page].key,
                                    onDownload = { viewModel.prepareDownload(tabs[page]) },
                                    topPadding =
                                        if (tabs.size > 1) 4.dp else MaterialTheme.spacings.medium,
                                )
                            }
                        error != null ->
                            Text(
                                text = error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        show != null ->
                            Text(
                                text = stringResource(CoreR.string.jrwi_nothing_here),
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        else ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                    }
                }
                // The shown page on the archiver's web app, which takes the same tab and season
                val shownPage = tabs.getOrNull(shownTab)
                val archiveUrl =
                    jrwiUrl(
                        buildString {
                            append("/shows/").append(Uri.encode(showId))
                            shownPage?.let { page ->
                                append("?tab=").append(Uri.encode(page.tab))
                                page.season?.let { append("&season=").append(it) }
                            }
                        }
                    )
                JrwiShowBar(
                    show = show,
                    collapse = collapse,
                    navigateBack = navigateBack,
                    archiveUrl = archiveUrl,
                    color = headerColor,
                )
            }
        }
    }
}

/**
 * How far a show page's header has folded away: [offset] goes from 0, open, to minus [range],
 * folded. Lists scrolled up fold it before they move, and once a list is back at its top, scrolling
 * on opens it again.
 */
@Stable
private class JrwiCollapse {
    var offset by mutableFloatStateOf(0f)
    var range by mutableFloatStateOf(0f)

    /** From 0, open, to 1, folded. */
    val fraction: Float
        get() = if (range > 0f) (-offset / range).coerceIn(0f, 1f) else 0f

    /** The bar's purple, which comes in over the last part of the folding. */
    val barAlpha: Float
        get() = ((fraction - BAR_FROM) / (1f - BAR_FROM)).coerceIn(0f, 1f)

    val connection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f) Offset(0f, move(available.y)) else Offset.Zero

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = if (available.y > 0f) Offset(0f, move(available.y)) else Offset.Zero
        }

    private fun move(delta: Float): Float {
        val before = offset.coerceIn(-range, 0f)
        val after = (before + delta).coerceIn(-range, 0f)
        offset = after
        return after - before
    }

    private companion object {
        const val BAR_FROM = 0.6f
    }
}

/**
 * The show's picture across the top, fading into [fadeTo], with its name and how many posts it has
 * over it. A show without a picture of its own has the JRWI logo shown whole on the bar's purple.
 * It folds away up to the bar as [collapse] says.
 */
@Composable
private fun JrwiShowHeader(
    show: JrwiShow,
    collapse: JrwiCollapse,
    topInset: Dp,
    barHeight: Dp,
    fadeTo: Color,
    /** Behind the picture, in place of the purple. */
    background: Color = JrwiColors.Header,
) {
    val ownPicture = show.poster ?: show.banner
    val picture = rememberShowPicture(show.id, show.image ?: ownPicture)
    // The logo is shown whole, as on the show tiles
    val logo = ownPicture == null
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val heroHeight = heroHeight(topInset, screenHeight)
    Column(
        modifier =
            Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                val placeable =
                    measurable.measure(
                        constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                    )
                val range = (placeable.height - barHeight.roundToPx()).coerceAtLeast(0).toFloat()
                if (collapse.range != range) collapse.range = range
                val offset = collapse.offset.coerceIn(-range, 0f).roundToInt()
                layout(placeable.width, placeable.height + offset) { placeable.place(0, offset) }
            }
    ) {
        Box(
            contentAlignment = Alignment.BottomStart,
            modifier = Modifier.fillMaxWidth().height(heroHeight).background(background),
        ) {
            if (logo) {
                // The glow behind the logo, as on the rest of the archiver's pages
                Box(
                    Modifier.matchParentSize().drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                0f to JrwiColors.LogoGlow,
                                1f to Color.Transparent,
                                center = Offset(size.width / 2, size.height * 0.4f),
                                radius = size.width * 0.6f,
                            )
                        )
                    }
                )
                JrwiImage(
                    path = picture,
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier.matchParentSize()
                            .padding(
                                top = topInset + MaterialTheme.spacings.large,
                                bottom = 96.dp,
                                start = 64.dp,
                                end = 64.dp,
                            ),
                    // On the glow, not on a dark box
                    background = Color.Transparent,
                )
            } else {
                JrwiImage(path = picture, modifier = Modifier.matchParentSize())
            }
            // Dark at the top for the back button, and into the page at the bottom, as the web
            // app's .hero
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to JrwiColors.Background.copy(alpha = if (logo) 0f else 0.55f),
                            0.24f to Color.Transparent,
                            0.42f to Color.Transparent,
                            1f to fadeTo.copy(alpha = 0.96f),
                        )
                    )
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier =
                    Modifier.padding(
                        start = MaterialTheme.spacings.medium,
                        end = MaterialTheme.spacings.medium,
                        bottom = 14.dp,
                    ),
            ) {
                Text(
                    text = show.name.uppercase(),
                    color = JrwiColors.Text,
                    style =
                        MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.Black,
                            lineHeight = 34.sp,
                            shadow =
                                Shadow(
                                    color = Color.Black.copy(alpha = 0.6f),
                                    offset = Offset(0f, 4f),
                                    blurRadius = 24f,
                                ),
                        ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val count =
                    pluralStringResource(
                        CoreR.plurals.jrwi_item_count,
                        show.itemCount,
                        show.itemCount,
                    )
                val newest =
                    fullDate(show.latest)?.let { stringResource(CoreR.string.jrwi_show_newest, it) }
                Text(
                    text = listOfNotNull(count, newest).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = JrwiColors.ChipText,
                )
            }
        }
    }
}

/**
 * A show page's pages as tabs under its picture, as they were under the bar before: on the bar's
 * purple, the shown one in white with the archiver's yellow line under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiShowTabs(
    tabs: List<JrwiShowPage>,
    selected: Int,
    onSelect: (Int) -> Unit,
    color: Color = JrwiColors.Header,
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = selected,
        edgePadding = MaterialTheme.spacings.medium,
        containerColor = color,
        contentColor = JrwiColors.Text,
        divider = {},
    ) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = index == selected,
                onClick = { onSelect(index) },
                text = { Text(pageTitle(tab), fontWeight = FontWeight.Bold) },
                selectedContentColor = JrwiColors.Text,
                unselectedContentColor = JrwiColors.Muted,
            )
        }
    }
}

/**
 * The show page's bar, over its picture: Back, and at the other end the page on the archiver's web
 * app, each on a dark square while the picture shows, and once it's folded away the bar's purple
 * with the picture small and the show's name.
 */
@Composable
private fun JrwiShowBar(
    show: JrwiShow?,
    collapse: JrwiCollapse,
    navigateBack: () -> Unit,
    archiveUrl: String?,
    color: Color = JrwiColors.Header,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier =
            Modifier.fillMaxWidth()
                .drawBehind { drawRect(color.copy(alpha = collapse.barAlpha)) }
                .windowInsetsPadding(TOP_BAR_INSETS)
                .height(JRWI_SHOW_BAR_HEIGHT)
                .padding(horizontal = MaterialTheme.spacings.small),
    ) {
        JrwiShowBarButton(
            icon = CoreR.drawable.ic_arrow_left,
            contentDescription = null,
            collapse = collapse,
            onClick = navigateBack,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).graphicsLayer { alpha = collapse.barAlpha },
        ) {
            if (show != null) {
                val ownPicture = show.poster ?: show.banner
                JrwiImage(
                    path = rememberShowPicture(show.id, show.image ?: ownPicture),
                    contentScale = if (ownPicture == null) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.size(32.dp).clip(JrwiShape),
                )
                Text(
                    text = show.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = JrwiColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (archiveUrl != null) {
            JrwiShowBarButton(
                icon = CoreR.drawable.ic_external_link,
                contentDescription = stringResource(CoreR.string.jrwi_open_in_archiver),
                collapse = collapse,
                onClick = { openUrl(context, archiveUrl) },
            )
        }
    }
}

/** A button in the show page's bar, on a dark square while the picture shows. */
@Composable
private fun JrwiShowBarButton(
    @DrawableRes icon: Int,
    contentDescription: String?,
    collapse: JrwiCollapse,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(44.dp)
                .clip(JrwiShape)
                .drawBehind {
                    drawRect(JrwiColors.Background.copy(alpha = 0.55f * (1f - collapse.barAlpha)))
                }
                .clickable(onClick = onClick),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = JrwiColors.Text,
        )
    }
}

// The show page's bar, under the status bar, and its picture's height under that
private val JRWI_SHOW_BAR_HEIGHT = 64.dp
private val JRWI_HERO_HEIGHT = 300.dp

// How far down a show's page its accent has faded into its main colour, in hero heights
private const val PAGE_FADE_END = 1.8f
private const val PAGE_FADE_STOPS = 16

/**
 * How far a show's page has faded from its accent to its main colour, [at] of the way down the
 * fade: smoothly in and out, so neither end shows as a line.
 */
private fun pageFade(at: Float): Float {
    val t = at.coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

/** A show page's picture's height: its own plus the status bar's, at most half the screen. */
private fun heroHeight(topInset: Dp, screenHeight: Dp): Dp =
    (JRWI_HERO_HEIGHT + topInset).coerceAtMost(screenHeight * 0.5f)

/**
 * A page's name: its tab's, or for one season "Season 2: Empty Graves" and "Just Rolled With It:
 * Season 2", as on the archiver's web app.
 */
@Composable
private fun pageTitle(page: JrwiShowPage): String {
    val season = page.season ?: return page.tabName
    val name = page.seasonName?.takeIf { it.isNotBlank() }
    return when {
        page.tab != "episodes" -> stringResource(CoreR.string.jrwi_tab_season, page.tabName, season)
        name != null -> stringResource(CoreR.string.jrwi_season_named, season, name)
        else -> stringResource(CoreR.string.jrwi_season, season)
    }
}

@Composable
private fun JrwiTabList(
    viewModel: JrwiShowViewModel,
    showId: String,
    tab: JrwiShowPage,
    onItemClick: (Long) -> Unit,
    /** Its episodes are being read or queued to download. */
    queueing: Boolean,
    /** Downloads every episode of the page, after the pop-up. */
    onDownload: () -> Unit,
    topPadding: Dp,
) {
    val flow = remember(tab) { viewModel.items(tab) }
    val list by flow.collectAsStateWithLifecycle()
    val showNames by viewModel.showNames.collectAsStateWithLifecycle()
    LaunchedEffect(tab) { if (list.page == 0) viewModel.loadMore(tab) }
    val downloadLabel = pageDownloadLabel(tab)
    LazyColumn(
        contentPadding =
            PaddingValues(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.medium,
                top = topPadding,
                bottom = MaterialTheme.spacings.medium,
            ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = Modifier.fillMaxSize(),
    ) {
        downloadLabel?.let { label ->
            item(key = "download") {
                JrwiPageDownloadButton(label = label, busy = queueing, onClick = onDownload)
            }
        }
        items(list.items, key = { it.id }, contentType = { "item" }) { item ->
            JrwiItemRow(
                item = item,
                // Posts the site's tags place here from another show say which show they're from
                otherShow = showNames[item.show]?.takeIf { item.show != showId },
                onClick = { onItemClick(item.id) },
                showName = showNames[item.show],
            )
        }
        list.error?.let { error ->
            item { Text(text = error, color = MaterialTheme.colorScheme.error) }
        }
        if (list.hasMore && list.error == null) {
            item {
                // Shown at the end of the list, which loads the next page
                LaunchedEffect(list.items.size) { viewModel.loadMore(tab) }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (list.items.isEmpty() && list.error == null) {
            item { Text(stringResource(CoreR.string.jrwi_nothing_here)) }
        }
    }
}

/**
 * What a page's download button says: "Download season" on a season's page, "Download show" on the
 * episodes of a show with one season, and "Download all" on its Just Rolled With It. Other pages,
 * such as the extras, have none.
 */
@Composable
private fun pageDownloadLabel(page: JrwiShowPage): String? =
    when {
        page.tab != "episodes" && page.tab != "aftershow" -> null
        page.season != null -> stringResource(CoreR.string.jrwi_download_season)
        page.tab == "episodes" -> stringResource(CoreR.string.jrwi_download_show)
        else -> stringResource(CoreR.string.jrwi_download_all)
    }

/**
 * Puts the page's episodes in the download queue, after its pop-up. Their progress shows in a
 * notification, which needs asking for on Android 13 and newer; the downloads start either way.
 */
@Composable
private fun JrwiPageDownloadButton(label: String, busy: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val notificationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    OutlinedButton(
        shape = JrwiShape,
        border = JrwiGhostBorder,
        colors = jrwiGhostButtonColors(),
        enabled = !busy,
        onClick = {
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            onClick()
        },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(CoreR.drawable.ic_download),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Text(label)
    }
}

/**
 * The pop-up for downloading a page whole: the audio or the archived videos, when the page has
 * both, then with or without the posts' files, as an episode's own download asks. Videos go to the
 * storage picked when the phone has more than one.
 */
@Composable
private fun JrwiPageDownloadDialog(
    download: JrwiPageDownload,
    onDownload: (video: Boolean, withFiles: Boolean, storageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val both = download.audioCount > 0 && download.videoCount > 0
    var video by remember(download) { mutableStateOf(download.audioCount == 0) }
    // The files choice, waiting for the storage to be picked
    var storageFor by remember(download) { mutableStateOf<Boolean?>(null) }
    val waiting = storageFor
    if (waiting != null) {
        val locations = remember {
            context.getExternalFilesDirs(null).map { dir ->
                val where =
                    context.getString(
                        if (Environment.isExternalStorageRemovable(dir)) CoreR.string.external
                        else CoreR.string.internal
                    )
                context.getString(
                    CoreR.string.storage_name,
                    where,
                    StatFs(dir.path).availableBytes / 1_000_000,
                )
            }
        }
        StorageSelectionDialog(
            storageLocations = locations,
            onSelect = { index -> onDownload(true, waiting, index) },
            onDismiss = onDismiss,
        )
        return
    }
    val choose: (Boolean) -> Unit = { withFiles ->
        if (video && context.getExternalFilesDirs(null).size > 1) storageFor = withFiles
        else onDownload(video, withFiles, 0)
    }
    // Every episode comes, those without the version picked in their other one
    val count = download.items.size
    val other = count - (if (video) download.videoCount else download.audioCount)
    AlertDialog(
        title = {
            Text(pluralStringResource(CoreR.plurals.jrwi_download_page_title, count, count))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium)) {
                if (both) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)
                    ) {
                        listOf(false, true).forEach { isVideo ->
                            val number = if (isVideo) download.videoCount else download.audioCount
                            val name =
                                stringResource(
                                    if (isVideo) CoreR.string.jrwi_video
                                    else CoreR.string.jrwi_audio
                                )
                            FilterChip(
                                selected = video == isVideo,
                                onClick = { video = isVideo },
                                label = {
                                    Text(
                                        stringResource(
                                            CoreR.string.jrwi_version_count,
                                            name,
                                            number,
                                        )
                                    )
                                },
                                shape = JrwiPillShape,
                            )
                        }
                    }
                }
                if (other > 0) {
                    Text(
                        pluralStringResource(
                            if (video) CoreR.plurals.jrwi_download_page_as_audio
                            else CoreR.plurals.jrwi_download_page_as_video,
                            other,
                            other,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(stringResource(CoreR.string.jrwi_download_page_files_text))
            }
        },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { choose(true) }) {
                Text(stringResource(CoreR.string.jrwi_download_with_files))
            }
        },
        dismissButton = {
            TextButton(onClick = { choose(false) }) {
                Text(stringResource(CoreR.string.jrwi_download_without_files))
            }
        },
    )
}

/** What came of downloading a page whole, as a short note. */
private fun pageDownloadText(context: Context, result: JrwiPageDownloadResult): String {
    val resources = context.resources
    return when (result) {
        is JrwiPageDownloadResult.Added ->
            listOfNotNull(
                    result.added
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_added,
                                it,
                                it,
                            )
                        },
                    result.missing
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_missing,
                                it,
                                it,
                            )
                        },
                )
                .joinToString(" ")
        JrwiPageDownloadResult.AllThere ->
            context.getString(CoreR.string.jrwi_download_page_all_there)
        JrwiPageDownloadResult.NothingToDownload ->
            context.getString(CoreR.string.jrwi_download_page_nothing)
        is JrwiPageDownloadResult.Failed ->
            listOfNotNull(
                    result.added
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_added,
                                it,
                                it,
                            )
                        },
                    result.error.asString(resources),
                )
                .joinToString(" ")
    }
}

/**
 * An item with its picture at the side, as in a show's list. [label] goes under its details, such
 * as which version of its episode a post is.
 */
@Composable
internal fun JrwiItemRow(
    item: JrwiItem,
    onClick: () -> Unit,
    otherShow: String? = null,
    label: String? = null,
    /** The show it's from, for its menu, when [otherShow] doesn't say it. */
    showName: String? = otherShow,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .clip(JrwiShape)
                .jrwiClickable(item, showName, onClick = onClick),
    ) {
        JrwiThumbnail(item = item, modifier = Modifier.width(160.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            itemDetails(item, otherShow)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            label?.let { Box(Modifier.padding(top = 4.dp)) { JrwiTag(it) } }
            if (item.locked) {
                Text(
                    text = stringResource(CoreR.string.jrwi_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// One item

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
                    navigationIcon = {
                        IconButton(onClick = navigateBack) {
                            Icon(
                                painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = null,
                            )
                        }
                    },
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
                    windowInsets = TOP_BAR_INSETS,
                    colors = jrwiTopBarColors(),
                )
            },
            contentWindowInsets = TOP_BAR_INSETS,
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
            val flatComments = remember(comments.items) { comments.items.flattenReplies() }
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
                            onDownloadAudio = viewModel::downloadAudio,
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
                }
                if (state.offline) {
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
                    JrwiImage(
                        path = image.url,
                        contentScale = ContentScale.Fit,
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
private fun JrwiSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.medium,
                top = MaterialTheme.spacings.large,
                bottom = MaterialTheme.spacings.small,
            ),
    )
}

@Composable
private fun JrwiLinkRow(icon: Int, text: String, detail: String?, onClick: () -> Unit) {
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

private data class FlatComment(val comment: JrwiComment, val depth: Int)

/** The comments with their replies under each, as deep as they go. */
private fun List<JrwiComment>.flattenReplies(depth: Int = 0): List<FlatComment> = flatMap {
    listOf(FlatComment(it, depth)) + it.replies.flattenReplies(depth + 1)
}

/** A post's tags under its description, as the web app shows them. */
@Composable
private fun JrwiTags(tags: List<String>) {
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

/**
 * A comment as the site shows it: the name in its tier's colour, its badges, Pinned, how long ago,
 * and a link to it on the site.
 */
@Composable
private fun JrwiCommentRow(comment: JrwiComment, depth: Int, onOpen: (String) -> Unit) {
    val author = comment.author
    val avatarSize = if (depth == 0) 36.dp else 28.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    start = MaterialTheme.spacings.medium + (depth.coerceAtMost(3) * 24).dp,
                    end = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.small,
                    bottom = MaterialTheme.spacings.small,
                ),
    ) {
        JrwiCommentAvatar(author, avatarSize)
        Column(modifier = Modifier.weight(1f)) {
            JrwiCommentHeader(comment, onOpen)
            JrwiHtmlText(
                html = comment.bodyHtml?.takeIf { it.isNotBlank() },
                text = comment.bodyText,
                style = MaterialTheme.typography.bodyMedium,
                gap = JRWI_COMMENT_PARAGRAPH_GAP,
            )
            comment.likeCount
                ?.takeIf { it > 0 }
                ?.let { likes ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.ic_heart),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = likes.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
        }
    }
}

/** A commenter's picture, or the name's first letter, as the site shows members without one. */
@Composable
internal fun JrwiCommentAvatar(author: JrwiAuthor, size: Dp) {
    if (author.avatar != null) {
        JrwiImage(path = author.avatar, modifier = Modifier.size(size).clip(CircleShape))
        return
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).clip(CircleShape).background(JrwiColors.LineSoft),
    ) {
        Text(
            text = author.name.take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = JrwiColors.Text,
        )
    }
}

/**
 * Who wrote a comment, as the site shows it: the name in its tier's colour, the badges (tier,
 * months as a member, Verified), Pinned, how long ago, and a link to it on the site.
 */
@Composable
private fun JrwiCommentHeader(comment: JrwiComment, onOpen: (String) -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        JrwiAuthorName(
            author = comment.author,
            pinned = comment.pinned,
            modifier = Modifier.weight(1f),
        )
        JrwiCommentAge(comment, Modifier.padding(start = MaterialTheme.spacings.small))
        comment.link?.let { link ->
            Icon(
                painter = painterResource(CoreR.drawable.ic_external_link),
                contentDescription = stringResource(CoreR.string.jrwi_open_comment),
                tint = JrwiColors.Muted,
                modifier =
                    Modifier.padding(start = MaterialTheme.spacings.small).size(16.dp).clickable {
                        onOpen(link)
                    },
            )
        }
    }
}

/**
 * How long ago a comment was posted, as the web app shows it: worked out from its `date` ("today",
 * "4d", "2w", "5mo", "1y"), or else the site's own text. A long press shows the date, and what the
 * site showed, as the web app's tooltip does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiCommentAge(comment: JrwiComment, modifier: Modifier = Modifier) {
    val siteText = comment.dateText?.takeIf { it.isNotBlank() }?.let(::shownOnce)
    val age = commentAge(comment.date) ?: siteText ?: fullDate(comment.date) ?: return
    val date = fullDate(comment.date)
    val details =
        when {
            date != null && siteText != null ->
                stringResource(CoreR.string.jrwi_comment_date_site, date, siteText)
            else -> date
        }
    val text =
        @Composable {
            Text(
                text = age,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier,
            )
        }
    if (details == null) {
        text()
        return
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(details) } },
        state = rememberTooltipState(),
        content = text,
    )
}

/**
 * How long ago [iso] was, in whole days as the web app counts them (by the day in UTC, as the
 * archive gives its dates): "today", then days, weeks, months of 30 days and years. Null without a
 * date.
 */
@Composable
private fun commentAge(iso: String?): String? {
    val day =
        try {
            iso?.let {
                OffsetDateTime.parse(it).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate()
            }
        } catch (_: Exception) {
            null
        } ?: return null
    val days = ChronoUnit.DAYS.between(day, LocalDate.now(ZoneOffset.UTC))
    return when {
        days < 1 -> stringResource(CoreR.string.jrwi_age_today)
        days < 7 -> stringResource(CoreR.string.jrwi_age_days, days)
        days < 30 -> stringResource(CoreR.string.jrwi_age_weeks, days / 7)
        days < 365 -> stringResource(CoreR.string.jrwi_age_months, days / 30)
        else -> stringResource(CoreR.string.jrwi_age_years, days / 365)
    }
}

/** A member's name in their tier's colour, with their badges and, for a comment, Pinned. */
@Composable
internal fun JrwiAuthorName(
    author: JrwiAuthor,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Text(
            text = author.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = cssColor(author.color) ?: JrwiColors.Text,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        author.badges.forEach { badge ->
            JrwiBadgeLabel(badge, Modifier.align(Alignment.CenterVertically))
        }
        if (pinned) {
            Text(
                text = stringResource(CoreR.string.jrwi_pinned),
                style = MaterialTheme.typography.labelSmall,
                color = JrwiColors.PillText,
                modifier =
                    Modifier.align(Alignment.CenterVertically)
                        .background(JrwiColors.Pill, JrwiLabelShape)
                        .padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * A badge next to a commenter's name, as the site shows it: the tier as its picture alone, others
 * outlined with their picture or emoji and their text.
 */
@Composable
private fun JrwiBadgeLabel(badge: JrwiBadge, modifier: Modifier = Modifier) {
    val image = badge.image
    val icon = badge.icon
    if (image != null && icon == null) {
        JrwiBadgeImage(image, badge.name, modifier.height(16.dp))
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            modifier
                .border(1.dp, JrwiColors.Line, JrwiLabelShape)
                .padding(horizontal = 8.dp, vertical = 1.dp),
    ) {
        when {
            image != null -> JrwiBadgeImage(image, null, Modifier.height(14.dp))
            icon != null -> Text(icon, style = MaterialTheme.typography.labelSmall)
        }
        badge.name?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = JrwiColors.BodyText,
            )
        }
    }
}

/** A badge's picture, as wide as it is for its height. */
@Composable
private fun JrwiBadgeImage(path: String, description: String?, modifier: Modifier) {
    AsyncImage(
        model = jrwiUrl(path),
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

// Labels and tags, as the web app's badges and chips
private val JrwiLabelShape = RoundedCornerShape(6.dp)

/** A CSS colour as the site writes it, such as "rgb(247, 221, 210)" or "#f7ddd2"; else null. */
private fun cssColor(value: String?): Color? {
    val text = value?.trim()?.lowercase() ?: return null
    RGB_REGEX.matchEntire(text)?.let { match ->
        val channels = (1..3).map { match.groupValues[it].toFloatOrNull() ?: return null }
        val alpha = match.groupValues[4].toFloatOrNull() ?: 1f
        return Color(
            red = (channels[0] / 255f).coerceIn(0f, 1f),
            green = (channels[1] / 255f).coerceIn(0f, 1f),
            blue = (channels[2] / 255f).coerceIn(0f, 1f),
            alpha = alpha.coerceIn(0f, 1f),
        )
    }
    if (!text.startsWith("#")) return null
    val hex = text.removePrefix("#")
    val full = if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex
    val rgb = full.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or rgb)
}

private val RGB_REGEX =
    Regex("""rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*(?:,\s*([\d.]+)\s*)?\)""")

// The archiver

/**
 * The server side of JRWI Home: the archive's numbers, as TubeArchivist's stats on its Home's
 * server side. What the archiver is doing, its controls and the posts it couldn't fully save are on
 * the server side of JRWI's Downloads. While it's shown, the status is read every few seconds
 * during a check, and once a minute otherwise, for the numbers to follow it. The numbers are loaded
 * once while the app runs, and again on a pull or once a check has finished.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JrwiServerContent(
    onShowClick: (String) -> Unit,
    onItemClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: JrwiServerViewModel = hiltViewModel(),
    statsViewModel: JrwiStatsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats by statsViewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    FollowArchiver(viewModel, details = false, onShown = statsViewModel::onShown)
    // The numbers again once a check has finished
    LaunchedEffect(state.status?.running, state.status?.lastCheckFinished) {
        state.status?.let { statsViewModel.onStatus(it.running, it.lastCheckFinished) }
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, jrwiMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    PullToRefreshBox(
        isRefreshing = stats.loading && stats.stats != null,
        onRefresh = {
            statsViewModel.refresh()
            scope.launch { viewModel.refresh(force = true) }
        },
        modifier = modifier,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
            contentPadding = PaddingValues(MaterialTheme.spacings.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxSize(),
        ) {
            state.error?.let { error ->
                jrwiWideItem("error") {
                    Text(text = error, color = MaterialTheme.colorScheme.error)
                }
            }
            jrwiWideItem("hero") { JrwiStatsHero(stats = stats.stats, status = state.status) }
            val numbers = stats.stats
            when {
                numbers != null ->
                    jrwiStatsCards(
                        stats = numbers,
                        status = state.status,
                        onShowClick = onShowClick,
                        onItemClick = onItemClick,
                    )
                stats.error != null ->
                    jrwiWideItem("stats_error") {
                        Column {
                            Text(
                                text = stats.error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { statsViewModel.refresh() }) {
                                Text(stringResource(CoreR.string.retry))
                            }
                        }
                    }
                else ->
                    jrwiWideItem("stats_loading") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
            }
        }
    }
}

/**
 * Follows the archiver's status while a page shows it: from its stream where it has one (v0.34),
 * and otherwise by asking every few seconds while a check or work in the background runs, to follow
 * it, and once a minute while the archiver waits, to see a check start. A check started from the
 * page is followed from then on. [onShown] runs each time the page shows. With [details], the
 * page's problems, events and podcast feed too, once a check has finished.
 */
@Composable
internal fun FollowArchiver(
    viewModel: JrwiServerViewModel,
    details: Boolean,
    onShown: () -> Unit = {},
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(lifecycle, viewModel, details) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            shown()
            // The archiver's stream while it has one, which says when anything changes; this
            // returns without it, or once it's been lost a while, to ask as before
            viewModel.followStream(details)
            viewModel.refresh(details = details)
            // Every few seconds too while the archiver times transcripts, which reports how far
            // it has got every few seconds
            viewModel.state
                .map { it.status?.running == true || it.status?.background != null }
                .distinctUntilChanged()
                .collectLatest { running ->
                    while (true) {
                        delay(if (running) SERVER_REFRESH_MILLIS else SERVER_IDLE_REFRESH_MILLIS)
                        viewModel.refresh(details = details)
                    }
                }
        }
    }
}

/**
 * What the archiver is doing, laid out as the cards around it: whether it's checking or waiting,
 * the check under way and the work in the background each in a tile of its own, with bars for how
 * far they've got and for the post being worked on, and the checks' times as the stats cards'
 * lines. [lastRun] is the last finished check from the archive's stats, for what it saved.
 */
@Composable
internal fun JrwiStatusCard(
    status: JrwiStatus,
    lastRun: JrwiCheckRun? = null,
    /** The archiver's admin page, at the card's top right. */
    linkUrl: String? = null,
) {
    JrwiStatsCard(
        title = stringResource(CoreR.string.jrwi_stats_status),
        action = linkUrl?.let { url -> { JrwiCardLinkButton(url) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            JrwiStatePill(running = status.running)
            if (status.running) {
                val progress = status.progress
                val total = progress?.total ?: 0
                val done = progress?.done ?: 0
                JrwiWorkTile(
                    title = status.phase?.takeIf { it.isNotBlank() },
                    count = workCount(progress?.unit, done, total),
                    // With the file that's downloading now as part of the one being worked on
                    overall =
                        if (total > 0) (done + (progress?.current ?: 0.0)).toFloat() / total
                        else null,
                    detail = status.detail,
                    current = progress?.current,
                )
            }
            // Work in the background, such as timing transcripts (v0.23): not a check, and since
            // the archiver's 0.13.0 alongside one, under it, as the admin page has it
            status.background?.let { background ->
                val progress = background.progress
                val total = progress?.total ?: 0
                val done = progress?.done ?: 0
                JrwiWorkTile(
                    title = background.phase?.takeIf { it.isNotBlank() },
                    count = workCount(progress?.unit, done, total),
                    overall = if (total > 0) done.toFloat() / total else null,
                    detail = background.detail,
                    current = progress?.current,
                )
            }
            if (status.loginOk == false) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_alert_circle),
                        contentDescription = null,
                        tint = JrwiColors.Bad,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(CoreR.string.jrwi_login_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = JrwiColors.Bad,
                    )
                }
            }
            HorizontalDivider(color = JrwiPurple.Line, modifier = Modifier.padding(top = 4.dp))
            JrwiCheckTimes(status, lastRun)
        }
    }
}

/** Checking, with the site's green dot, or waiting for the next check, as a pill. */
@Composable
private fun JrwiStatePill(running: Boolean) {
    Surface(shape = JrwiPillShape, color = JrwiPurple.Input, contentColor = JrwiColors.Text) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Box(
                Modifier.size(8.dp)
                    .clip(CircleShape)
                    .background(if (running) JrwiColors.Ok else JrwiPurple.Muted)
            )
            Text(
                text =
                    stringResource(
                        if (running) CoreR.string.jrwi_status_checking
                        else CoreR.string.jrwi_status_idle
                    ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** "Post 3 of 12", as the web app counts, for the one being worked on. */
@Composable
private fun workCount(unit: String?, done: Int, total: Int): String? {
    if (total <= 0) return null
    val number = (done + 1).coerceAtMost(total)
    return when (unit) {
        "post" -> stringResource(CoreR.string.jrwi_count_post, number, total)
        "episode" -> stringResource(CoreR.string.jrwi_count_episode, number, total)
        "page" -> stringResource(CoreR.string.jrwi_count_page, number, total)
        else -> stringResource(CoreR.string.jrwi_count, number, total)
    }
}

/**
 * Work under way, in a tile of its own: what it is and which of how many, a bar for how far it has
 * got ([overall], or moving when it can't say), then the post it's on, what it's doing to it, and a
 * thin bar for how far that has got, from [current] or the percentage in the archiver's [detail].
 */
@Composable
private fun JrwiWorkTile(
    title: String?,
    count: String?,
    overall: Float?,
    detail: String?,
    current: Double?,
) {
    Surface(
        shape = JrwiShape,
        color = JrwiPurple.Sheet,
        contentColor = JrwiColors.Text,
        border = BorderStroke(1.dp, JrwiPurple.Line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(MaterialTheme.spacings.medium),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                count?.let {
                    Spacer(Modifier.width(MaterialTheme.spacings.small))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = JrwiPurple.Muted,
                    )
                }
            }
            if (overall != null) {
                JrwiStatsBar(fraction = overall)
            } else {
                LinearProgressIndicator(
                    color = JrwiPurple.Accent,
                    trackColor = JrwiPurple.Input,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(JrwiPillShape),
                )
            }
            val parts = remember(detail) { detail?.let { workDetail(it) } }
            if (parts != null) {
                parts.subject?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = parts.action,
                        style = MaterialTheme.typography.bodySmall,
                        color = JrwiPurple.Muted,
                        modifier = Modifier.weight(1f),
                    )
                    parts.size?.let {
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = JrwiPurple.Muted,
                        )
                    }
                }
                (current?.toFloat() ?: parts.fraction)?.let {
                    JrwiStatsBar(fraction = it, height = 4.dp)
                }
            }
        }
    }
}

/**
 * The archiver's detail taken apart: the post it's on ([subject]), what it's doing to it
 * ([action]), and how far that has got as a [fraction] with the [size] it's out of, from "Through
 * the Fire | Riptide #136 · downloading the video, 42% of ~4.1 GB". Its wording can change between
 * versions, so what doesn't fit stays as it is in [action].
 */
private data class WorkDetail(
    val subject: String?,
    val action: String,
    val fraction: Float?,
    val size: String?,
)

private fun workDetail(detail: String): WorkDetail? {
    val text = detail.trim().takeIf { it.isNotEmpty() } ?: return null
    val split = text.indexOf(" · ")
    val subject = if (split > 0) text.substring(0, split).trim() else null
    val rest = if (split > 0) text.substring(split + 3).trim() else text
    val match = PERCENT_AT_END.find(rest)
    val percent = match?.groupValues?.get(2)?.replace(',', '.')?.toFloatOrNull()
    val action =
        (if (match != null && percent != null) match.groupValues[1] else rest)
            .trim()
            .trimEnd(',', ':')
            .replaceFirstChar { it.uppercase() }
    return WorkDetail(
        subject = subject,
        action = action,
        fraction = percent?.let { it / 100f },
        size = match?.groupValues?.get(3)?.takeIf { it.isNotBlank() && percent != null },
    )
}

// "downloading the video, 42% of ~4.1 GB" or "hearing, 42%"
private val PERCENT_AT_END = Regex("""^(.*?)[,:]?\s*(\d{1,3}(?:[.,]\d+)?)\s?%(?:\s+of\s+(.+))?$""")

/**
 * When the running check started, when the last one ran, how long it took, how it went and what it
 * saved, and when the next one is, as the stats cards' lines: what it is on the left with how long
 * ago or how soon under it, and the time of day on the right, the phone's way, kept up to date
 * while shown.
 */
@Composable
private fun JrwiCheckTimes(status: JrwiStatus, lastRun: JrwiCheckRun?) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Only while the page is on screen, and up to date as soon as it's back
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(CLOCK_TICK_MILLIS)
            }
        }
    }
    Column {
        val started = epochMillis(status.lastCheckStarted)
        if (status.running && started != null) {
            JrwiTimeLine(
                label = stringResource(CoreR.string.jrwi_check_started_at),
                time = clockTime(context, started, now),
                detail = relativeTime(context, started, now),
            )
        }
        // The last check that finished: while one runs, the status's start is the running one's
        val run = lastRun?.takeIf { it.finished != null }
        val lastStart = if (status.running) epochMillis(run?.started) else started
        val lastEnd =
            if (status.running) epochMillis(run?.finished)
            else epochMillis(status.lastCheckFinished)
        if (lastEnd != null) {
            val took =
                lastStart?.takeIf { it <= lastEnd }?.let { durationText(context, lastEnd - it) }
            // The stats' run, when it's this one
            val sameRun = run?.takeIf {
                epochMillis(it.finished)?.let { end -> abs(end - lastEnd) < SAME_RUN_MILLIS } ==
                    true
            }
            val result = if (status.running) run?.result else status.lastResult ?: run?.result
            val message =
                (if (status.running) run?.message else status.message)?.takeIf { it.isNotBlank() }
            val outcome =
                listOfNotNull(
                    result?.let { checkResultText(context, it) },
                    sameRun?.let {
                        context.resources.getQuantityString(
                            CoreR.plurals.jrwi_check_new_posts,
                            it.newItems,
                            it.newItems,
                        )
                    },
                    sameRun?.let {
                        context.resources.getQuantityString(
                            CoreR.plurals.jrwi_check_saved,
                            it.archived,
                            it.archived,
                        )
                    },
                    message,
                )
            JrwiTimeLine(
                label = stringResource(CoreR.string.jrwi_check_last),
                time = clockTime(context, lastEnd, now),
                detail =
                    listOfNotNull(
                            relativeTime(context, lastEnd, now),
                            took?.let { stringResource(CoreR.string.jrwi_check_took, it) },
                        )
                        .joinToString(" · "),
                outcome = outcome.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                failed = result in FAILED_RESULTS,
            )
        }
        val next = epochMillis(status.nextCheck)
        JrwiTimeLine(
            label = stringResource(CoreR.string.jrwi_check_next),
            time = next?.let { clockTime(context, it, now) },
            detail =
                if (next != null) relativeTime(context, next, now)
                else stringResource(CoreR.string.jrwi_next_check_manual),
        )
    }
}

/**
 * One of the checks' times, as the stats cards' lines: what it is with how long ago or how soon
 * under it, the time of day on the right, and how it went on a line of its own, in red when it
 * [failed].
 */
@Composable
private fun JrwiTimeLine(
    label: String,
    time: String?,
    detail: String,
    outcome: String? = null,
    failed: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            outcome?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (failed) JrwiColors.Bad else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        time?.let {
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(
                text = it,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// The checks that didn't go as they should
private val FAILED_RESULTS = setOf("login_failed", "blocked", "error")

private fun epochMillis(iso: String?): Long? =
    try {
        iso?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    } catch (_: Exception) {
        null
    }

/** The time of day, the phone's way (24 hours or not), with the day too when it's not today. */
private fun clockTime(context: Context, millis: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val flags =
        if (day == today) DateUtils.FORMAT_SHOW_TIME
        else
            DateUtils.FORMAT_SHOW_TIME or
                DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_WEEKDAY or
                DateUtils.FORMAT_ABBREV_WEEKDAY or
                DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(context, millis, flags)
}

/** "in 3 hours", "24 minutes ago", or for under a minute either way, now. */
private fun relativeTime(context: Context, millis: Long, now: Long): String =
    when {
        abs(millis - now) < DateUtils.MINUTE_IN_MILLIS ->
            context.getString(
                if (millis >= now) CoreR.string.jrwi_any_moment else CoreR.string.jrwi_just_now
            )
        else ->
            DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS)
                .toString()
                .replaceFirstChar { it.lowercase() }
    }

/** How long a check took: "1 h 5 min", "4 min 12 s" or "12 s". */
private fun durationText(context: Context, millis: Long): String {
    val seconds = millis / 1000
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours > 0 -> context.getString(CoreR.string.jrwi_duration_h_min, hours, minutes)
        minutes > 0 -> context.getString(CoreR.string.jrwi_duration_min_s, minutes, seconds % 60)
        else -> context.getString(CoreR.string.jrwi_duration_s, seconds)
    }
}

/** How a check ended, in words: ok, login_failed, blocked, error or stopped. */
private fun checkResultText(context: Context, result: String): String =
    when (result) {
        "ok" -> context.getString(CoreR.string.jrwi_result_ok)
        "login_failed" -> context.getString(CoreR.string.jrwi_result_login_failed)
        "blocked" -> context.getString(CoreR.string.jrwi_result_blocked)
        "error" -> context.getString(CoreR.string.jrwi_result_error)
        "stopped" -> context.getString(CoreR.string.jrwi_result_stopped)
        "running" -> context.getString(CoreR.string.jrwi_result_running)
        else -> result.replace('_', ' ')
    }

// How often the times' "ago" and "in" move on while shown
private const val CLOCK_TICK_MILLIS = 30_000L

// The stats' run and the status's last check are the same one when they ended this close together
private const val SAME_RUN_MILLIS = 5_000L

/** The posts the archiver couldn't fully save, and why; a post's title opens it. */
@Composable
internal fun JrwiProblemsCard(problems: List<JrwiProblem>, onItemClick: (Long) -> Unit) {
    JrwiStatsCard(title = stringResource(CoreR.string.jrwi_problems)) {
        if (problems.isEmpty()) {
            Text(
                text = stringResource(CoreR.string.jrwi_no_problems),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        problems.forEachIndexed { index, problem ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(vertical = MaterialTheme.spacings.small),
                )
            }
            Text(
                text = problem.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onItemClick(problem.postId) },
            )
            problem.problems.forEach {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal const val SERVER_REFRESH_MILLIS = 5_000L
internal const val SERVER_IDLE_REFRESH_MILLIS = 60_000L

// Settings

/** The archiver's address and API token. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiSettingsScreen(
    navigateBack: () -> Unit,
    viewModel: JrwiSettingsViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        val context = LocalContext.current
        val state by viewModel.state.collectAsStateWithLifecycle()
        var showToken by rememberSaveable { mutableStateOf(false) }
        ObserveAsEvents(viewModel.messages) { message ->
            Toast.makeText(context, jrwiMessageText(context, message), Toast.LENGTH_SHORT).show()
        }
        JrwiScaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(CoreR.string.jrwi_archiver)) },
                    navigationIcon = {
                        IconButton(onClick = navigateBack) {
                            Icon(
                                painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = null,
                            )
                        }
                    },
                    windowInsets = TOP_BAR_INSETS,
                    colors = jrwiTopBarColors(),
                )
            },
            contentWindowInsets = TOP_BAR_INSETS,
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(MaterialTheme.spacings.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            ) {
                Text(
                    text = stringResource(CoreR.string.jrwi_connection_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.url,
                    onValueChange = viewModel::onUrlChange,
                    label = { Text(stringResource(CoreR.string.ta_server_address)) },
                    placeholder = { Text("http://192.168.1.10:8090") },
                    singleLine = true,
                    shape = JrwiShape,
                    colors = jrwiFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.token,
                    onValueChange = viewModel::onTokenChange,
                    label = { Text(stringResource(CoreR.string.ta_api_token)) },
                    singleLine = true,
                    shape = JrwiShape,
                    colors = jrwiFieldColors(),
                    visualTransformation =
                        if (showToken) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                painter =
                                    painterResource(
                                        if (showToken) CoreR.drawable.ic_eye_off
                                        else CoreR.drawable.ic_eye
                                    ),
                                contentDescription = null,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { Text(stringResource(CoreR.string.jrwi_api_token_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                state.error?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
                if (state.connected && state.error == null) {
                    Text(
                        text =
                            state.version?.let {
                                stringResource(CoreR.string.jrwi_connected_version, it)
                            } ?: stringResource(CoreR.string.ta_connected),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                    Button(
                        shape = JrwiShape,
                        onClick = { viewModel.connect() },
                        enabled =
                            !state.checking && state.url.isNotBlank() && state.token.isNotBlank(),
                    ) {
                        if (state.checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(stringResource(CoreR.string.ta_connect))
                        }
                    }
                    if (state.connected) {
                        OutlinedButton(
                            shape = JrwiShape,
                            border = JrwiGhostBorder,
                            colors = jrwiGhostButtonColors(),
                            onClick = { viewModel.disconnect() },
                        ) {
                            Text(stringResource(CoreR.string.ta_disconnect))
                        }
                    }
                }
                if (state.connected) {
                    val check by viewModel.transcriptsCheck.collectAsStateWithLifecycle()
                    TranscriptsCheck(check = check, onCheck = viewModel::checkTranscripts)
                    JrwiShowColorSettings()
                }
            }
        }
    }
}

/**
 * A button that checks the transcripts kept with downloads against the archive, with how far it has
 * got while it runs, and what it found once it's done.
 */
@Composable
private fun TranscriptsCheck(check: JrwiTranscriptsCheck?, onCheck: () -> Unit) {
    val running = check?.running == true
    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = Modifier.padding(top = MaterialTheme.spacings.medium),
    ) {
        HorizontalDivider(color = JrwiColors.LineSoft)
        Text(
            text = stringResource(CoreR.string.jrwi_transcripts_check_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        Text(
            text = stringResource(CoreR.string.jrwi_transcripts_check_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(shape = JrwiShape, onClick = onCheck, enabled = !running) {
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    if (check.total == 0) stringResource(CoreR.string.jrwi_transcripts_check)
                    else
                        stringResource(
                            CoreR.string.jrwi_transcripts_checking,
                            minOf(check.done + 1, check.total),
                            check.total,
                        )
                )
            } else {
                Text(stringResource(CoreR.string.jrwi_transcripts_check))
            }
        }
        if (check != null && !check.running) {
            Text(text = transcriptsCheckText(check), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What a finished check found, such as "Checked 40 downloads. 3 transcripts updated." */
@Composable
private fun transcriptsCheckText(check: JrwiTranscriptsCheck): String {
    if (check.total == 0) return stringResource(CoreR.string.jrwi_transcripts_nothing)
    val checked =
        pluralStringResource(CoreR.plurals.jrwi_transcripts_checked, check.total, check.total)
    val found =
        listOfNotNull(
            check.updated
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_updated, it, it) },
            check.added
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_added, it, it) },
            check.documents
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_documents, it, it) },
            check.failed
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_failed, it, it) },
        )
    return if (found.isEmpty()) {
        "$checked ${stringResource(CoreR.string.jrwi_transcripts_up_to_date)}"
    } else {
        "$checked ${found.joinToString(", ")}."
    }
}
