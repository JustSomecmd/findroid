package dev.jdtech.jellyfin.presentation.audio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.audio.AudioAfterChoice
import dev.jdtech.jellyfin.audio.AudioEpisode
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.audio.AudioSegment
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.audio.AudioUpNext
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.presentation.jrwi.JRWI_BAR_HEIGHT
import dev.jdtech.jellyfin.presentation.jrwi.JrwiBarTrack
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiGhostBorder
import dev.jdtech.jellyfin.presentation.jrwi.JrwiImage
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiScaffold
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTheme
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTonal
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTranscriptLines
import dev.jdtech.jellyfin.presentation.jrwi.jrwiGhostButtonColors
import dev.jdtech.jellyfin.presentation.jrwi.jrwiUrl
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import dev.jdtech.jellyfin.utils.chapterName
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's one audio player, for the pages that show or control it. */
@HiltViewModel
class AudioViewModel
@Inject
constructor(
    val player: AudioPlayer,
    val transcripts: JrwiTranscripts,
    val playedDownloads: PlayedDownloads,
) : ViewModel()

/**
 * The player's colours and shapes: for JRWI audio the archiver's colours, its yellow buttons with
 * square corners, and JRWI mode's purple on the bars; for a TubeArchivist video the app's own
 * colours and round buttons.
 */
@Immutable
private class PlayerLook(
    val jrwi: Boolean,
    /** The bars, sliders and spinner. */
    val accent: Color,
    val onAccent: Color,
    /** The buttons: filled, and the quieter ones next to them. */
    val button: Color,
    val onButton: Color,
    val tonal: Color,
    val onTonal: Color,
    val text: Color,
    val muted: Color,
    val track: Color,
    /** Behind the mini player. */
    val bar: Color,
    /** Behind the speed and sleep sheets. */
    val sheet: Color,
    val picture: Color,
    val buttonShape: Shape,
    val pictureShape: Shape,
)

private val LocalPlayerLook = staticCompositionLocalOf<PlayerLook> { error("No player look") }

// The archiver's yellow buttons, with JRWI mode's purple, as the bottom bar lights up in, on the
// bars
private val JrwiLook =
    PlayerLook(
        jrwi = true,
        accent = JrwiPurple.Accent,
        onAccent = JrwiPurple.Ink,
        button = JrwiColors.Accent,
        onButton = JrwiColors.AccentInk,
        tonal = JrwiTonal,
        onTonal = JrwiColors.Accent,
        text = JrwiColors.Text,
        muted = JrwiColors.Muted,
        track = JrwiBarTrack,
        bar = JrwiColors.Header,
        sheet = JrwiColors.Header,
        picture = JrwiColors.Picture,
        buttonShape = JrwiShape,
        pictureShape = JrwiShape,
    )

/** In the archiver's look for JRWI audio, or the app's for a video's sound. */
@Composable
private fun PlayerLookTheme(appLook: Boolean, content: @Composable () -> Unit) {
    if (appLook) {
        val colors = MaterialTheme.colorScheme
        val look =
            remember(colors) {
                PlayerLook(
                    jrwi = false,
                    accent = colors.primary,
                    onAccent = colors.onPrimary,
                    button = colors.primary,
                    onButton = colors.onPrimary,
                    tonal = colors.secondaryContainer,
                    onTonal = colors.onSecondaryContainer,
                    text = colors.onSurface,
                    muted = colors.onSurfaceVariant,
                    track = colors.surfaceContainerHighest,
                    bar = colors.surfaceContainer,
                    sheet = colors.surfaceContainerLow,
                    picture = colors.surfaceContainerHighest,
                    buttonShape = CircleShape,
                    pictureShape = RoundedCornerShape(12.dp),
                )
            }
        CompositionLocalProvider(LocalPlayerLook provides look, content = content)
    } else {
        JrwiTheme {
            // What takes the theme's accent, such as the sheets' switches, in the purple too
            MaterialTheme(
                colorScheme =
                    MaterialTheme.colorScheme.copy(
                        primary = JrwiPurple.Accent,
                        onPrimary = JrwiPurple.Ink,
                        primaryContainer = JrwiPurple.Accent,
                        onPrimaryContainer = JrwiPurple.Ink,
                        inversePrimary = JrwiPurple.Accent,
                    ),
                typography = MaterialTheme.typography,
                shapes = MaterialTheme.shapes,
            ) {
                CompositionLocalProvider(LocalPlayerLook provides JrwiLook, content = content)
            }
        }
    }
}

/**
 * The audio that's loaded, at the bottom of every page but the player's own, as storii has it: the
 * episode's picture, its title and time left, back as far as the video player goes, play or pause,
 * and close. A tap or a swipe up opens the player.
 */
