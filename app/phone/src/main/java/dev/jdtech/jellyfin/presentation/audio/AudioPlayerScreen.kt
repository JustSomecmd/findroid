package dev.jdtech.jellyfin.presentation.audio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.audio.AudioEpisode
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.jrwi.JRWI_BAR_HEIGHT
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiScaffold
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTranscriptLines
import dev.jdtech.jellyfin.presentation.jrwi.jrwiUrl
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerLookTheme
import dev.jdtech.jellyfin.presentation.player.PlayingCommentList
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.SleepSheet
import dev.jdtech.jellyfin.presentation.player.SpeedSheet
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.pictureColor
import kotlin.math.max
import kotlinx.coroutines.launch

/**
 * The audio player, a page of its own, after storii's: the episode's picture, title and show or
 * channel, a bar to seek along with the time gone and the time left at the speed it plays at (or
 * the whole length, with a tap), back and forward as far as the video player goes around play, then
 * the speed, the sleep timer, the play queue, what's next, and the video from the same moment. It
 * sits in the middle of the page below the top bar. JRWI audio is in the archiver's look, a video's
 * sound in the app's.
 */
@Composable
fun AudioPlayerScreen(
    onWatchVideo: (episode: AudioEpisode, positionMs: Long?) -> Unit,
    onOpenEpisode: (AudioEpisode) -> Unit,
    onOpenQueue: () -> Unit,
    navigateBack: () -> Unit,
    viewModel: AudioViewModel = hiltViewModel(),
) {
    val player = viewModel.player
    val state by player.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    KeepPortrait()
    // Closed meanwhile, such as from its notification, the page goes too; not when it was closed
    // here for the video, which opens in its place
    var wasActive by remember { mutableStateOf(state.active) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(state.active) {
        if (wasActive && !state.active && !leaving) navigateBack()
        wasActive = state.active
    }
    var speedOpen by rememberSaveable { mutableStateOf(false) }
    var sleepOpen by rememberSaveable { mutableStateOf(false) }
    val accentControls by viewModel.accentControls.collectAsStateWithLifecycle()
    // The end of the bar shows the time left, or with a tap the whole length
    var showLength by rememberSaveable { mutableStateOf(false) }
    // The transcript or the comments in the picture's place, for what has them; one at a time
    var openPanel by rememberSaveable { mutableStateOf<SidePanel?>(null) }
    val panel = openPanel?.takeIf(state::has)
    // Out here, so closing the comments doesn't lose the place in them
    val commentsState = remember(state.commentSource) { LazyListState() }
    val episode = state.episode

    PlayerLookTheme(state.style) {
        // The episode's picture tints the top of the page, as Spotify's player does
        val artwork = rememberArtworkColor(state.picture)
        PlayerScaffold(
            topBar = { PlayerTopBar(episode, onOpenEpisode, navigateBack) },
            background = artwork,
        ) { innerPadding ->
            if (!state.active) {
                NothingPlaying(Modifier.padding(innerPadding))
                return@PlayerScaffold
            }
            val watchVideo = {
                if (episode != null) {
                    leaving = true
                    scope.launch { onWatchVideo(episode, player.closeForVideo()) }
                }
            }
            Box(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                        )
            ) {
                PlayerLayout(
                    media = { modifier ->
                        PlayerMedia(
                            state = state,
                            panel = panel,
                            wayBack = player.wayBack,
                            transcript = { TranscriptInPicture(state, player, viewModel, it) },
                            comments = {
                                CommentsInPicture(state, player, viewModel, commentsState, it)
                            },
                            modifier = modifier,
                        )
                    },
                    controls = { compact ->
                        PlayerControls(
                            state = state,
                            player = player,
                            compact = compact,
                            accentControls = accentControls,
                            showLength = showLength,
                            onToggleEnd = { showLength = !showLength },
                            onWatchVideo = watchVideo.takeIf { episode?.hasVideo == true },
                            onOpenSpeed = { speedOpen = true },
                            onOpenSleep = { sleepOpen = true },
                            panel = panel,
                            onTogglePanel = { openPanel = if (panel == it) null else it },
                            onOpenQueue = onOpenQueue,
                        )
                    },
                )
                WhatFollows(state, player)
            }
        }
        if (speedOpen) {
            SpeedSheet(
                speed = state.speed,
                onSpeed = player::setSpeed,
                onDismiss = { speedOpen = false },
            )
        }
        if (sleepOpen) PlayerSleepSheet(state, player, onDismiss = { sleepOpen = false })
    }
}

