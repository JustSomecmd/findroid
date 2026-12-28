package dev.jdtech.jellyfin.presentation.audio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.audio.AudioEpisode
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.skipLabel
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.jrwi.JRWI_BAR_HEIGHT
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiScaffold
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTranscriptLines
import dev.jdtech.jellyfin.presentation.jrwi.jrwiUrl
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerIcon
import dev.jdtech.jellyfin.presentation.player.PlayerLookTheme
import dev.jdtech.jellyfin.presentation.player.PlayingCommentList
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.SleepSheet
import dev.jdtech.jellyfin.presentation.player.SpeedSheet
import dev.jdtech.jellyfin.presentation.player.WayBackOffer
import dev.jdtech.jellyfin.presentation.player.icon
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.pictureColor
import dev.jdtech.jellyfin.settings.domain.PlayerButton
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
    val accentControls by viewModel.accentControls.collectAsStateWithLifecycle()
    // The end of the bar shows the time left, or with a tap the whole length
    var showLength by rememberSaveable { mutableStateOf(false) }
    // The transcript or the comments in the picture's place, for what has them; one at a time
    var openPanel by rememberSaveable { mutableStateOf<SidePanel?>(null) }
    val transcriptPost = state.transcriptPostId
    val commentSource = state.commentSource
    val panel = openPanel?.takeIf {
        when (it) {
            SidePanel.TRANSCRIPT -> transcriptPost != null
            SidePanel.COMMENTS -> commentSource != null
        }
    }
    fun toggle(which: SidePanel) {
        openPanel = if (panel == which) null else which
    }
    // Out here, so closing the comments doesn't lose the place in them
    val commentsState = remember(commentSource) { LazyListState() }
    val episode = state.episode

    PlayerLookTheme(state.style) {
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
                    sleep = player.sleep,
                    rewind = player.rewind,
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
                        Text(stringResource(segment.skipLabel))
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
                        accented = accentControls,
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
                            icon = PlayerButton.TRANSCRIPT.icon,
                            contentDescription =
                                stringResource(
                                    if (panel == SidePanel.TRANSCRIPT)
                                        CoreR.string.jrwi_transcript_hide
                                    else CoreR.string.jrwi_transcript_show
                                ),
                            on = panel == SidePanel.TRANSCRIPT,
                            onClick = { toggle(SidePanel.TRANSCRIPT) },
                        )
                    }
                    if (commentSource != null) {
                        QuietButton(
                            icon = PlayerButton.COMMENTS.icon,
                            contentDescription =
                                stringResource(
                                    if (panel == SidePanel.COMMENTS) CoreR.string.comments_hide
                                    else CoreR.string.comments_show
                                ),
                            on = panel == SidePanel.COMMENTS,
                            onClick = { toggle(SidePanel.COMMENTS) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    QuietButton(
                        icon = PlayerIcon(CoreR.drawable.ic_list_end),
                        contentDescription = stringResource(CoreR.string.play_queue),
                        onClick = onOpenQueue,
                    )
                    if (state.hasNext) {
                        QuietButton(
                            icon = PlayerIcon(CoreR.drawable.ic_skip_forward),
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
                val commentsBox: @Composable (Modifier) -> Unit = { boxModifier ->
                    if (commentSource != null) {
                        PlayingCommentList(
                            source = commentSource,
                            comments = viewModel.comments,
                            listState = commentsState,
                            times =
                                remember(state.durationMs) {
                                    TimeLinks(state.durationMs, player.wayBack::jumpTo)
                                },
                            modifier =
                                boxModifier
                                    .clip(look.pictureShape)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant,
                                        look.pictureShape,
                                    )
                                    .background(TranscriptBackground),
                        )
                    }
                }
                // The picture, or the transcript or comments in its place, fills the space the
                // buttons leave;
                // the buttons stay as they are whichever shows, so nothing under it moves
                val picture: @Composable (Modifier) -> Unit = { areaModifier ->
                    AnimatedContent(
                        targetState = panel,
                        transitionSpec = {
                            if (targetState != null) {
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
                    ) { shown ->
                        when (shown) {
                            SidePanel.TRANSCRIPT -> transcriptBox(Modifier.fillMaxSize())
                            SidePanel.COMMENTS -> commentsBox(Modifier.fillMaxSize())
                            null ->
                                FittedArtwork(
                                    path = state.picture,
                                    loading = state.loading,
                                    modifier = Modifier.fillMaxSize(),
                                )
                        }
                    }
                }
                val media: @Composable (Modifier) -> Unit = { areaModifier ->
                    Box(modifier = areaModifier) {
                        picture(Modifier.fillMaxSize())
                        // Over its foot, so nothing moves as this comes and goes
                        WayBackOffer(
                            wayBack = player.wayBack,
                            shape = look.buttonShape,
                            modifier =
                                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        )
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
                val question by player.whereToNext.question.collectAsStateWithLifecycle()
                AnimatedVisibility(
                    visible = question != null,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .padding(MaterialTheme.spacings.medium)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth(),
                ) {
                    var shown by remember { mutableStateOf(question) }
                    question?.let { shown = it }
                    shown?.let { asked ->
                        WhereToNextCard(
                            question = asked,
                            onPick = player::goOn,
                            onCancel = player.whereToNext::close,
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
                timer = state.sleep,
                onMinutes = {
                    player.sleep.setMinutes(it)
                    sleepOpen = false
                },
                onAtEnd = {
                    player.sleep.setAtEnd()
                    sleepOpen = false
                },
                onAdd = player.sleep::addMinutes,
                rewind = player.rewind,
                onRewind = {
                    player.rewind.back(playOn = true)
                    sleepOpen = false
                },
                onOff = {
                    player.sleep.cancel()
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

// How long the transcript takes to come in, and the picture to go
private const val TRANSCRIPT_IN_MS = 320
private const val TRANSCRIPT_OUT_MS = 200

// Behind the transcript's lines, as the web app's .transcript
private val TranscriptBackground = Color.Black.copy(alpha = 0.18f)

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