@Composable
fun AudioMiniPlayer(
    visible: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AudioViewModel = hiltViewModel(),
) {
    val player = viewModel.player
    val state by player.state.collectAsStateWithLifecycle()
    val open by rememberUpdatedState(onOpen)
    AnimatedVisibility(
        visible = visible && state.active,
        enter = expandVertically(expandFrom = Alignment.Top),
        exit = shrinkVertically(shrinkTowards = Alignment.Top),
        modifier = modifier,
    ) {
        PlayerLookTheme(appLook = state.appLook) {
            val look = LocalPlayerLook.current
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(look.bar)
                        // Under the bottom bar there's no gap; without the bar, above the phone's
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                        )
            ) {
                // How far it is, along the top
                Box(Modifier.fillMaxWidth().height(2.dp).background(look.track)) {
                    Box(
                        Modifier.fillMaxWidth(state.fraction())
                            .fillMaxHeight()
                            .background(look.accent)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(onClick = onOpen)
                            .pointerInput(Unit) {
                                var dragged = 0f
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (dragged < -OPEN_SWIPE_DP.dp.toPx()) open()
                                        dragged = 0f
                                    },
                                    onDragCancel = { dragged = 0f },
                                ) { change, amount ->
                                    dragged += amount
                                    change.consume()
                                }
                            }
                            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    JrwiImage(
                        path = state.picture,
                        modifier =
                            Modifier.width(64.dp)
                                .aspectRatio(16f / 9f)
                                .clip(if (look.jrwi) JrwiShape else RoundedCornerShape(6.dp)),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(
                            text = state.episode?.title.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = look.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = miniLine(state),
                            style = MaterialTheme.typography.labelSmall,
                            color =
                                if (state.error != null) MaterialTheme.colorScheme.error
                                else look.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = player::skipBack) {
                        SeekIcon(seconds = (player.backMs / 1000).toInt(), forward = false)
                    }
                    PlayPauseButton(state = state, onClick = player::toggle, size = 40.dp)
                    IconButton(onClick = { player.stop() }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_x),
                            contentDescription = stringResource(CoreR.string.jrwi_player_close),
                            tint = look.muted,
                        )
                    }
                }
            }
        }
    }
}

/** "12:04 · 23 mins left", or that it's loading or couldn't play. */
@Composable
private fun miniLine(state: AudioState): String =
    when {
        state.error != null -> stringResource(CoreR.string.jrwi_player_error)
        state.loading || state.durationMs <= 0 -> stringResource(CoreR.string.jrwi_player_loading)
        else -> {
            val left = state.leftAtSpeedMs()
            val minutes = ceil(left / 60_000.0).toInt()
            formatDuration(state.positionMs / 1000.0) +
                " · " +
                stringResource(CoreR.string.runtime_minutes_left, minutes)
        }
    }

