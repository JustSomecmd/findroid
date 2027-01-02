package dev.jdtech.jellyfin

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as Media3R
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.databinding.ActivityPlayerBinding
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.EndScreen
import dev.jdtech.jellyfin.player.local.domain.Marking
import dev.jdtech.jellyfin.player.local.domain.NextQuestion
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayingComments
import dev.jdtech.jellyfin.player.local.presentation.ItemPage
import dev.jdtech.jellyfin.player.local.presentation.PlayerEvents
import dev.jdtech.jellyfin.player.local.presentation.PlayerUiState
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.presentation.components.PlayedDownloadPopup
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTranscriptLines
import dev.jdtech.jellyfin.presentation.jrwi.LocalJrwiBaseUrl
import dev.jdtech.jellyfin.presentation.player.BarButton
import dev.jdtech.jellyfin.presentation.player.ControlsFade
import dev.jdtech.jellyfin.presentation.player.EndScreenActions
import dev.jdtech.jellyfin.presentation.player.EndScreenOver
import dev.jdtech.jellyfin.presentation.player.ICON_SIZE
import dev.jdtech.jellyfin.presentation.player.MarkingBand
import dev.jdtech.jellyfin.presentation.player.MarkingPill
import dev.jdtech.jellyfin.presentation.player.NextCards
import dev.jdtech.jellyfin.presentation.player.PictureMeanwhile
import dev.jdtech.jellyfin.presentation.player.PlayerButtonBar
import dev.jdtech.jellyfin.presentation.player.PlayerButtonState
import dev.jdtech.jellyfin.presentation.player.PlayerControlsState
import dev.jdtech.jellyfin.presentation.player.PlayerIcon
import dev.jdtech.jellyfin.presentation.player.PlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerLookTheme
import dev.jdtech.jellyfin.presentation.player.PlayerMenuLine
import dev.jdtech.jellyfin.presentation.player.PlayerSheet
import dev.jdtech.jellyfin.presentation.player.PlayerSheetHost
import dev.jdtech.jellyfin.presentation.player.PlayerSidePanel
import dev.jdtech.jellyfin.presentation.player.PlayerUpNext
import dev.jdtech.jellyfin.presentation.player.PlayerUpNextActions
import dev.jdtech.jellyfin.presentation.player.PlayerUpNextPanel
import dev.jdtech.jellyfin.presentation.player.PlayingCommentList
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.SidePanelRoom
import dev.jdtech.jellyfin.presentation.player.SleepBarLayout
import dev.jdtech.jellyfin.presentation.player.SleepMark
import dev.jdtech.jellyfin.presentation.player.SleepPins
import dev.jdtech.jellyfin.presentation.player.SmallNext
import dev.jdtech.jellyfin.presentation.player.SmallNextOver
import dev.jdtech.jellyfin.presentation.player.SmallWindow
import dev.jdtech.jellyfin.presentation.player.TopBarAlone
import dev.jdtech.jellyfin.presentation.player.WayBackOffer
import dev.jdtech.jellyfin.presentation.player.applyLook
import dev.jdtech.jellyfin.presentation.player.overVideo
import dev.jdtech.jellyfin.presentation.player.playerLook
import dev.jdtech.jellyfin.presentation.player.popPlayPauseWhenPressed
import dev.jdtech.jellyfin.presentation.player.state
import dev.jdtech.jellyfin.presentation.player.switchTimeWhenTapped
import dev.jdtech.jellyfin.presentation.player.title
import dev.jdtech.jellyfin.presentation.theme.AppTheme
import dev.jdtech.jellyfin.presentation.theme.appColorScheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalTaBaseUrl
import dev.jdtech.jellyfin.presentation.tube.TaImage
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.PlayerButton
import dev.jdtech.jellyfin.settings.domain.PlayerButtonLayout
import dev.jdtech.jellyfin.settings.domain.PlayerButtonPlacement
import dev.jdtech.jellyfin.settings.domain.placedAt
import dev.jdtech.jellyfin.utils.AsideWhileScrubbing
import dev.jdtech.jellyfin.utils.ChapterScrubListener
import dev.jdtech.jellyfin.utils.PlayerGestureHelper
import dev.jdtech.jellyfin.utils.PreviewScrubListener
import java.lang.ref.WeakReference
import java.util.UUID
import javax.inject.Inject
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

@AndroidEntryPoint
class PlayerActivity : BasePlayerActivity() {

    @Inject lateinit var appPreferences: AppPreferences

    @Inject lateinit var audioPlayer: AudioPlayer

    @Inject lateinit var jrwiTranscripts: JrwiTranscripts
    @Inject lateinit var playingComments: PlayingComments

    lateinit var binding: ActivityPlayerBinding
    private var playerGestureHelper: PlayerGestureHelper? = null

    // Whether Up next, the play queue and the playlist being played, is slid open over the player
    private var upNextOpen by mutableStateOf(false)

    // In picture-in-picture, which leaves out the popup asking about played downloads
    private var inPip by mutableStateOf(false)

    @Inject lateinit var playedDownloads: PlayedDownloads
    @Inject lateinit var overOtherApps: PlayedDownloadOverApps

    // What's open beside the video, a JRWI episode's transcript or the comments, and the room for
    // it
    private var sidePanel by mutableStateOf<SidePanel?>(null)
    private val panelRoom by lazy { SidePanelRoom(binding.root) }

    // The screen lock: the gestures and the panel beside the video take nothing while it's on
    private var controlsLocked by mutableStateOf(false)

    // What's open over the video: the menu, or one of the lists it and the buttons open
    private var sheet by mutableStateOf<PlayerSheet?>(null)

    // Whether the screen is taller than wide
    private var upright by mutableStateOf(false)

    // The player's colours, for its views and for all it opens. Set by [followLook] alone
    private val appColors by lazy {
        appColorScheme(
            context = this,
            dark = true,
            dynamicColor = appPreferences.getValue(appPreferences.dynamicColors),
            accent = appPreferences.getValue(appPreferences.accentColor),
        )
    }
    private var look by mutableStateOf<PlayerLook?>(null)

    // The accent on the buttons and what's on, or null while the settings leave it off
    private val controlsAccent: ComposeColor?
        get() = look?.accent.takeIf { accentControls }

    private val accentControls by lazy {
        appPreferences.getValue(appPreferences.playerAccentControls)
    }