/** Whether what plays has [panel]. */
private fun AudioState.has(panel: SidePanel): Boolean =
    when (panel) {
        SidePanel.TRANSCRIPT -> transcriptPostId != null
        SidePanel.COMMENTS -> commentSource != null
    }

private val AudioEpisode.hasVideo: Boolean
    get() = this is AudioEpisode.Video || (this as? AudioEpisode.Jrwi)?.item?.video != null

/** Where it plays from, as Spotify's "Playing from Playlist", and what plays' own page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerTopBar(
    episode: AudioEpisode?,
    onOpenEpisode: (AudioEpisode) -> Unit,
    navigateBack: () -> Unit,
) {
    val look = LocalPlayerLook.current
    CenterAlignedTopAppBar(
        title = {
            // Where it plays from, as Spotify's "Playing from Playlist"
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(CoreR.string.audio_player_playing_from),
                    style = MaterialTheme.typography.labelMedium,
                    color = look.text,
                    maxLines = 1,
                )
                Text(
                    text =
                        stringResource(
                            when {
                                episode is AudioEpisode.Jrwi ->
                                    CoreR.string.audio_player_from_archive
                                episode is AudioEpisode.Video &&
                                    episode.videoId != null ->
                                    CoreR.string.audio_player_from_tubearchivist
                                else -> CoreR.string.audio_player_from_jellyfin
                            }
                        ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = look.text,
                    maxLines = 1,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = navigateBack) {
                Icon(
                    painterResource(CoreR.drawable.ic_chevron_down),
                    contentDescription = stringResource(CoreR.string.close),
                )
            }
        },
        actions = {
            if (episode != null) {
                IconButton(onClick = { onOpenEpisode(episode) }) {
                    Icon(
                        painterResource(CoreR.drawable.ic_info),
                        contentDescription =
                            stringResource(
                                if (episode is AudioEpisode.Video)
                                    CoreR.string.audio_player_video_page
                                else CoreR.string.jrwi_player_episode
                            ),
                    )
                }
            }
        },
        expandedHeight = JRWI_BAR_HEIGHT,
        windowInsets = TopBarInsets,
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                navigationIconContentColor = look.text,
                actionIconContentColor = look.text,
            ),
    )
}

@Composable
private fun NothingPlaying(modifier: Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(CoreR.string.jrwi_player_nothing),
            color = LocalPlayerLook.current.muted,
        )
    }
}

/**
 * [media] over [controls], or beside them on a screen held sideways where there's room for that,
 * with the controls closer together (compact).
 */
@Composable
private fun PlayerLayout(
    media: @Composable (Modifier) -> Unit,
    controls: @Composable (compact: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val padding =
            Modifier.fillMaxSize()
                .padding(horizontal = 24.dp, vertical = MaterialTheme.spacings.medium)
        if (maxWidth > maxHeight && maxHeight < SIDE_BY_SIDE_HEIGHT) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), modifier = padding) {
                media(Modifier.weight(1.2f).fillMaxHeight())
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier =
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                ) {
                    controls(true)
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = padding) {
                media(
                    Modifier.weight(1f)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .padding(vertical = MaterialTheme.spacings.medium)
                )
                controls(false)
            }
        }
    }
}

@Composable
private fun TranscriptInPicture(
    state: AudioState,
    player: AudioPlayer,
    viewModel: AudioViewModel,
    modifier: Modifier,
) {
    val postId = state.transcriptPostId ?: return
    JrwiTranscriptLines(
        postId = postId,
        transcripts = viewModel.transcripts,
        positionMs = { player.positionNowMs },
        onPlayFrom = player::playFrom,
        modifier = modifier.panelInPicture(line = JrwiColors.Line),
    )
}

@Composable
private fun CommentsInPicture(
    state: AudioState,
    player: AudioPlayer,
    viewModel: AudioViewModel,
    listState: LazyListState,
    modifier: Modifier,
) {
    val source = state.commentSource ?: return
    PlayingCommentList(
        source = source,
        comments = viewModel.comments,
        listState = listState,
        times =
            remember(state.durationMs) { TimeLinks(state.durationMs, player.wayBack::jumpTo) },
        modifier = modifier.panelInPicture(line = MaterialTheme.colorScheme.outlineVariant),
    )
}