/**
 * The audio player, a page of its own, after storii's: the episode's picture, title and show or
 * channel, a bar to seek along with the time gone and the time left at the speed it plays at (or
 * the whole length, with a tap), back and forward as far as the video player goes around play, then
 * the speed, the sleep timer, the play queue, what's next, and the video from the same moment. It
 * sits in the middle of the page below the top bar. JRWI audio is in the archiver's look, a video's
 * sound in the app's.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    // The end of the bar shows the time left, or with a tap the whole length
    var showLength by rememberSaveable { mutableStateOf(false) }
    // The transcript in the picture's place, for an episode that has one
    var transcriptOpen by rememberSaveable { mutableStateOf(false) }
    val transcriptPost = state.transcriptPostId
    val showTranscript = transcriptOpen && transcriptPost != null
    val episode = state.episode

    PlayerLookTheme(appLook = state.appLook) {
        val look = LocalPlayerLook.current
        // The episode's picture tints the top of the page, as Spotify's player does
        val artwork = rememberArtworkColor(state.picture)
        PlayerScaffold(
            topBar = {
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
                                contentDescription = null,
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
                    windowInsets = PLAYER_TOP_INSETS,
                    colors =
                        TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = look.text,
                            actionIconContentColor = look.text,
                        ),
                )
            },
            background = artwork,
        ) { innerPadding ->
            if (!state.active) {
                Box(
                    modifier = Modifier.padding(innerPadding).fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(CoreR.string.jrwi_player_nothing),
                        color = look.muted,
                    )
                }
                return@PlayerScaffold
            }
            val hasVideo =
                when (episode) {
                    is AudioEpisode.Jrwi -> episode.item.video != null
                    is AudioEpisode.Video -> true
                    null -> false
                }
            val watchVideo: () -> Unit = {
                if (episode != null) {
                    leaving = true
                    scope.launch {
                        val position = player.closeForVideo()
                        onWatchVideo(episode, position)
                    }
                }
            }
            // Everything under the picture, as Spotify lays it out: the title on the left with
            // the video's button beside it, a thin bar, the buttons across the whole width, and a
            // quieter row under them. Closer together next to the transcript.
            val controls: @Composable ColumnScope.(compact: Boolean) -> Unit = { compact ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = episode?.title.orEmpty(),
                            style =
                                if (compact) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = look.text,
                            maxLines = 1,
                            // A long title scrolls by, as Spotify's do
                            modifier = Modifier.basicMarquee(),
                        )
                        val subtitle =
                            listOfNotNull(
                                    state.subtitle,
                                    if (state.fromPhone)
                                        stringResource(CoreR.string.jrwi_player_from_phone)
                                    else null,
                                )
                                .joinToString(" · ")
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyLarge,
                                color = look.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (episode != null && hasVideo) {
                        Spacer(Modifier.width(MaterialTheme.spacings.medium))
                        OutlinedIconButton(
                            icon = CoreR.drawable.ic_film,
                            contentDescription =
                                stringResource(CoreR.string.jrwi_player_watch_video),
                            onClick = watchVideo,
                        )
                    }
                }
                if (state.error != null) {
                    Text(
                        text =
                            state.error?.takeIf { it.isNotBlank() }
                                ?: stringResource(CoreR.string.jrwi_player_error),
                        color = MaterialTheme.colorScheme.error,
                        modifier =
                            Modifier.widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .padding(top = MaterialTheme.spacings.small),
                    )
                }
                Spacer(
                    Modifier.height(
                        if (compact) MaterialTheme.spacings.small else MaterialTheme.spacings.medium
                    )
                )
                SeekBar(
                    state = state,
                    showLength = showLength,
                    onToggleEnd = { showLength = !showLength },
                    onSeek = player::seekTo,
                )
                // A segment, when the video player's settings ask for a button rather than
                // skipping
                state.segment?.let { segment ->
                    Button(
                        onClick = player::skipSegment,
                        shape = look.buttonShape,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = look.button,
                                contentColor = look.onButton,
                            ),
                        modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                    ) {
                        Text(stringResource(skipLabel(segment)))
                    }
                }
                Spacer(Modifier.height(if (compact) 4.dp else MaterialTheme.spacings.small))
                // Across the whole width: the speed and the sleep timer at the ends, where
                // Spotify has shuffle and repeat, lit up while they're set
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                ) {
                    SpeedToggle(speed = state.speed, onClick = { speedOpen = true })
                    IconButton(onClick = player::skipBack, modifier = Modifier.size(56.dp)) {
                        SeekIcon(
                            seconds = (player.backMs / 1000).toInt(),
                            forward = false,
                            size = 36.dp,
                        )
                    }
                    PlayPauseButton(
                        state = state,
                        onClick = player::toggle,
                        size = if (compact) 60.dp else 72.dp,
                    )
                    IconButton(onClick = player::skipForward, modifier = Modifier.size(56.dp)) {
                        SeekIcon(
                            seconds = (player.forwardMs / 1000).toInt(),
                            forward = true,
                            size = 36.dp,
                        )
                    }
                    SleepToggle(state = state, onClick = { sleepOpen = true })
                }
                Spacer(Modifier.height(if (compact) 0.dp else MaterialTheme.spacings.small))
                // The quieter row under them, as Spotify's devices, share and queue: the
                // transcript on the left, the next episode on the right
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                ) {
                    if (transcriptPost != null) {
                        QuietButton(
                            icon = CoreR.drawable.ic_transcript,
                            contentDescription =
                                stringResource(
                                    if (showTranscript) CoreR.string.jrwi_transcript_hide
                                    else CoreR.string.jrwi_transcript_show
                                ),
                            on = showTranscript,
                            onClick = { transcriptOpen = !transcriptOpen },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    QuietButton(
                        icon = CoreR.drawable.ic_list_end,
                        contentDescription = stringResource(CoreR.string.play_queue),
                        onClick = onOpenQueue,
                    )
                    if (state.hasNext) {
                        QuietButton(
                            icon = CoreR.drawable.ic_skip_forward,
                            contentDescription = stringResource(CoreR.string.audio_player_next),
                            onClick = player::skipToNext,
                        )
                    }
                }
            }
            BoxWithConstraints(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                        )
            ) {
                val transcriptBox: @Composable (Modifier) -> Unit = { boxModifier ->
                    if (transcriptPost != null) {
                        JrwiTranscriptLines(
                            postId = transcriptPost,
                            transcripts = viewModel.transcripts,
                            positionMs = { player.positionNowMs },
                            onPlayFrom = player::playFrom,
                            modifier =
                                boxModifier
                                    .clip(look.pictureShape)
                                    .border(1.dp, JrwiColors.Line, look.pictureShape)
                                    .background(TranscriptBackground),
                        )
                    }
                }
                // The picture, or the transcript in its place, fills the space the buttons leave;
                // the buttons stay as they are whichever shows, so nothing under it moves
                val media: @Composable (Modifier) -> Unit = { areaModifier ->
                    AnimatedContent(
                        targetState = showTranscript,
                        transitionSpec = {
                            if (targetState) {
                                // The transcript rises out of where its button is, under the
                                // picture, as the picture steps back
                                (fadeIn(tween(TRANSCRIPT_IN_MS, delayMillis = 60)) +
                                        scaleIn(
                                            tween(TRANSCRIPT_IN_MS, delayMillis = 60),
                                            initialScale = 0.9f,
                                            transformOrigin = TransformOrigin(0f, 1f),
                                        ) +
                                        slideInVertically(tween(TRANSCRIPT_IN_MS)) { it / 8 })
                                    .togetherWith(
                                        fadeOut(tween(TRANSCRIPT_OUT_MS)) +
                                            scaleOut(
                                                tween(TRANSCRIPT_OUT_MS),
                                                targetScale = 0.94f,
                                            )
                                    )
                            } else {
                                (fadeIn(tween(TRANSCRIPT_IN_MS)) +
                                        scaleIn(tween(TRANSCRIPT_IN_MS), initialScale = 0.94f))
                                    .togetherWith(
                                        fadeOut(tween(TRANSCRIPT_OUT_MS)) +
                                            scaleOut(
                                                tween(TRANSCRIPT_OUT_MS),
                                                targetScale = 0.9f,
                                                transformOrigin = TransformOrigin(0f, 1f),
                                            ) +
                                            slideOutVertically(tween(TRANSCRIPT_OUT_MS)) { it / 8 }
                                    )
                            }
                        },
                        contentAlignment = Alignment.Center,
                        label = "transcript",
                        modifier = areaModifier,
                    ) { transcriptShown ->
                        if (transcriptShown) {
                            transcriptBox(Modifier.fillMaxSize())
                        } else {
                            FittedArtwork(
                                path = state.picture,
                                loading = state.loading,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                if (maxWidth > maxHeight && maxHeight < SIDE_BY_SIDE_HEIGHT) {
                    // Beside the buttons on a screen held sideways, where there's room for them
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        modifier =
                            Modifier.fillMaxSize()
                                .padding(
                                    horizontal = 24.dp,
                                    vertical = MaterialTheme.spacings.medium,
                                ),
                    ) {
                        media(Modifier.weight(1.2f).fillMaxHeight())
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier =
                                Modifier.weight(1f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                        ) {
                            controls(true)
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier =
                            Modifier.fillMaxSize()
                                .padding(
                                    horizontal = 24.dp,
                                    vertical = MaterialTheme.spacings.medium,
                                ),
                    ) {
                        media(
                            Modifier.weight(1f)
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .padding(vertical = MaterialTheme.spacings.medium)
                        )
                        controls(false)
                    }
                }
                // Over the bottom of the page, as the video player's card is over the video's
                AnimatedVisibility(
                    visible = state.upNext != null,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .padding(MaterialTheme.spacings.medium)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth(),
                ) {
                    // Kept while it slides away
                    var shown by remember { mutableStateOf(state.upNext) }
                    state.upNext?.let { shown = it }
                    shown?.let { next ->
                        UpNextCard(
                            upNext = next,
                            onPlay = player::skipToNext,
                            onCancel = player::cancelUpNext,
                        )
                    }
                }
                // Once an episode a Rolled is about has ended: where to go next
                AnimatedVisibility(
                    visible = state.afterChoice != null,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .padding(MaterialTheme.spacings.medium)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth(),
                ) {
                    var shown by remember { mutableStateOf(state.afterChoice) }
                    state.afterChoice?.let { shown = it }
                    shown?.let { choice ->
                        AfterChoiceCard(
                            choice = choice,
                            onRolled = player::chooseRolled,
                            onNext = player::chooseNextEpisode,
                            onCancel = player::dismissAfterChoice,
                        )
                    }
                }
            }
        }
        if (speedOpen) {
            SpeedSheet(
                speed = state.speed,
                onSpeed = player::setSpeed,
                onDismiss = { speedOpen = false },
            )
        }
        if (sleepOpen) {
            SleepSheet(
                state = state,
                onSleepIn = {
                    player.sleepIn(it)
                    sleepOpen = false
                },
                onSleepAtEnd = {
                    player.sleepAtEnd()
                    sleepOpen = false
                },
                onAdd = player::addSleep,
                onOff = {
                    player.sleepIn(null)
                    sleepOpen = false
                },
                onDismiss = { sleepOpen = false },
            )
        }
    }
}

/**
 * The episode's picture whole, at its own shape: as large as [modifier]'s space allows, centred,
 * with the player's corners and shadow around the picture itself rather than the space. Until it
 * loads, a 16:9 placeholder.
 */