    // Where the settings put each button
    private val buttonLayout by lazy {
        PlayerButtonLayout.parse(appPreferences.getValue(appPreferences.playerButtons))
    }

    override val viewModel: PlayerViewModel by viewModels()

    override fun isBackgroundPlaybackEnabled(): Boolean =
        appPreferences.getValue(appPreferences.playerBackgroundPlayback)

    // Switched with the rotate button; the player starts in landscape
    private var portraitMode = false

    private fun playerOrientation(): Int =
        if (portraitMode) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    private var previewScrubListener: PreviewScrubListener? = null

    private var chapterScrubListener: ChapterScrubListener? = null

    private var skipButtonTimeoutExpired: Boolean = true
    private var hasCurrentSegment: Boolean = false

    private val controlsFade by lazy { ControlsFade(binding.playerView) }
    private lateinit var skipSegmentButton: Button
    private lateinit var nextCards: NextCards
    private val topBarAlone by lazy { TopBarAlone(binding.playerView) }

    // Where the video's picture ends, in pixels from the top of the player
    private var pictureFoot by mutableIntStateOf(0)

    private val smallWindow by lazy {
        SmallWindow(
            activity = this,
            playerView = binding.playerView,
            withButtons = backgroundPlayback,
            onPlay = {
                viewModel.touched()
                viewModel.player.play()
            },
            onPause = {
                viewModel.touched()
                viewModel.player.pause()
            },
            onToBackground = {
                // Closes the window; the player keeps going in the background
                continueInBackgroundAfterPip = true
                moveTaskToBack(true)
            },
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val skipButtonTimeout = Runnable {
        if (!binding.playerView.isControllerFullyVisible) {
            skipSegmentButton.isVisible = false
            skipButtonTimeoutExpired = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val itemId = UUID.fromString(intent.extras!!.getString("itemId"))
        val itemKind = intent.extras!!.getString("itemKind")
        val startFromBeginning = intent.extras!!.getBoolean("startFromBeginning")

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        addUpNextPanel()
        addSidePanel()
        addPlayedDownloadPopup()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.playerView.player = viewModel.player
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                onControllerVisibilityChanged(visibility)
            }
        )

        val playerControls = binding.playerView.findViewById<View>(R.id.player_controls)
        val lockedControls = binding.playerView.findViewById<View>(R.id.locked_player_view)

        configureInsets(playerControls)
        configureInsets(lockedControls)
        val offers = binding.playerView.findViewById<View>(R.id.offers)
        liftWithControls(offers)

        if (appPreferences.getValue(appPreferences.playerGestures)) {
            playerGestureHelper =
                PlayerGestureHelper(
                    appPreferences,
                    this,
                    binding.playerView,
                    getSystemService(AUDIO_SERVICE) as AudioManager,
                    isLocked = { controlsLocked },
                )
        }

        binding.playerView.findViewById<View>(R.id.back_button).setOnClickListener {
            finishPlayback()
        }

        val videoNameTextView = binding.playerView.findViewById<TextView>(R.id.video_name)
        val videoSubtitleTextView = binding.playerView.findViewById<TextView>(R.id.video_subtitle)
        binding.playerView.findViewById<View>(R.id.video_title_area).setOnClickListener {
            openItemPage()
        }

        skipSegmentButton = binding.playerView.findViewById(R.id.btn_skip_segment)
        binding.playerView.findViewById<View>(R.id.btn_unlock).setOnClickListener {
            lockControls(false)
        }
        nextCards =
            NextCards(
                binding.playerView,
                onPlayNext = viewModel::playNextNow,
                onCancelNext = viewModel::cancelUpNext,
                onPick = viewModel::goOn,
                onStopHere = viewModel::stopHere,
            )

        // Sits between the picture and the controls
        val audioOnlyOverlay =
            binding.playerView.overlayFrameLayout?.let { overlay ->
                layoutInflater.inflate(R.layout.player_audio_only_overlay, overlay, false).also {
                    overlay.addView(it)
                }
            }

        val pictureMeanwhile =
            PictureMeanwhile(
                binding.playerView.findViewById(R.id.picture_meanwhile),
                viewModel.player,
            )

        val shade =
            View(this).apply {
                setBackgroundColor(Color.BLACK)
                alpha = 0f
            }
        binding.playerView.overlayFrameLayout?.addView(shade)
        lifecycleScope.launch { followDimming(shade) }

        addButtons()
        addSheets()
        addEndScreen()
        lifecycleScope.launch { followEndScreens(offers) }
        binding.playerView.popPlayPauseWhenPressed()
        binding.playerView.switchTimeWhenTapped(appPreferences)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { followLook() }
                launch {
                    viewModel.uiState.collect { uiState ->
                        uiState.apply {
                            // Title, with the channel or show under it
                            videoNameTextView.text = currentItemTitle
                            videoSubtitleTextView.text = currentItemSubtitle
                            videoSubtitleTextView.isVisible = !currentItemSubtitle.isNullOrBlank()

                            // Media segment
                            currentSegment?.let { segment ->
                                // Skip Button - text
                                skipSegmentButton.text = getString(currentSkipButtonStringRes)
                                // Skip Button - visibility
                                // What comes next is asked in its place, and playing the next
                                // one now does what it would
                                skipSegmentButton.isVisible =
                                    !isInPictureInPictureMode &&
                                        upNext == null &&
                                        viewModel.whereToNext.question.value == null
                                if (skipSegmentButton.isVisible) {
                                    skipButtonTimeoutExpired = false
                                    handler.removeCallbacks(skipButtonTimeout)
                                    handler.postDelayed(
                                        skipButtonTimeout,
                                        viewModel.skipButtonSeconds * 1000,
                                    )
                                }
                                // Skip Button - onClick
                                skipSegmentButton.setOnClickListener {
                                    viewModel.skipSegment(segment)
                                    skipSegmentButton.isVisible = false
                                }
                            } ?: run { skipSegmentButton.isVisible = false }
                            hasCurrentSegment = currentSegment != null

                            nextCards.show(upNext)

                            // Trickplay
                            previewScrubListener?.let { it.currentTrickplay = currentTrickplay }
                            chapterScrubListener?.chapters = currentChapters

                            playerGestureHelper?.let {
                                it.currentTrickplay = currentTrickplay
                                it.zoom.follow(viewModel.player.currentMediaItem?.mediaId)
                            }

                            // Chapters
                            val playerControlView =
                                findViewById<PlayerControlView>(R.id.exo_controller)
                            if (currentChapters.isNotEmpty()) {
                                val numOfChapters = currentChapters.size
                                playerControlView.setExtraAdGroupMarkers(
                                    LongArray(numOfChapters) { index ->
                                        currentChapters[index].startPosition
                                    },
                                    BooleanArray(numOfChapters) { false },
                                )
                            } else {
                                playerControlView.setExtraAdGroupMarkers(null, null)
                            }

                            if (sidePanel?.let(::canOpen) == false) closeSidePanel()

                        }
                    }
                }

                launch {
                    combine(
                            viewModel.pictureReturns,
                            viewModel.uiState.map { it.isAudioOnly },
                        ) { returns, soundOnly ->
                            soundOnly && !returns
                        }
                        .distinctUntilChanged()
                        .collect { audioOnlyOverlay?.isVisible = it }
                }

                launch {
                    combine(
                            viewModel.pictureReturns,
                            viewModel.uiState.map { it.currentTrickplay }.distinctUntilChanged(),
                            ::Pair,
                        )
                        .collect { (returns, pictures) ->
                            if (returns) pictureMeanwhile.show(pictures)
                            else pictureMeanwhile.hide()
                        }
                }

                launch {
                    viewModel.whereToNext.question.collect { question ->
                        nextCards.show(question)
                        if (question != null) skipSegmentButton.isVisible = false
                    }
                }

                if (!backgroundPlayback) {
                    launchPlaybackLoops(this)
                }
            }
        }