/**
 * Over the bottom of the page, as the video player's cards are over the video's: what's up next,
 * and once an episode a Rolled is about has ended, the question where to go next.
 */
@Composable
private fun BoxScope.WhatFollows(state: AudioState, player: AudioPlayer) {
    SlidingCard(state.upNext) { next ->
        UpNextCard(upNext = next, onPlay = player::skipToNext, onCancel = player::cancelUpNext)
    }
    val question by player.whereToNext.question.collectAsStateWithLifecycle()
    SlidingCard(question) { asked ->
        WhereToNextCard(
            question = asked,
            onPick = player::goOn,
            onCancel = player.whereToNext::close,
        )
    }
}

/** A card about [what] that slides in at the bottom while there is one. */
@Composable
private fun <T : Any> BoxScope.SlidingCard(what: T?, card: @Composable (T) -> Unit) {
    AnimatedVisibility(
        visible = what != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier =
            Modifier.align(Alignment.BottomCenter)
                .padding(MaterialTheme.spacings.medium)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
    ) {
        // Kept while it slides away
        var shown by remember { mutableStateOf(what) }
        what?.let { shown = it }
        shown?.let { card(it) }
    }
}

@Composable
private fun PlayerSleepSheet(state: AudioState, player: AudioPlayer, onDismiss: () -> Unit) {
    SleepSheet(
        timer = state.sleep,
        onMinutes = {
            player.sleep.setMinutes(it)
            onDismiss()
        },
        onAtEnd = {
            player.sleep.setAtEnd()
            onDismiss()
        },
        onAdd = player.sleep::addMinutes,
        rewind = player.rewind,
        onRewind = {
            player.rewind.back(playOn = true)
            onDismiss()
        },
        onOff = {
            player.sleep.cancel()
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

/**
 * The page: the archiver's navy with its glow, or the app's background, with the episode's own
 * colour ([background]) washing down from the top, as Spotify's player has its cover's.
 */
@Composable
private fun PlayerScaffold(
    topBar: @Composable () -> Unit,
    background: Color?,
    content: @Composable (PaddingValues) -> Unit,
) {
    val look = LocalPlayerLook.current
    val base = if (look.jrwi) JrwiColors.Background else MaterialTheme.colorScheme.background
    val tint by animateColorAsState(background ?: base, tween(ARTWORK_FADE_MS), label = "tint")
    val tinted: @Composable (PaddingValues) -> Unit = { padding ->
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to lerp(base, tint, ARTWORK_TINT),
                            ARTWORK_REACH to base.copy(alpha = 0f),
                        )
                    )
        ) {
            content(padding)
        }
    }
    if (look.jrwi) {
        // The wash goes under the site's pattern, which takes its colours from it
        JrwiScaffold(
            topBar = topBar,
            contentWindowInsets = TopBarInsets,
            fadeFrom = lerp(base, tint, ARTWORK_TINT),
            fadeReach = ARTWORK_REACH,
            content = content,
        )
    } else {
        Scaffold(
            topBar = topBar,
            containerColor = base,
            contentWindowInsets = TopBarInsets,
            content = tinted,
        )
    }
}

// Lower than this, a screen held sideways has the transcript beside the buttons
private val SIDE_BY_SIDE_HEIGHT = 560.dp

/** Holds the screen upright while the audio player is open, as it was before once it closes. */
@Composable
private fun KeepPortrait() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (activity != null && before != null) activity.requestedOrientation = before }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/** The episode picture's main colour, for the page's tint; null until it's found. */
@Composable
private fun rememberArtworkColor(path: String?): Color? {
    val context = LocalContext.current
    val url = jrwiUrl(path)
    val color by produceState<Color?>(null, url) { value = url?.let { context.pictureColor(it) } }
    return color
}

// The page's tint from the episode's picture: how strong at the top, how far down it reaches
private const val ARTWORK_TINT = 0.45f
private const val ARTWORK_REACH = 0.75f
private const val ARTWORK_FADE_MS = 600