@Composable
private fun FittedArtwork(path: String?, loading: Boolean, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    var ratio by remember(path) { mutableFloatStateOf(16f / 9f) }
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val space = if (maxHeight > 0.dp) maxWidth / maxHeight else ratio
        Box(
            modifier =
                Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < space)
                    .shadow(16.dp, look.pictureShape)
                    .clip(look.pictureShape)
                    .background(look.picture),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = jrwiUrl(path),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { success ->
                    val size = success.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) {
                        // Kept within reason, so a strip or a sliver still shows as a picture
                        ratio = (size.width / size.height).coerceIn(0.5f, 2.4f)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (loading) CircularProgressIndicator(color = look.accent)
        }
    }
}

/**
 * Where to go once an episode a Just Rolled With It is about has ended: the Rolled or the next
 * episode, each a row with its picture, the one that plays when the seconds run out marked with
 * them, and Cancel to stop here.
 */
@Composable
private fun AfterChoiceCard(
    choice: AudioAfterChoice,
    onRolled: () -> Unit,
    onNext: () -> Unit,
    onCancel: () -> Unit,
) {
    val look = LocalPlayerLook.current
    Surface(
        shape = look.pictureShape,
        color = look.sheet,
        contentColor = look.text,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(PlayerR.string.player_after_episode_title),
                style = MaterialTheme.typography.titleSmall,
            )
            // No Rolled row after the last Rolled in its tab, only the next episode
            choice.rolledTitle?.let { rolledTitle ->
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                AfterChoiceRow(
                    label =
                        stringResource(
                            if (choice.nextRolled) PlayerR.string.player_after_episode_next_rolled
                            else PlayerR.string.player_after_episode_rolled
                        ),
                    title = rolledTitle,
                    picture = choice.rolledPicture,
                    note =
                        if (choice.rolledWatched) {
                            stringResource(PlayerR.string.player_after_episode_watched)
                        } else null,
                    secondsLeft = choice.secondsLeft?.takeIf { choice.rolledFirst },
                    onClick = onRolled,
                )
            }
            choice.nextTitle?.let { title ->
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                AfterChoiceRow(
                    label = stringResource(PlayerR.string.player_after_episode_next),
                    title = title,
                    picture = choice.nextPicture,
                    note = null,
                    secondsLeft = choice.secondsLeft?.takeIf { !choice.rolledFirst },
                    onClick = onNext,
                )
            }
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = look.text),
                ) {
                    Text(stringResource(PlayerR.string.player_up_next_cancel))
                }
            }
        }
    }
}