        // Also while the player isn't on screen, as when the next episode goes on in the audio
        // player
        lifecycleScope.launch { viewModel.events.collect(::onEvent) }
        lifecycleScope.launch {
            // Over, the last of it may still be loading, but nobody waits for that
            viewModel.isOver.collect { over ->
                binding.playerView.setShowBuffering(
                    if (over) PlayerView.SHOW_BUFFERING_NEVER else PlayerView.SHOW_BUFFERING_ALWAYS
                )
            }
        }

        // With background playback, progress keeps being saved and intros keep being skipped
        // while the screen is off
        if (backgroundPlayback) {
            launchPlaybackLoops(lifecycleScope)
        }

        updateOrientationLayout(
            resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        )

        // Set marker color
        val timeBar = binding.playerView.findViewById<DefaultTimeBar>(R.id.exo_progress)
        timeBar.setAdMarkerColor(Color.WHITE)
        // As wide as the bar, and beside what shows over it while it's dragged
        val progressArea = binding.playerView.findViewById<SleepBarLayout>(R.id.progress_area)
        val sleepPins =
            SleepPins(
                viewModel.sleep,
                viewModel.rewind,
                onTurnedOff = { toast(PlayerR.string.player_sleep_cancelled) },
            )
        progressArea.pins = sleepPins
        progressArea.inset = TIME_BAR_INSET.value * resources.displayMetrics.density
        // The controls stay while one of the sleep timer's marks is held, and what's offered over
        // the video makes room for it, as for what shows over the bar while that's dragged
        val hideAfterMs = binding.playerView.controllerShowTimeoutMs
        progressArea.onHolding = { holding ->
            binding.playerView.controllerShowTimeoutMs = if (holding) 0 else hideAfterMs
            offers.isInvisible = holding
        }
        timeBar.addListener(AsideWhileScrubbing(offers))