/**
 * One choice: its picture, what it is ([label]) and its [title]. The one that plays on its own is
 * outlined in the accent colour with the seconds left.
 */
@Composable
private fun AfterChoiceRow(
    label: String,
    title: String,
    picture: String?,
    note: String?,
    secondsLeft: Int?,
    onClick: () -> Unit,
) {
    val look = LocalPlayerLook.current
    val chosen = secondsLeft != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(look.pictureShape)
                .then(
                    if (chosen) Modifier.border(2.dp, look.accent, look.pictureShape)
                    else Modifier.border(1.dp, look.muted.copy(alpha = 0.4f), look.pictureShape)
                )
                .clickable(onClick = onClick)
                .padding(8.dp),
    ) {
        Box(
            modifier =
                Modifier.width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(look.pictureShape)
                    .background(look.picture)
        ) {
            JrwiImage(path = picture, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text =
                    listOfNotNull(label, note).joinToString(" · ") +
                        (secondsLeft?.let {
                            " · " + stringResource(PlayerR.string.player_after_episode_in, it)
                        } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = if (chosen) look.accent else look.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The show's next episode in this one's last seconds, as the video player's Up next card: its
 * picture, when it starts, Play now and Cancel.
 */
@Composable
private fun UpNextCard(upNext: AudioUpNext, onPlay: () -> Unit, onCancel: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        shape = look.pictureShape,
        color = look.sheet,
        contentColor = look.text,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Box(
                modifier =
                    Modifier.width(112.dp)
                        .aspectRatio(16f / 9f)
                        .clip(look.pictureShape)
                        .background(look.picture)
            ) {
                JrwiImage(path = upNext.picture, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(PlayerR.string.player_up_next_in, upNext.secondsLeft),
                    style = MaterialTheme.typography.labelMedium,
                    color = look.muted,
                )
                Text(
                    text = upNext.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                ) {
                    Button(
                        onClick = onPlay,
                        shape = look.buttonShape,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = look.button,
                                contentColor = look.onButton,
                            ),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(stringResource(PlayerR.string.player_up_next_play))
                    }
                    TextButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.textButtonColors(contentColor = look.text),
                    ) {
                        Text(stringResource(PlayerR.string.player_up_next_cancel))
                    }
                }
            }
        }
    }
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
            contentWindowInsets = PLAYER_TOP_INSETS,
            fadeFrom = lerp(base, tint, ARTWORK_TINT),
            fadeReach = ARTWORK_REACH,
            content = content,
        )
    } else {
        Scaffold(
            topBar = topBar,
            containerColor = base,
            contentWindowInsets = PLAYER_TOP_INSETS,
            content = tinted,
        )
    }
}

/**
 * The episode picture's main colour, for the page's tint: the picture shrunk to a few pixels and
 * their colours averaged. Null until it has loaded, or without a picture.
 */
@Composable
private fun rememberArtworkColor(path: String?): Color? {
    val context = LocalContext.current
    val url = jrwiUrl(path)
    val color by
        produceState<Color?>(null, url) {
            if (url == null) {
                value = null
                return@produceState
            }
            value =
                withContext(Dispatchers.IO) {
                    try {
                        val request =
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(ARTWORK_SAMPLE)
                                .allowHardware(false)
                                .build()
                        val image =
                            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)
                                ?.image ?: return@withContext null
                        averageColor(image.toBitmap())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
        }
    return color
}

// The average of the picture's pixels, a little more saturated, as averages come out grey
internal fun averageColor(bitmap: Bitmap): Color? {
    val small = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
    var r = 0L
    var g = 0L
    var b = 0L
    val count = small.width * small.height
    if (count == 0) return null
    for (x in 0 until small.width) {
        for (y in 0 until small.height) {
            val pixel = small.getPixel(x, y)
            r += android.graphics.Color.red(pixel)
            g += android.graphics.Color.green(pixel)
            b += android.graphics.Color.blue(pixel)
        }
    }
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(
        (r / count).toInt(),
        (g / count).toInt(),
        (b / count).toInt(),
        hsv,
    )
    hsv[1] = (hsv[1] * 1.4f).coerceAtMost(1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** The video player's words for skipping each kind of segment, SponsorBlock's or Jellyfin's. */
private fun skipLabel(segment: AudioSegment): Int =
    when (segment.category ?: segment.type) {
        "sponsor" -> PlayerR.string.player_controls_skip_sponsor
        "selfpromo" -> PlayerR.string.player_controls_skip_selfpromo
        "interaction" -> PlayerR.string.player_controls_skip_interaction
        "intro" -> PlayerR.string.player_controls_skip_intro
        "outro" -> PlayerR.string.player_controls_skip_outro
        "preview" -> PlayerR.string.player_controls_skip_preview
        "music_offtopic" -> PlayerR.string.player_controls_skip_music_offtopic
        "filler" -> PlayerR.string.player_controls_skip_filler
        // Jellyfin's media segments
        "INTRO" -> PlayerR.string.player_controls_skip_intro
        "OUTRO" -> PlayerR.string.player_controls_skip_outro
        "RECAP" -> PlayerR.string.player_controls_skip_recap
        "COMMERCIAL" -> PlayerR.string.player_controls_skip_commercial
        "PREVIEW" -> PlayerR.string.player_controls_skip_preview
        else -> PlayerR.string.player_controls_skip_unknown
    }

/** The bar to seek along, with the time gone under its start and the time left under its end. */
// Slider's thumb and track slots take its state, which Material 3 still calls experimental
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
    state: AudioState,
    showLength: Boolean,
    onToggleEnd: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val look = LocalPlayerLook.current
    // Where the finger has it while it's held, so the bar doesn't jump back meanwhile
    var held by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs
    Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Thin, with a small thumb, as Spotify's: in the text's colour, and the accent while
            // it's held
            val active = if (held != null) look.accent else look.text
            Slider(
                value = held ?: state.fraction(),
                onValueChange = { held = it },
                onValueChangeFinished = {
                    held?.let { onSeek((it * duration).toLong()) }
                    held = null
                },
                enabled = duration > 0,
                thumb = {
                    // Material's slot is as tall as the slider and puts what's in it at its top,
                    // while the track is centred: centred here too, it sits on the track's middle
                    Box(
                        modifier =
                            Modifier.fillMaxHeight()
                                .wrapContentHeight(Alignment.CenterVertically)
                                .size(if (held != null) THUMB_HELD else THUMB)
                                .clip(look.buttonShape)
                                .background(if (duration > 0) active else look.muted)
                    )
                },
                track = { sliderState ->
                    val range = sliderState.valueRange
                    val fraction =
                        ((sliderState.value - range.start) /
                                (range.endInclusive - range.start).coerceAtLeast(1e-6f))
                            .coerceIn(0f, 1f)
                    Box(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(TRACK_HEIGHT)
                                .clip(look.buttonShape)
                                .background(look.track)
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxWidth(fraction).fillMaxHeight().background(active)
                        )
                    }
                },
                modifier = Modifier.height(SLIDER_HEIGHT),
            )
            // The name of the chapter under the finger, over the thumb, while it's held
            held?.let { fraction ->
                chapterName(state.chapters, (fraction * duration).toLong())?.let { name ->
                    ChapterNote(name = name, fraction = fraction)
                }
            }
        }
        val shownMs = held?.let { (it * duration).toLong() } ?: state.positionMs
        Row(modifier = Modifier.fillMaxWidth()) {
            val labelStyle = MaterialTheme.typography.labelSmall
            Text(text = formatDuration(shownMs / 1000.0), style = labelStyle, color = look.muted)
            Spacer(Modifier.weight(1f))
            Text(
                text =
                    if (duration <= 0) ""
                    else if (showLength) formatDuration(duration / 1000.0)
                    else
                        "−" +
                            formatDuration(
                                max(0L, duration - shownMs) / state.speed.toDouble() / 1000.0
                            ),
                style = labelStyle,
                color = look.muted,
                modifier = Modifier.clip(look.buttonShape).clickable(onClick = onToggleEnd),
            )
        }
    }
}

/**
 * The chapter's name in a small note over the seek bar, centred on where the thumb is ([fraction]
 * along it) and kept inside the bar's width, square or round as the look has it.
 */
@Composable
private fun ChapterNote(name: String, fraction: Float) {
    val look = LocalPlayerLook.current
    val inset = with(LocalDensity.current) { SLIDER_THUMB_INSET.roundToPx() }
    val gap = with(LocalDensity.current) { CHAPTER_NOTE_GAP.roundToPx() }
    Surface(
        shape = look.buttonShape,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        modifier =
            Modifier.layout { measurable, constraints ->
                val note = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val thumb = inset + (width - 2 * inset) * fraction
                val x = (thumb - note.width / 2f).toInt().coerceIn(0, maxOf(0, width - note.width))
                // Above the bar, over what's above it, without moving anything
                layout(0, 0) { note.placeRelative(x, -note.height - gap) }
            },
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

// How far in from the slider's ends its thumb's centre goes, and how far above it the note sits
private val SLIDER_THUMB_INSET = 6.dp
private val CHAPTER_NOTE_GAP = 4.dp

/**
 * Play or pause in the buttons' colour, square or round as the look has it, with a spinner while it
 * loads.
 */
@Composable
private fun PlayPauseButton(state: AudioState, onClick: () -> Unit, size: Dp) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        enabled = !state.loading,
        shape = look.buttonShape,
        color = look.button,
        contentColor = look.onButton,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state.loading || (state.buffering && !state.playing && !state.ended)) {
                CircularProgressIndicator(
                    color = look.onButton,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(size / 2),
                )
            } else {
                Icon(
                    painter =
                        painterResource(
                            if (state.playing) CoreR.drawable.ic_pause else CoreR.drawable.ic_play
                        ),
                    contentDescription =
                        stringResource(
                            if (state.playing) CoreR.string.jrwi_player_pause else CoreR.string.play
                        ),
                    modifier = Modifier.size(size / 2),
                )
            }
        }
    }
}

/**
 * A plain button in the row under the title, square or round as the look has it, with a thin edge:
 * the video's button, where Spotify has its plus.
 */
@Composable
private fun OutlinedIconButton(icon: Int, contentDescription: String?, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        shape = look.buttonShape,
        color = Color.Transparent,
        contentColor = look.text,
        border = BorderStroke(1.5.dp, look.text),
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(icon),
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * A button at an end of the main row, as Spotify's shuffle and repeat: plain while off, in the
 * accent with a small mark under it while on.
 */
@Composable
private fun EndToggle(
    on: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val look = LocalPlayerLook.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.clip(look.buttonShape)
                .clickable(onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .widthIn(min = 56.dp)
                .padding(vertical = 6.dp, horizontal = 4.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides if (on) look.accent else look.text) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.height(28.dp)) {
                content()
            }
        }
        Box(
            modifier =
                Modifier.padding(top = 4.dp)
                    .size(4.dp)
                    .clip(look.buttonShape)
                    .background(if (on) look.accent else Color.Transparent)
        )
    }
}