        binding.playerView.findViewById<ComposeView>(R.id.sleep_mark).setPlayerContent {
            // As the bar has it, whichever way the language reads
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MarkingBand(
                    marker = viewModel.marker,
                    positionMs = { viewModel.player.currentPosition },
                    durationMs = { viewModel.player.duration },
                    inset = TIME_BAR_INSET,
                    modifier = Modifier.fillMaxSize(),
                )
                SleepMark(
                    sleepPins,
                    inset = TIME_BAR_INSET,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        binding.playerView.findViewById<ComposeView>(R.id.way_back).setPlayerContent {
            if (!inPip) {
                Column(horizontalAlignment = Alignment.End) {
                    WayBackOffer(viewModel.wayBack, CircleShape, Modifier.padding(bottom = 8.dp))
                    if (!controlsLocked) {
                        MarkingPill(
                            marked = it.marked,
                            marker = viewModel.marker,
                            onEnd = ::markSegment,
                            onList = { sheet = PlayerSheet.SEGMENTS },
                            shape = CircleShape,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
            }
        }

        // The chapter's name over the bar while it's dragged, with or without trickplay pictures
        chapterScrubListener =
            ChapterScrubListener(
                binding.playerView.findViewById(R.id.chapter_note),
                progressArea,
                progressArea.inset,
                viewModel.player,
            )
        timeBar.addListener(chapterScrubListener!!)

        if (appPreferences.getValue(appPreferences.playerTrickplay)) {
            val imagePreview = binding.playerView.findViewById<ImageView>(R.id.image_preview)
            previewScrubListener =
                PreviewScrubListener(
                    imagePreview,
                    progressArea,
                    progressArea.inset,
                    viewModel.player,
                )

            timeBar.addListener(previewScrubListener!!)
        }

        smallWindow.listen()

        if (intent.getBooleanExtra(EXTRA_SHOW_VIDEO, false)) viewModel.preferVideo()
        viewModel.initializePlayer(
            itemId = itemId,
            itemKind = itemKind ?: "",
            startFromBeginning = startFromBeginning,
            startPositionMs = intent.extras?.getLong("position", 0L),
            leftAtMs = intent.getLongExtra(EXTRA_LEFT_AT, 0L),
            taPlaylistId = intent.extras?.getString("taPlaylistId"),
        )
        audioPlayer.takeSleepForVideo()?.let(viewModel.rewind::takeOver)
        hideSystemUI()
    }

    private suspend fun onEvent(event: PlayerEvents) {
        when (event) {
            is PlayerEvents.NavigateBack -> finishPlayback(byItself = true)
            is PlayerEvents.ContinueInAudio -> continueInAudio(event.postId)
            is PlayerEvents.SleepTimerPaused ->
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    sayPausedAsleep(event.rewoundMinutes)
                }
            is PlayerEvents.CaughtUp ->
                Toast.makeText(
                        this,
                        getString(
                            PlayerR.string.player_caught_up,
                            DateUtils.formatElapsedTime(event.positionMs / 1000),
                        ),
                        Toast.LENGTH_LONG,
                    )
                    .show()
            // Nothing left to watch here, in the PiP window too. Away from the player, it closes
            // once it's back, so it's clear why
            is PlayerEvents.FinishedElsewhere ->
                lifecycle.withStarted {
                    toast(PlayerR.string.player_finished_elsewhere, Toast.LENGTH_LONG)
                    finishPlayback()
                }
            is PlayerEvents.IsPlayingChanged -> {
                if (event.isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                val pipGesture = appPreferences.getValue(appPreferences.playerPipGesture)
                // Also keeps the play/pause button in the PiP window current
                if (pipGesture || (backgroundPlayback && smallWindow.isSupported)) {
                    smallWindow.update(opensItself = pipGesture && event.isPlaying)
                }
            }
        }
    }

    /** Reports progress to the server and checks for skippable segments while playing. */
    private fun launchPlaybackLoops(scope: CoroutineScope) {
        scope.launch {
            while (true) {
                viewModel.updatePlaybackProgress()
                delay(5000L)
            }
        }

        // Shows the next video, and counts down to it, near the end of each one
        scope.launch {
            while (true) {
                viewModel.updateUpNext()
                delay(500L)
            }
        }

        if (viewModel.checksSegments) {
            scope.launch {
                while (true) {
                    viewModel.updateCurrentSegment()
                    delay(viewModel.nextSegmentLookInMs())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        // Brought back from the background as the app opened, to carry on in a small window
        if (intent.getBooleanExtra(EXTRA_REOPEN_IN_PIP, false)) {
            enterPipOnResume = true
            return
        }

        // Tapping the playback notification only brings the player back
        val itemIdString = intent.extras?.getString("itemId") ?: return
        setIntent(intent)

        val itemId = UUID.fromString(itemIdString)
        val itemKind = intent.extras!!.getString("itemKind")
        val startFromBeginning = intent.extras!!.getBoolean("startFromBeginning")

        if (intent.getBooleanExtra(EXTRA_SHOW_VIDEO, false)) viewModel.preferVideo()
        viewModel.initializePlayer(
            itemId = itemId,
            itemKind = itemKind ?: "",
            startFromBeginning = startFromBeginning,
            startPositionMs = intent.extras?.getLong("position", 0L),
            leftAtMs = intent.getLongExtra(EXTRA_LEFT_AT, 0L),
            taPlaylistId = intent.extras?.getString("taPlaylistId"),
        )
        audioPlayer.takeSleepForVideo()?.let(viewModel.rewind::takeOver)
    }

    /**
     * Goes on with only the sound in the app's audio player, from the same moment, and closes this
     * one. A JRWI episode plays its audio, archived or played through TubeArchivist, unless it
     * plays from a TubeArchivist playlist; a TubeArchivist video the rest of its playlist after it;
     * and any other video its sound.
     */
    private fun listenInAudioPlayer() {
        val page = viewModel.currentItemPage() ?: return
        val itemId =
            viewModel.player.currentMediaItem?.mediaId?.let {
                try {
                    UUID.fromString(it)
                } catch (_: IllegalArgumentException) {
                    null
                }
            } ?: return
        val position = viewModel.player.currentPosition
        viewModel.player.pause()
        // One card in Android's media controls for the one video: the video's session goes first,
        // and the audio player's card comes once Android has taken the video's down, so it takes
        // the place of what Android keeps of it rather than sitting beside it
        releaseSession()
        handedToAudio = true
        audioPlayer.takeOverMediaCard()
        when (page) {
            is ItemPage.Jrwi -> audioPlayer.playJrwiFromVideo(page.postId, itemId, position)
            is ItemPage.TubeArchivist ->
                audioPlayer.playTaVideoSound(
                    itemId = itemId,
                    videoId = page.videoId,
                    positionMs = position,
                    playlistId = page.playlistId,
                    jrwiItemId = page.jrwiItemId,
                )
            is ItemPage.Jellyfin ->
                audioPlayer.playVideoSound(
                    itemId = page.itemId,
                    kind = if (page.isEpisode) BaseItemKind.EPISODE else BaseItemKind.MOVIE,
                    videoId = null,
                    positionMs = position,
                    playlistId = null,
                )
        }
        viewModel.rewind.handOver()?.let(audioPlayer.rewind::takeOver)
        audioPlayer.requestOpen()
        finish()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_PORTRAIT)
        // The panel moves to the side or the bottom, once the screen has its new size
        if (sidePanel != null) panelRoom.screenTurned(stillOpen = { sidePanel != null })
    }

    /**
     * In portrait the screen is too narrow for the title and all buttons in one row, so the buttons
     * move to a second row with less space between them.
     */
    private fun updateOrientationLayout(portrait: Boolean) {
        val topBar = binding.playerView.findViewById<LinearLayout>(R.id.top_bar) ?: return
        val titleRow = binding.playerView.findViewById<View>(R.id.title_row)
        val buttonsScroll = binding.playerView.findViewById<View>(R.id.extra_buttons_scroll)

        topBar.orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        titleRow.layoutParams =
            (titleRow.layoutParams as LinearLayout.LayoutParams).apply {
                width = if (portrait) LinearLayout.LayoutParams.MATCH_PARENT else 0
                weight = if (portrait) 0f else 1f
            }
        buttonsScroll.layoutParams =
            (buttonsScroll.layoutParams as LinearLayout.LayoutParams).apply {
                gravity = Gravity.END
            }

        upright = portrait
        applyBackground()
    }

    /**
     * The optional buttons, in the bars the settings put them in and their order there. The
     * cogwheel comes last in the top bar, always: the menu also has the playback info. The bottom
     * bar's pill goes with its buttons.
     */
    private fun addButtons() {
        binding.playerView.findViewById<ComposeView>(R.id.top_buttons).setPlayerContent {
            PlayerButtonBar(
                buttons = buttonStates(buttonLayout.placedAt(PlayerButtonPlacement.TOP), it),
                accent = controlsAccent,
                padding = 16.dp,
                spacing = if (upright) 4.dp else 16.dp,
                onClick = ::onButton,
                onLongClick = ::onButtonHeld,
            ) {
                BarButton(onClick = { sheet = PlayerSheet.MENU }, padding = 16.dp) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_settings),
                        contentDescription = stringResource(PlayerR.string.player_menu),
                        tint = controlsAccent ?: ComposeColor.White,
                        modifier = Modifier.size(ICON_SIZE),
                    )
                }
            }
        }
        val pill = binding.playerView.findViewById<View>(R.id.bottom_buttons_scroll)
        pill.clipToOutline = true
        binding.playerView.findViewById<ComposeView>(R.id.bottom_buttons).setPlayerContent {
            // The bottom bar is slimmer, so its buttons are too
            val buttons = buttonStates(buttonLayout.placedAt(PlayerButtonPlacement.BOTTOM), it)
            SideEffect { pill.isInvisible = buttons.isEmpty() }
            PlayerButtonBar(
                buttons = buttons,
                accent = controlsAccent,
                padding = 12.dp,
                onClick = ::onButton,
                onLongClick = ::onButtonHeld,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    /** Those of [buttons] that have something to do now, as they are now. */
    @Composable
    private fun buttonStates(
        buttons: List<PlayerButton>,
        playing: PlayerUiState,
    ): List<PlayerButtonState> {
        val state = PlayerControlsState(playing, sidePanel, upright, smallWindow.isSupported)
        return buttons.mapNotNull { button -> key(button) { button.state(state) } }
    }

    /** What a press on [button] does, in a bar or in the menu. */
    private fun onButton(button: PlayerButton) {
        val state = viewModel.uiState.value
        when (button) {
            PlayerButton.PLAYLIST -> openUpNext()
            PlayerButton.AUTOPLAY -> {
                val on = !state.autoplay
                viewModel.setAutoplay(on)
                toast(
                    if (on) PlayerR.string.player_autoplay_on
                    else PlayerR.string.player_autoplay_off
                )
            }
            PlayerButton.LOOP -> {
                val on = !state.loopVideo
                viewModel.setLoopVideo(on)
                toast(if (on) PlayerR.string.player_loop_on else PlayerR.string.player_loop_off)
            }
            PlayerButton.LISTEN -> listenInAudioPlayer()
            PlayerButton.MARK_SEGMENT -> markSegment()
            PlayerButton.QUALITY -> sheet = PlayerSheet.QUALITY
            PlayerButton.SPEED -> sheet = PlayerSheet.SPEED
            // Turns captions on and off; holding it, or Captions in the menu, picks the track
            PlayerButton.SUBTITLES ->
                toast(
                    if (viewModel.tracks.toggleCaptions()) PlayerR.string.player_captions_on
                    else PlayerR.string.player_captions_off
                )
            PlayerButton.TRANSCRIPT -> toggleSidePanel(SidePanel.TRANSCRIPT)
            PlayerButton.COMMENTS -> toggleSidePanel(SidePanel.COMMENTS)
            PlayerButton.LOCK -> lockControls(true)
            PlayerButton.SLEEP_TIMER -> sheet = PlayerSheet.SLEEP_TIMER
            PlayerButton.PIP -> smallWindow.open()
            PlayerButton.AUDIO -> sheet = PlayerSheet.AUDIO_TRACK
            PlayerButton.CHAPTERS -> sheet = PlayerSheet.CHAPTERS
            PlayerButton.ROTATE -> {
                portraitMode = !portraitMode
                requestedOrientation = playerOrientation()
            }
        }
    }

    /** Marks where a part to skip starts, then where it ends, or opens the one playing now. */
    private fun markSegment() {
        if (!viewModel.marker.press()) toast(PlayerR.string.player_segment_too_short)
    }

    /** What holding [button] in a bar does, for the one that has more to it than a press. */
    private fun onButtonHeld(button: PlayerButton) {
        if (button == PlayerButton.SUBTITLES) sheet = PlayerSheet.CAPTIONS
    }

    private fun toast(@StringRes text: Int, length: Int = Toast.LENGTH_SHORT) =
        Toast.makeText(this, text, length).show()

    /** The sleep timer stopped the video, and went back [rewoundMinutes], 0 for not at all. */
    private fun sayPausedAsleep(rewoundMinutes: Int) {
        if (rewoundMinutes == 0) return toast(PlayerR.string.player_sleep_paused, Toast.LENGTH_LONG)
        val length =
            resources.getQuantityString(
                PlayerR.plurals.player_sleep_minutes,
                rewoundMinutes,
                rewoundMinutes,
            )
        val text = getString(PlayerR.string.player_sleep_paused_rewound, length)
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    /**
     * Has [shade], between the picture and the controls, darken the picture as the settings say
     * while a sleep timer is on, and once it has stopped the video until that plays again. Not in
     * the small window, over whatever else is being done.
     */
    private suspend fun followDimming(shade: View) {
        combine(
                viewModel.sleep.asleep,
                appPreferences.observe(appPreferences.sleepDim),
                snapshotFlow { inPip },
            ) { asleep, percent, small ->
                if (asleep && !small) (percent?.toIntOrNull() ?: 0) / 100f else 0f
            }
            .distinctUntilChanged()
            .collect { alpha -> shade.animate().alpha(alpha).setDuration(DIM_MS) }
    }

    /**
     * Locks the screen's controls away, all but the button that unlocks them, or brings them back.
     */
    private fun lockControls(locked: Boolean) {
        controlsLocked = locked
        binding.playerView.findViewById<View>(R.id.player_controls).isVisible = !locked
        binding.playerView.findViewById<View>(R.id.locked_player_view).isVisible = locked
        requestedOrientation =
            if (locked) ActivityInfo.SCREEN_ORIENTATION_LOCKED else playerOrientation()
    }

    /** What shows once a video is over, over its picture and under the controls' top bar. */
    private fun addEndScreen() {
        binding.playerView
            .findViewById<View>(Media3R.id.exo_content_frame)
            .addOnLayoutChangeListener { _, _, _, _, foot, _, _, _, _ -> pictureFoot = foot }
        val actions =
            EndScreenActions(
                onStillWatching = viewModel.endScreens::stillWatching,
                onStop = viewModel::stopHere,
                onPick = viewModel::playMore,
                onStopTimer = viewModel.endScreens::stopTimer,
                onPutAway = {
                    viewModel.putMoreAway()
                    // After the top bar has gone
                    binding.playerView.post { binding.playerView.showController() }
                },
            )
        binding.playerView.findViewById<ComposeView>(R.id.end_screen).setPlayerContent {
            val screen by viewModel.endScreens.shown.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalTaBaseUrl provides viewModel.taBaseUrl) {
                EndScreenOver(screen.takeIf { !inPip }, pictureFoot, actions)
                val question by viewModel.whereToNext.question.collectAsStateWithLifecycle()
                SmallNextOver(if (inPip) smallNext(screen, question) else null)
            }
        }
    }

    /** What plays by itself once the seconds have run out, for the small window. */
    private fun smallNext(screen: EndScreen?, question: NextQuestion?): SmallNext? {
        val more = screen as? EndScreen.MoreVideos
        val moreSeconds = more?.secondsLeft
        if (moreSeconds != null) {
            val video = more.videos.first().video
            return SmallNext(video.title, moreSeconds) { TaImage(video.thumbUrl, it) }
        }
        val seconds = question?.secondsLeft ?: return null
        val option =
            (if (question.rolledFirst) question.rolled else question.episode) ?: return null
        return SmallNext(option.title, seconds) { modifier ->
            AsyncImage(
                model = option.picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier,
            )
        }
    }

    /** Has the rest of the player, with its [offers], make way for what [addEndScreen] shows. */
    private suspend fun followEndScreens(offers: View) = coroutineScope {
        // Whoever opens something from the top bar isn't waiting for the next video
        launch {
            snapshotFlow { sheet != null || sidePanel != null || upNextOpen }
                .collect { open -> if (open) viewModel.endScreens.stopTimer() }
        }
        launch {
            viewModel.marker.marking.collect {
                if (it is Marking.Draft) viewModel.endScreens.stopTimer()
            }
        }
        combine(viewModel.endScreens.shown, snapshotFlow { inPip }) { screen, small ->
                screen.takeIf { !small }
            }
            .distinctUntilChangedBy { it?.javaClass }
            .collect { screen ->
                val asks = screen is EndScreen.StillWatching
                if (asks) {
                    // The question has the whole player
                    upNextOpen = false
                    sheet = null
                    closeSidePanel(animate = false)
                }
                if (!inPip) binding.playerView.useController = !asks
                if (screen is EndScreen.MoreVideos) topBarAlone.show() else topBarAlone.leave()
                offers.isInvisible = screen != null
                // The picture is whole behind them, as beside a panel
                val zoom = playerGestureHelper?.zoom
                if (screen != null) zoom?.pause()
                else if (sidePanel == null && !inPip) zoom?.resume()
            }
    }

    /** The menu behind the cogwheel and the lists to choose from, whichever is open ([sheet]). */
    private fun addSheets() {
        binding.root.addView(
            ComposeView(this).apply {
                setPlayerContent { playing ->
                    PlayerSheetHost(
                        sheet = sheet,
                        playing = playing,
                        viewModel = viewModel,
                        menuLines = { menuLines(playing) },
                        accent = controlsAccent,
                        onDismiss = { sheet = null },
                    )
                }
            }
        )
    }

    /**
     * The menu's lines: the buttons put there, then the playback info, for finding out why sound
     * and picture drift apart. Captions are there from a bar too, as the button there only turns
     * them on and off, while the menu picks the track.
     */
    @Composable
    private fun menuLines(playing: PlayerUiState): List<PlayerMenuLine> {
        val inMenu = buttonLayout.filter {
            it.placement == PlayerButtonPlacement.MENU ||
                it.button == PlayerButton.SUBTITLES && it.placement != PlayerButtonPlacement.HIDDEN
        }
        val buttons =
            buttonStates(inMenu.map { it.button }, playing).map { state ->
                PlayerMenuLine(
                    icon = state.icon,
                    title = stringResource(state.button.title),
                    on = state.on,
                    value = state.value,
                    opensChoices = state.opensChoices,
                    enabled = state.enabled,
                ) {
                    sheet = null
                    if (state.button == PlayerButton.SUBTITLES) sheet = PlayerSheet.CAPTIONS
                    else onButton(state.button)
                }
            }
        return buttons +
            PlayerMenuLine(
                icon = PlayerIcon(CoreR.drawable.ic_info),
                title = stringResource(PlayerR.string.player_playback_info),
                opensChoices = true,
            ) {
                sheet = PlayerSheet.PLAYBACK_INFO
            }
    }

    /** Shows [content] with what plays, in the player's look. */
    private fun ComposeView.setPlayerContent(content: @Composable (PlayerUiState) -> Unit) =
        setContent {
            val playing by viewModel.uiState.collectAsStateWithLifecycle()
            AppTheme(appPreferences, darkTheme = true) {
                look?.let { look -> PlayerLookTheme(look) { content(playing) } }
            }
        }

    /**
     * The play queue and the playlist being played, on top of the player and hidden until they're
     * opened. Nothing shows while they're closed, so taps go through to the player.
     */
    private fun addUpNextPanel() {
        val actions =
            PlayerUpNextActions(
                onPlay = { videoId ->
                    upNextOpen = false
                    viewModel.playTaPlaylistVideo(videoId)
                },
                onPlayQueued = { key ->
                    upNextOpen = false
                    viewModel.playQueued(key)
                },
                onRemoveQueued = viewModel::removeQueued,
                onReorderQueue = viewModel::reorderQueue,
                onClearQueue = viewModel::clearQueue,
                onLoopChange = viewModel::setLoopPlaylist,
                onOpenPlaylist = {
                    upNextOpen = false
                    viewModel.uiState.value.playlist?.id?.let(::openPlaylistPage)
                },
            )
        val panel =
            ComposeView(this).apply {
                setPlayerContent { state ->
                    val playlist = state.playlist
                    CompositionLocalProvider(LocalTaBaseUrl provides viewModel.taBaseUrl) {
                        PlayerUpNextPanel(
                            open = upNextOpen && (playlist != null || state.queue.isNotEmpty()),
                            upNext =
                                PlayerUpNext(
                                    queue = state.queue,
                                    playlistName = playlist?.name,
                                    videos = playlist?.videos.orEmpty(),
                                    currentVideoId = playlist?.currentVideoId,
                                    loop = playlist?.loop == true,
                                ),
                            actions = actions,
                            onClose = { upNextOpen = false },
                        )
                    }
                }
            }
        binding.root.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /** Slides Up next open, with how far each video was watched brought up to date. */
    private fun openUpNext() {
        viewModel.refreshPlaylistVideos()
        binding.playerView.hideController()
        upNextOpen = true
    }

    /**
     * Opens the playlist's page in the app. The video carries on in a small window over it, or
     * stops where the phone doesn't allow one.
     */
    private fun openPlaylistPage(playlistId: String) = openPage(TaPlaylistRoute(playlistId))

    /**
     * The popup asking whether to delete what has played, as it shows over the rest of the app: at
     * the top, clear of the controls along the bottom, and gone in picture-in-picture.
     */
    private fun addPlayedDownloadPopup() {
        addContentView(
            ComposeView(this).apply {
                setContent {
                    if (!inPip) {
                        AppTheme(appPreferences, darkTheme = true) {
                            PlayedDownloadPopup(
                                playedDownloads = playedDownloads,
                                // As the title does: the video on in a small window over it
                                onOpen = { openPage(it) },
                                modifier =
                                    Modifier.windowInsetsPadding(
                                            WindowInsets.safeDrawing.only(
                                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                            )
                                        )
                                        .padding(12.dp)
                                        .widthIn(max = 380.dp),
                            )
                        }
                    }
                }
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ),
        )
    }

    /**
     * What's read beside the video, the transcript of a JRWI episode or the comments, hidden until
     * it's opened. Only the panel takes taps; the rest go through to the player.
     */
    private fun addSidePanel() {
        val panel =
            ComposeView(this).apply {
                setPlayerContent { state ->
                    val space = panelRoom.space
                    // Out here, so closing the comments doesn't lose the place in them
                    val commentsState = remember(state.commentSource) { LazyListState() }
                    var commentCount by remember(state.commentSource) { mutableStateOf<Int?>(null) }
                    CompositionLocalProvider(
                        LocalTaBaseUrl provides viewModel.taBaseUrl,
                        LocalJrwiBaseUrl provides viewModel.jrwiBaseUrl,
                    ) {
                        PlayerSidePanel(
                            panel = sidePanel,
                            wide = space.wide,
                            size = with(LocalDensity.current) { space.size.toDp() },
                            onClose = { closeSidePanel() },
                            slideMillis = SidePanelRoom.SLIDE_MS.toInt(),
                            locked = controlsLocked,
                            commentCount = commentCount,
                        ) {
                            SidePanelContent(it, state, commentsState) { count ->
                                commentCount = count
                            }
                        }
                    }
                }
            }
        binding.root.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    @Composable
    private fun SidePanelContent(
        panel: SidePanel,
        state: PlayerUiState,
        commentsState: LazyListState,
        onCommentCount: (Int?) -> Unit,
    ) {
        when (panel) {
            SidePanel.TRANSCRIPT ->
                state.transcriptPostId?.let { postId ->
                    JrwiTranscriptLines(
                        postId = postId,
                        transcripts = jrwiTranscripts,
                        positionMs = { viewModel.player.currentPosition },
                        onPlayFrom = viewModel::playFrom,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        contentPadding = PaddingValues(MaterialTheme.spacings.small),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            SidePanel.COMMENTS ->
                state.commentSource?.let { source ->
                    val length = if (state.fileLoaded) viewModel.player.duration else 0
                    PlayingCommentList(
                        source = source,
                        comments = playingComments,
                        listState = commentsState,
                        times = remember(length) { TimeLinks(length, viewModel.wayBack::jumpTo) },
                        modifier = Modifier.fillMaxSize(),
                        onCount = onCommentCount,
                    )
                }
        }
    }

    /** Whether what plays has [panel]. */
    private fun canOpen(panel: SidePanel): Boolean =
        when (panel) {
            SidePanel.TRANSCRIPT -> viewModel.uiState.value.transcriptPostId != null
            SidePanel.COMMENTS -> viewModel.uiState.value.commentSource != null
        }

    private fun toggleSidePanel(panel: SidePanel) {
        if (sidePanel == panel) closeSidePanel() else openSidePanel(panel)
    }

    /**
     * Opens [panel] beside the video, which moves over to make room and stays whole: a picture
     * that's zoomed goes back to fitting the screen while the panel is open. There's room for one,
     * so it takes the place of another that's open.
     */
    private fun openSidePanel(panel: SidePanel) {
        if (!canOpen(panel)) return
        upNextOpen = false
        binding.playerView.hideController()
        val another = sidePanel != null
        sidePanel = panel
        if (another) return
        playerGestureHelper?.zoom?.pause()
        panelRoom.open()
    }

    private fun closeSidePanel(animate: Boolean = true) {
        if (sidePanel == null) return
        sidePanel = null
        panelRoom.close(animate)
        if (viewModel.endScreens.shown.value == null) playerGestureHelper?.zoom?.resume()
    }

    /** Opens the page of what's playing, from its title: its post, video, episode or movie. */
    private fun openItemPage() {
        val route =
            when (val page = viewModel.titlePage() ?: return) {
                is ItemPage.Jrwi -> JrwiItemRoute(page.postId)
                is ItemPage.TubeArchivist -> TaVideoRoute(page.videoId, page.playlistId)
                is ItemPage.Jellyfin ->
                    if (page.isEpisode) EpisodeRoute(page.itemId.toString())
                    else MovieRoute(page.itemId.toString())
            }
        openPage(route)
    }

    /**
     * Opens a page of the app, with the video carrying on in a small window over it where the phone
     * has those, or else stopped where it is.
     */
    private fun openPage(route: NavKey) {
        PendingNavigation.request(route)
        if (!smallWindow.open()) finishPlayback()
    }

    private fun onControllerVisibilityChanged(visibility: Int) {
        topBarAlone.follow(visibility)
        if (visibility == View.GONE && !isInPictureInPictureMode) {
            hideSystemUI()
        }
        if (skipButtonTimeoutExpired && hasCurrentSegment) {
            skipSegmentButton.visibility = visibility
        }
        controlsFade.follow(
            visibility,
            fades = !isInPictureInPictureMode && binding.playerView.useController,
        )
    }

    /** Set when the player was brought back to go straight into picture-in-picture. */
    private var enterPipOnResume = false

    // After picture-in-picture couldn't open, the player stays in the background from then on,
    // rather than coming to the front each time the app is opened
    private var pipReopenFailed = false

    // Set while the player comes back as a small window in the phone's orientation, to turn to
    // landscape again once it's made big
    private var restoreOrientationAfterPip = false

    override fun onStart() {
        super.onStart()
        viewModel.isShown = true
        viewModel.sleep.wake()
        if (backgroundPlayer?.get() === this) backgroundPlayer = null
    }

    override fun onResume() {
        super.onResume()
        if (enterPipOnResume) {
            enterPipOnResume = false
            if (!smallWindow.open()) {
                pipReopenFailed = true
                restoreOrientationAfterPip = false
                requestedOrientation = playerOrientation()
                moveTaskToBack(true)
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.touched()
    }

    override fun onStop() {
        super.onStop()
        viewModel.isShown = false
        if (!backgroundPlayback) viewModel.stopTimers()
        // Playing on with nothing on screen: opening the app brings it back as a small window
        if (!isFinishing && backgroundPlayback && smallWindow.isSupported && !pipReopenFailed) {
            backgroundPlayer = WeakReference(this)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                appPreferences.getValue(appPreferences.playerPipGesture) &&
                viewModel.player.isPlaying &&
                !controlsLocked
        ) {
            smallWindow.open()
        }
    }

    private fun finishPlayback(byItself: Boolean = false) {
        // Stops the sound together with the picture. With background playback on, the player
        // would otherwise keep going until the screen has finished closing.
        viewModel.player.playWhenReady = false
        // It's a while before the player is gone, in which it could still run out
        if (byItself) viewModel.sleep.closed() else viewModel.sleep.cancel()
        try {
            viewModel.player.clearVideoSurfaceView(
                binding.playerView.videoSurfaceView as SurfaceView
            )
        } catch (e: Exception) {
            Timber.e(e)
        }
        handler.removeCallbacks(skipButtonTimeout)
        finish()
    }

    /** Keeps [look] the one for what plays, also when a show's accent is picked anew meanwhile. */
    private suspend fun followLook() {
        val shows = JrwiShowColors.get(this)
        viewModel.uiState
            .map { it.style }
            .distinctUntilChanged()
            .collectLatest { style ->
                snapshotFlow { playerLook(style, appColors, shows).overVideo() }
                    .collect {
                        look = it
                        binding.playerView.applyLook(it, accentControls)
                        applyBackground()
                    }
            }
    }

    /** The main colour around an upright video; black beside one that has the screen's width. */
    private fun applyBackground() {
        val main = look?.main?.toArgb()
        binding.playerView.setBackgroundColor(main?.takeIf { upright } ?: Color.BLACK)
    }

    /**
     * The show's next episode goes on in its audio, in the app's audio player, which opens over the
     * app when it's in front; this player closes.
     */
    private fun continueInAudio(postId: Long) {
        releaseSession()
        handedToAudio = true
        audioPlayer.takeOverMediaCard()
        audioPlayer.playJrwi(postId)
        viewModel.rewind.handOver()?.let(audioPlayer.rewind::takeOver)
        audioPlayer.requestOpen()
        finishPlayback()
    }

    // The video went on in the audio player, whose card takes the video's place by itself
    private var handedToAudio = false

    override fun onDestroy() {
        // Closed for good: Android keeps the video's card, so the audio player's comes back over it
        if (isFinishing && !handedToAudio) audioPlayer.reclaimMediaCard()
        if (backgroundPlayer?.get() === this) backgroundPlayer = null
        smallWindow.stop()
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.isInPictureInPictureMode = isInPictureInPictureMode
        inPip = isInPictureInPictureMode
        nextCards.inSmallWindow = isInPictureInPictureMode
        overOtherApps.inSmallWindow(isInPictureInPictureMode)
        when (isInPictureInPictureMode) {
            true -> {
                upNextOpen = false
                sheet = null
                // The small window shows the video alone
                closeSidePanel(animate = false)
                binding.playerView.useController = false
                skipSegmentButton.isVisible = false

                playerGestureHelper?.zoom?.pause()

                // Brightness mode Auto
                window.attributes =
                    window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
            }

            false -> {
                binding.playerView.useController = true
                playerGestureHelper?.zoom?.resume()

                if (restoreOrientationAfterPip) {
                    restoreOrientationAfterPip = false
                    requestedOrientation = playerOrientation()
                }

                // Override auto brightness
                if (
                    appPreferences.getValue(appPreferences.playerGesturesVB) &&
                        appPreferences.getValue(appPreferences.playerGesturesBrightnessRemember)
                ) {
                    window.attributes =
                        window.attributes.apply {
                            screenBrightness =
                                appPreferences.getValue(appPreferences.playerBrightness)
                        }
                }
            }
        }
    }

    companion object {
        /** A player playing on in the background, with nothing on screen. */
        private var backgroundPlayer: WeakReference<PlayerActivity>? = null

        /**
         * Brings a video playing on in the background back as a picture-in-picture window, for when
         * the app is opened again. Does nothing when no video is playing that way.
         */
        fun reopenInPictureInPicture(from: Activity) {
            val player = backgroundPlayer?.get() ?: return
            backgroundPlayer = null
            if (player.isFinishing || player.isDestroyed) return
            // Paused from the notification, it stays out of the way
            if (!player.viewModel.player.playWhenReady) return
            // Comes back in the phone's orientation, so the screen doesn't turn for a moment
            player.restoreOrientationAfterPip = true
            player.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            from.startActivity(
                Intent(from, PlayerActivity::class.java).putExtra(EXTRA_REOPEN_IN_PIP, true)
            )
        }
    }
}

private const val EXTRA_REOPEN_IN_PIP = "reopenInPip"

// How long the picture takes to darken for the sleep timer, and to lighten again
private const val DIM_MS = 500L

/** Shows the picture even when Settings stream only the sound, as asked from the audio player. */
const val EXTRA_SHOW_VIDEO = "showVideo"

/**
 * On the player's intent, in milliseconds: where the video was left, or 0, when "position" is a
 * moment in it that was picked.
 */
const val EXTRA_LEFT_AT = "leftAt"

// Where Media3's bar starts and ends: half its handle, as large as that gets, in from its sides
private val TIME_BAR_INSET = 8.dp