/** The speed, at the row's left end: the gauge at 1×, and the speed itself otherwise. */
@Composable
private fun SpeedToggle(speed: Float, onClick: () -> Unit) {
    EndToggle(
        on = speed != 1f,
        contentDescription = stringResource(CoreR.string.jrwi_player_speed),
        onClick = onClick,
    ) {
        if (speed == 1f) {
            Icon(painterResource(CoreR.drawable.ic_gauge), contentDescription = null)
        } else {
            Text(
                text = speedLabel(speed),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** The sleep timer, at the row's right end: the moon, or the time left on it once it's set. */
@Composable
private fun SleepToggle(state: AudioState, onClick: () -> Unit) {
    val sleep = state.sleep
    val endsAt = sleep?.endsAtMs
    val now by rememberTicker(running = endsAt != null)
    EndToggle(
        on = sleep != null,
        contentDescription = stringResource(CoreR.string.jrwi_player_sleep),
        onClick = onClick,
    ) {
        if (endsAt != null) {
            Text(
                text = formatDuration(max(0L, endsAt - now) / 1000.0),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Icon(
                painterResource(
                    if (sleep != null) CoreR.drawable.ic_moon_filled else CoreR.drawable.ic_moon
                ),
                contentDescription = null,
            )
        }
    }
}

/**
 * A button in the speed sheet: [filled] in the accent for one that's on, or else tonal. Square for
 * JRWI audio, round for a TubeArchivist video.
 */
@Composable
private fun PlayerButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = look.buttonShape,
        color = if (filled) look.button else look.tonal,
        contentColor = if (filled) look.onButton else look.onTonal,
        modifier = modifier.size(BUTTON_SIZE).alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = contentDescription)
        }
    }
}

/** A button in the quiet row at the bottom: muted, and in the accent while [on]. */
@Composable
private fun QuietButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    on: Boolean = false,
) {
    val look = LocalPlayerLook.current
    IconButton(onClick = onClick) {
        Icon(
            painterResource(icon),
            contentDescription = contentDescription,
            tint = if (on) look.accent else look.muted,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A round arrow with how many seconds it goes, turned the other way to go forward. */
@Composable
private fun SeekIcon(seconds: Int, forward: Boolean, size: Dp = 24.dp) {
    val color = LocalPlayerLook.current.text
    Box(contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_rotate_ccw),
            contentDescription =
                stringResource(
                    if (forward) CoreR.string.jrwi_player_forward
                    else CoreR.string.jrwi_player_back,
                    seconds,
                ),
            tint = color,
            modifier = Modifier.size(size).graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            text = seconds.toString(),
            color = color,
            fontSize = (size.value * 0.27f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The phone's clock for counting down, read every second while [running]. */
@Composable
private fun rememberTicker(running: Boolean) =
    produceState(SystemClock.elapsedRealtime(), running) {
        value = SystemClock.elapsedRealtime()
        while (running) {
            delay(TICK_MILLIS)
            value = SystemClock.elapsedRealtime()
        }
    }

/** The speed: a step down or up, a bar, and the usual speeds to pick, as storii has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedSheet(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val look = LocalPlayerLook.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = look.sheet) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(CoreR.string.jrwi_player_speed),
                style = MaterialTheme.typography.titleMedium,
                color = look.text,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            ) {
                PlayerButton(
                    icon = CoreR.drawable.ic_minus_fat,
                    contentDescription = null,
                    onClick = { onSpeed(roundSpeed(speed - SPEED_STEP)) },
                    enabled = speed > AudioPlayer.MIN_SPEED,
                )
                Text(
                    text = speedLabel(speed),
                    style = MaterialTheme.typography.headlineMedium,
                    color = look.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(110.dp),
                )
                PlayerButton(
                    icon = CoreR.drawable.ic_plus,
                    contentDescription = null,
                    onClick = { onSpeed(roundSpeed(speed + SPEED_STEP)) },
                    enabled = speed < AudioPlayer.MAX_SPEED,
                )
            }
            // Moved with the finger, and set once it's let go
            var held by remember { mutableFloatStateOf(-1f) }
            Slider(
                value = if (held >= 0f) held else speed,
                onValueChange = { held = roundSpeed(it) },
                onValueChangeFinished = {
                    if (held >= 0f) onSpeed(held)
                    held = -1f
                },
                valueRange = AudioPlayer.MIN_SPEED..AudioPlayer.MAX_SPEED,
                steps =
                    ((AudioPlayer.MAX_SPEED - AudioPlayer.MIN_SPEED) / SPEED_STEP).roundToInt() - 1,
                colors =
                    SliderDefaults.colors(
                        thumbColor = look.accent,
                        activeTrackColor = look.accent,
                        inactiveTrackColor = look.track,
                        activeTickColor = look.onAccent.copy(alpha = 0.3f),
                        inactiveTickColor = look.muted.copy(alpha = 0.3f),
                    ),
            )
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(
                        MaterialTheme.spacings.small,
                        Alignment.CenterHorizontally,
                    ),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SPEED_PRESETS.forEach { preset ->
                    Choice(
                        text = speedLabel(preset),
                        selected = speed == preset,
                        onClick = { onSpeed(preset) },
                    )
                }
            }
        }
    }
}

/**
 * The sleep timer: a few lengths to pick or the end of the episode, or once it's set, the time left
 * on it, moving it by a few minutes, and turning it off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepSheet(
    state: AudioState,
    onSleepIn: (Int) -> Unit,
    onSleepAtEnd: () -> Unit,
    onAdd: (Int) -> Unit,
    onOff: () -> Unit,
    onDismiss: () -> Unit,
) {
    val look = LocalPlayerLook.current
    val sleep = state.sleep
    val endsAt = sleep?.endsAtMs
    val now by rememberTicker(running = endsAt != null)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = look.sheet) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(CoreR.string.jrwi_player_sleep),
                style = MaterialTheme.typography.titleMedium,
                color = look.text,
            )
            when {
                endsAt != null -> {
                    Text(
                        text = formatDuration(max(0L, endsAt - now) / 1000.0),
                        style = MaterialTheme.typography.displaySmall,
                        color = look.text,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)
                    ) {
                        SLEEP_STEPS.forEach { minutes ->
                            TextButton(onClick = { onAdd(minutes) }) {
                                Text(
                                    text =
                                        (if (minutes > 0) "+" else "−") +
                                            stringResource(
                                                CoreR.string.jrwi_player_minutes,
                                                abs(minutes),
                                            ),
                                    color = look.button,
                                )
                            }
                        }
                    }
                    OffButton(onOff)
                }
                sleep?.atEnd == true -> {
                    Text(
                        text = stringResource(CoreR.string.jrwi_player_sleep_at_end),
                        color = look.text,
                    )
                    OffButton(onOff)
                }
                else -> {
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                MaterialTheme.spacings.small,
                                Alignment.CenterHorizontally,
                            ),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SLEEP_PRESETS.forEach { minutes ->
                            Choice(
                                text = stringResource(CoreR.string.jrwi_player_minutes, minutes),
                                selected = false,
                                onClick = { onSleepIn(minutes) },
                            )
                        }
                        Choice(
                            text = stringResource(CoreR.string.jrwi_player_sleep_end),
                            selected = false,
                            onClick = onSleepAtEnd,
                        )
                    }
                }
            }
        }
    }
}

/** Turns the sleep timer off: the archiver's outlined button, or the app's. */
@Composable
private fun OffButton(onClick: () -> Unit) {
    if (LocalPlayerLook.current.jrwi) {
        OutlinedButton(
            onClick = onClick,
            shape = JrwiShape,
            border = JrwiGhostBorder,
            colors = jrwiGhostButtonColors(),
        ) {
            Text(stringResource(CoreR.string.jrwi_player_sleep_off))
        }
    } else {
        OutlinedButton(onClick = onClick) {
            Text(stringResource(CoreR.string.jrwi_player_sleep_off))
        }
    }
}

/** One of a few choices, as pills: in the accent when it's the one picked. */
@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        shape = look.buttonShape,
        color = if (selected) look.button else look.tonal,
        contentColor = if (selected) look.onButton else look.onTonal,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** How far through it is, from 0 to 1. */
private fun AudioState.fraction(): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** What's left, in the time it takes at the speed it plays at. */
private fun AudioState.leftAtSpeedMs(): Long =
    (max(0L, durationMs - positionMs) / speed.toDouble()).toLong()

/** Such as 1.25×. */
private fun speedLabel(speed: Float): String =
    "%.2f".format(java.util.Locale.ROOT, speed).trimEnd('0').trimEnd('.') + "×"

private fun roundSpeed(speed: Float): Float =
    ((speed / SPEED_STEP).roundToInt() * SPEED_STEP)
        .coerceIn(AudioPlayer.MIN_SPEED, AudioPlayer.MAX_SPEED)
        .let { (it * 100).roundToInt() / 100f }

private val PLAYER_TOP_INSETS
    @Composable get() = WindowInsets.statusBars.union(WindowInsets.displayCutout)

private val BUTTON_SIZE = 48.dp
private const val DISABLED_ALPHA = 0.38f

// The seek bar, as thin as Spotify's, with a small thumb that grows while it's held
private val TRACK_HEIGHT = 4.dp
private val THUMB = 12.dp
private val THUMB_HELD = 16.dp
private val SLIDER_HEIGHT = 28.dp

// The page's tint from the episode's picture: how strong at the top, how far down it reaches
private const val ARTWORK_TINT = 0.45f
private const val ARTWORK_REACH = 0.75f
private const val ARTWORK_SAMPLE = 64
private const val ARTWORK_FADE_MS = 600

// Lower than this, a screen held sideways has the transcript beside the buttons
private val SIDE_BY_SIDE_HEIGHT = 560.dp

// How long the transcript takes to come in, and the picture to go
private const val TRANSCRIPT_IN_MS = 320
private const val TRANSCRIPT_OUT_MS = 200

// Behind the transcript's lines, as the web app's .transcript
private val TranscriptBackground = Color.Black.copy(alpha = 0.18f)
private const val SPEED_STEP = 0.05f
private val SPEED_PRESETS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SLEEP_PRESETS = listOf(5, 10, 15, 30, 45, 60, 90)
private val SLEEP_STEPS = listOf(-5, 5, 15)
private const val TICK_MILLIS = 1000L
private const val OPEN_SWIPE_DP = 32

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
