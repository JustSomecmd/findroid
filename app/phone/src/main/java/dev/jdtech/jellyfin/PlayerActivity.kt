package dev.jdtech.jellyfin

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.format.DateUtils
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import androidx.navigation3.runtime.NavKey
import coil3.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.databinding.ActivityPlayerBinding
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayingComments
import dev.jdtech.jellyfin.player.local.domain.getTrackNames
import dev.jdtech.jellyfin.player.local.presentation.PlayerEvents
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.presentation.components.PlayedDownloadPopup
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTranscriptLines
import dev.jdtech.jellyfin.presentation.jrwi.LocalJrwiBaseUrl
import dev.jdtech.jellyfin.presentation.jrwi.findAccent
import dev.jdtech.jellyfin.presentation.jrwi.jrwiPlayerAccent
import dev.jdtech.jellyfin.presentation.player.ChapterSelectionDialogFragment
import dev.jdtech.jellyfin.presentation.player.PlayerMenuDialogFragment
import dev.jdtech.jellyfin.presentation.player.PlayerMenuItem
import dev.jdtech.jellyfin.presentation.player.PlayerSidePanel
import dev.jdtech.jellyfin.presentation.player.PlayerUpNext
import dev.jdtech.jellyfin.presentation.player.PlayerUpNextActions
import dev.jdtech.jellyfin.presentation.player.PlayerUpNextPanel
import dev.jdtech.jellyfin.presentation.player.PlayingCommentList
import dev.jdtech.jellyfin.presentation.player.QualitySelectionDialogFragment
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.SleepTimerDialogFragment
import dev.jdtech.jellyfin.presentation.player.SpeedSelectionDialogFragment
import dev.jdtech.jellyfin.presentation.player.TrackSelectionDialogFragment
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.darkAppColorScheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalTaBaseUrl
import dev.jdtech.jellyfin.presentation.utils.KeptOnPhone
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.PlayerButton
import dev.jdtech.jellyfin.settings.domain.PlayerButtonLayout
import dev.jdtech.jellyfin.settings.domain.PlayerButtonPlacement
import dev.jdtech.jellyfin.utils.ChapterScrubListener
import dev.jdtech.jellyfin.utils.LitIcon
import dev.jdtech.jellyfin.utils.PlayerGestureHelper
import dev.jdtech.jellyfin.utils.PreviewScrubListener
import java.lang.ref.WeakReference
import java.util.UUID
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

var isControlsLocked: Boolean = false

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

    // What's open beside the video, a JRWI episode's transcript or the comments, and where and how
    // big it is
    private var sidePanel by mutableStateOf<SidePanel?>(null)
    // The screen lock, for that panel, which doesn't take taps while it's on
    private var controlsLocked by mutableStateOf(false)

    private var transcriptSpace by mutableStateOf(TranscriptSpace(wide = true, size = 0))

    // How far the video is moved over for the transcript now, and the animation doing it
    private var transcriptShownPx = 0
    private var transcriptAnimator: ValueAnimator? = null

    // The margins each view of the screen had before the transcript made room
    private val plainMargins = HashMap<View, IntArray>()

    // Whether the picture was zoomed to fill the screen before the transcript opened
    private var zoomBeforeTranscript = false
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
    private var wasZoom: Boolean = false
    private var skipButtonTimeoutExpired: Boolean = true
    private var hasCurrentSegment: Boolean = false
    private var controllerFadingOut: Boolean = false

    private lateinit var skipSegmentButton: Button

    // The optional buttons, and those in the menu behind the cogwheel in their order
    private var playerButtons: Map<PlayerButton, View> = emptyMap()
    private var menuButtons: List<PlayerButton> = emptyList()

    private val isPipSupported by lazy {
        // Check if device has PiP feature
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return@lazy false
        }

        // Check if PiP is enabled for the app
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager?
        appOps?.checkOpNoThrow(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
            Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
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

        isControlsLocked = false
        controlsLocked = false

        configureInsets(playerControls)
        configureInsets(lockedControls)

        if (appPreferences.getValue(appPreferences.playerGestures)) {
            playerGestureHelper =
                PlayerGestureHelper(
                    appPreferences,
                    this,
                    binding.playerView,
                    getSystemService(AUDIO_SERVICE) as AudioManager,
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

        val audioButton = binding.playerView.findViewById<ImageButton>(R.id.btn_audio_track)
        val subtitleButton = binding.playerView.findViewById<ImageButton>(R.id.btn_subtitle)
        val transcriptButton = binding.playerView.findViewById<ImageButton>(R.id.btn_transcript)
        val commentsButton = binding.playerView.findViewById<ImageButton>(R.id.btn_comments)
        val speedButton = binding.playerView.findViewById<ImageButton>(R.id.btn_speed)
        val chaptersButton = binding.playerView.findViewById<ImageButton>(R.id.btn_chapters)
        val qualityButton = binding.playerView.findViewById<ImageButton>(R.id.btn_quality)
        skipSegmentButton = binding.playerView.findViewById(R.id.btn_skip_segment)
        val pipButton = binding.playerView.findViewById<ImageButton>(R.id.btn_pip)
        val lockButton = binding.playerView.findViewById<ImageButton>(R.id.btn_lockview)
        val unlockButton = binding.playerView.findViewById<ImageButton>(R.id.btn_unlock)
        val rotateButton = binding.playerView.findViewById<ImageButton>(R.id.btn_rotate)
        val playlistButton = binding.playerView.findViewById<ImageButton>(R.id.btn_playlist)
        val autoplayButton = binding.playerView.findViewById<ImageButton>(R.id.btn_autoplay)
        val loopButton = binding.playerView.findViewById<ImageButton>(R.id.btn_loop)
        val sleepTimerButton = binding.playerView.findViewById<ImageButton>(R.id.btn_sleep_timer)
        val listenButton = binding.playerView.findViewById<ImageButton>(R.id.btn_listen)
        val menuButton = binding.playerView.findViewById<ImageButton>(R.id.btn_menu)
        val upNextCard = binding.playerView.findViewById<View>(R.id.up_next_card)
        val upNextLabel = binding.playerView.findViewById<TextView>(R.id.up_next_label)
        val upNextTitle = binding.playerView.findViewById<TextView>(R.id.up_next_title)
        val upNextThumbnail = binding.playerView.findViewById<ImageView>(R.id.up_next_thumbnail)
        // The picture asked for last, so it's loaded once rather than on every update. Empty
        // before the first, so a missing picture hides the thumbnail then too
        var upNextImage: String? = ""
        val afterChoiceCard = binding.playerView.findViewById<View>(R.id.after_choice_card)
        val afterRolledRow = binding.playerView.findViewById<View>(R.id.after_choice_rolled_row)
        val afterNextRow = binding.playerView.findViewById<View>(R.id.after_choice_next_row)
        val afterRolledLabel =
            binding.playerView.findViewById<TextView>(R.id.after_choice_rolled_label)
        val afterNextLabel = binding.playerView.findViewById<TextView>(R.id.after_choice_next_label)
        val afterRolledTitle =
            binding.playerView.findViewById<TextView>(R.id.after_choice_rolled_title)
        val afterNextTitle = binding.playerView.findViewById<TextView>(R.id.after_choice_next_title)
        val afterRolledThumbnail =
            binding.playerView.findViewById<ImageView>(R.id.after_choice_rolled_thumbnail)
        val afterNextThumbnail =
            binding.playerView.findViewById<ImageView>(R.id.after_choice_next_thumbnail)
        // As for Up next: each picture loaded once
        var afterRolledImage: String? = ""
        var afterNextImage: String? = ""
        afterRolledRow.setOnClickListener { viewModel.chooseRolled() }
        afterNextRow.setOnClickListener { viewModel.chooseNextEpisode() }
        val afterOtherButton = binding.playerView.findViewById<Button>(R.id.after_choice_other)
        afterOtherButton.setOnClickListener { viewModel.chooseOtherVersion() }
        binding.playerView.findViewById<View>(R.id.after_choice_cancel).setOnClickListener {
            viewModel.dismissAfterChoice()
        }

        autoplayButton.setOnClickListener {
            val enabled = !viewModel.uiState.value.autoplay
            viewModel.setAutoplay(enabled)
            Toast.makeText(
                    this,
                    if (enabled) PlayerR.string.player_autoplay_on
                    else PlayerR.string.player_autoplay_off,
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
        loopButton.setOnClickListener {
            val enabled = !viewModel.uiState.value.loopVideo
            viewModel.setLoopVideo(enabled)
            Toast.makeText(
                    this,
                    if (enabled) PlayerR.string.player_loop_on else PlayerR.string.player_loop_off,
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
        sleepTimerButton.setOnClickListener {
            SleepTimerDialogFragment(viewModel).show(supportFragmentManager, "sleeptimerdialog")
        }
        menuButton.setOnClickListener { showPlayerMenu() }
        listenButton.setOnClickListener { listenInAudioPlayer() }
        playlistButton.setOnClickListener { openUpNext() }
        binding.playerView.findViewById<View>(R.id.up_next_play).setOnClickListener {
            viewModel.playNextNow()
        }
        binding.playerView.findViewById<View>(R.id.up_next_cancel).setOnClickListener {
            viewModel.cancelUpNext()
        }

        // Sits between the picture and the controls
        val audioOnlyOverlay =
            binding.playerView.overlayFrameLayout?.let { overlay ->
                layoutInflater.inflate(R.layout.player_audio_only_overlay, overlay, false).also {
                    overlay.addView(it)
                }
            }

        applyButtonLayout(
            mapOf(
                PlayerButton.AUTOPLAY to autoplayButton,
                PlayerButton.LOOP to loopButton,
                PlayerButton.LISTEN to listenButton,
                PlayerButton.LOCK to lockButton,
                PlayerButton.PIP to pipButton,
                PlayerButton.CHAPTERS to chaptersButton,
                PlayerButton.QUALITY to qualityButton,
                PlayerButton.SPEED to speedButton,
                PlayerButton.SLEEP_TIMER to sleepTimerButton,
                PlayerButton.AUDIO to audioButton,
                PlayerButton.SUBTITLES to subtitleButton,
                PlayerButton.TRANSCRIPT to transcriptButton,
                PlayerButton.COMMENTS to commentsButton,
                PlayerButton.ROTATE to rotateButton,
                PlayerButton.PLAYLIST to playlistButton,
            ),
            menuButton,
        )
        hideEmptyBottomPill()
        popPlayPauseWhenPressed()
        switchTimeWhenTapped()
        applyPlayerColors()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { followShowAccent() }
                launch {
                    viewModel.uiState.collect { uiState ->
                        Timber.d("$uiState")
                        uiState.apply {
                            applyJrwiLook(isJrwi)
                            updateStateIcons()
                            // Title, with the channel or show under it
                            videoNameTextView.text = currentItemTitle
                            videoSubtitleTextView.text = currentItemSubtitle
                            videoSubtitleTextView.isVisible = !currentItemSubtitle.isNullOrBlank()

                            // Media segment
                            currentSegment?.let { segment ->
                                // Skip Button - text
                                skipSegmentButton.text = getString(currentSkipButtonStringRes)
                                // Skip Button - visibility
                                skipSegmentButton.isVisible = !isInPictureInPictureMode
                                if (skipSegmentButton.isVisible) {
                                    skipButtonTimeoutExpired = false
                                    handler.removeCallbacks(skipButtonTimeout)
                                    handler.postDelayed(
                                        skipButtonTimeout,
                                        viewModel.segmentsSkipButtonDuration * 1000,
                                    )
                                }
                                // Skip Button - onClick
                                skipSegmentButton.setOnClickListener {
                                    viewModel.skipSegment(segment)
                                    skipSegmentButton.isVisible = false
                                }
                            } ?: run { skipSegmentButton.isVisible = false }
                            hasCurrentSegment = currentSegment != null

                            // Autoplay: the switch, and the next video near the end of this one
                            autoplayButton.contentDescription =
                                getString(
                                    if (autoplay) PlayerR.string.player_autoplay_on
                                    else PlayerR.string.player_autoplay_off
                                )
                            loopButton.contentDescription =
                                getString(
                                    if (loopVideo) PlayerR.string.player_loop_on
                                    else PlayerR.string.player_loop_off
                                )
                            sleepTimerButton.contentDescription =
                                getString(
                                    if (sleepTimer != null) PlayerR.string.player_sleep_timer_on
                                    else PlayerR.string.player_sleep_timer
                                )
                            upNextCard.isVisible = upNext != null && !isInPictureInPictureMode
                            upNext?.let { next ->
                                upNextLabel.text =
                                    getString(
                                        if (next.inAudio) PlayerR.string.player_up_next_in_audio
                                        else PlayerR.string.player_up_next_in,
                                        next.secondsLeft,
                                    )
                                upNextTitle.text = next.title
                                if (next.image != upNextImage) {
                                    upNextImage = next.image
                                    upNextThumbnail.isVisible = next.image != null
                                    upNextThumbnail.setImageDrawable(null)
                                    next.image?.let { image ->
                                        upNextThumbnail.load(image) {
                                            listener(
                                                onError = { _, _ ->
                                                    upNextThumbnail.isVisible = false
                                                }
                                            )
                                        }
                                    }
                                }
                                // Playing the next one now does what the skip button would
                                skipSegmentButton.isVisible = false
                            }

                            // Where to go after an episode a Rolled is about
                            afterChoiceCard.isVisible =
                                afterChoice != null && !isInPictureInPictureMode
                            afterChoice?.let { choice ->
                                fun label(base: Int, chosen: Boolean, note: String?) =
                                    listOfNotNull(
                                            getString(base),
                                            note,
                                            choice.secondsLeft
                                                ?.takeIf { chosen }
                                                ?.let {
                                                    getString(
                                                        PlayerR.string.player_after_episode_in,
                                                        it,
                                                    )
                                                },
                                        )
                                        .joinToString(" · ")
                                afterRolledLabel.text =
                                    label(
                                        if (choice.nextRolled) {
                                            PlayerR.string.player_after_episode_next_rolled
                                        } else PlayerR.string.player_after_episode_rolled,
                                        choice.rolledFirst,
                                        listOfNotNull(
                                                if (choice.rolledWatched) {
                                                    getString(
                                                        PlayerR.string.player_after_episode_watched
                                                    )
                                                } else null,
                                                // Said when it plays in the audio player
                                                if (choice.rolledAudio) {
                                                    getString(
                                                        PlayerR.string.player_after_episode_in_audio
                                                    )
                                                } else null,
                                            )
                                            .joinToString(" · ")
                                            .ifEmpty { null },
                                    )
                                afterRolledTitle.text = choice.rolledTitle.orEmpty()
                                // No Rolled row after the last Rolled in its tab
                                afterRolledRow.isVisible = choice.rolledTitle != null
                                afterRolledRow.isSelected =
                                    choice.secondsLeft != null && choice.rolledFirst
                                afterNextRow.isVisible = choice.nextTitle != null
                                afterNextLabel.text =
                                    label(
                                        PlayerR.string.player_after_episode_next,
                                        !choice.rolledFirst,
                                        // Said when it goes on in the audio player
                                        if (choice.nextAudio) {
                                            getString(PlayerR.string.player_after_episode_in_audio)
                                        } else null,
                                    )
                                afterOtherButton.isVisible = choice.otherVersion != null
                                choice.otherVersion?.let { version ->
                                    afterOtherButton.text =
                                        getString(
                                            if (version == "audio") {
                                                PlayerR.string.player_after_episode_as_audio
                                            } else PlayerR.string.player_after_episode_as_video
                                        )
                                }
                                afterNextTitle.text = choice.nextTitle.orEmpty()
                                afterNextRow.isSelected =
                                    choice.secondsLeft != null && !choice.rolledFirst
                                if (choice.rolledImage != afterRolledImage) {
                                    afterRolledImage = choice.rolledImage
                                    afterRolledThumbnail.setImageDrawable(null)
                                    choice.rolledImage?.let { afterRolledThumbnail.load(it) }
                                }
                                // A Rolled without a picture: no empty box
                                afterRolledThumbnail.isVisible = choice.rolledImage != null
                                if (choice.nextImage != afterNextImage) {
                                    afterNextImage = choice.nextImage
                                    afterNextThumbnail.setImageDrawable(null)
                                    choice.nextImage?.let { afterNextThumbnail.load(it) }
                                }
                                skipSegmentButton.isVisible = false
                            }

                            // Trickplay
                            previewScrubListener?.let { it.currentTrickplay = currentTrickplay }
                            chapterScrubListener?.chapters = currentChapters

                            playerGestureHelper?.let { it.currentTrickplay = currentTrickplay }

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
                            // A single chapter has nothing to skip to
                            chaptersButton.isVisible = currentChapters.size > 1

                            // Subtitles: hidden when the video has none
                            subtitleButton.isVisible = hasSubtitles

                            // A JRWI episode's transcript: only when it has one
                            transcriptButton.isVisible = transcriptPostId != null
                            // The comments: of a TubeArchivist video or a JRWI post
                            commentsButton.isVisible = commentSource != null
                            if (sidePanel?.let(::canOpen) == false) closeSidePanel()
                            updateSidePanelButtons()

                            audioOnlyOverlay?.isVisible = isAudioOnly

                            // Quality: downloads play from the device and can't be converted
                            qualityButton.isVisible = canChangeQuality
                            // Only while a playlist plays or something waits in the play queue,
                            // in a bar or in the menu
                            playlistButton.isVisible = taPlaylistId != null || queue.isNotEmpty()

                            // File Loaded
                            if (fileLoaded) {
                                audioButton.isEnabled = true
                                audioButton.imageAlpha = 255
                                lockButton.isEnabled = true
                                lockButton.imageAlpha = 255
                                subtitleButton.isEnabled = true
                                // Dimmed while captions are off
                                subtitleButton.imageAlpha = if (subtitlesOn) 255 else 120
                                subtitleButton.contentDescription =
                                    getString(
                                        if (subtitlesOn) PlayerR.string.player_captions_on
                                        else PlayerR.string.player_captions_off
                                    )
                                speedButton.isEnabled = true
                                speedButton.imageAlpha = 255
                                pipButton.isEnabled = true
                                pipButton.imageAlpha = 255
                            }
                        }
                    }
                }

                launch {
                    viewModel.eventsChannelFlow.collect { event ->
                        when (event) {
                            is PlayerEvents.NavigateBack -> finishPlayback()
                            is PlayerEvents.ContinueInAudio -> continueInAudio(event.postId)
                            is PlayerEvents.SleepTimerPaused ->
                                Toast.makeText(
                                        this@PlayerActivity,
                                        PlayerR.string.player_sleep_paused,
                                        Toast.LENGTH_LONG,
                                    )
                                    .show()
                            is PlayerEvents.CaughtUp ->
                                Toast.makeText(
                                        this@PlayerActivity,
                                        getString(
                                            PlayerR.string.player_caught_up,
                                            DateUtils.formatElapsedTime(event.positionMs / 1000),
                                        ),
                                        Toast.LENGTH_LONG,
                                    )
                                    .show()
                            // Nothing left to watch here, in the PiP window too
                            is PlayerEvents.FinishedElsewhere -> {
                                Toast.makeText(
                                        this@PlayerActivity,
                                        PlayerR.string.player_finished_elsewhere,
                                        Toast.LENGTH_LONG,
                                    )
                                    .show()
                                finishPlayback()
                            }
                            is PlayerEvents.IsPlayingChanged -> {
                                if (event.isPlaying) {
                                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                } else {
                                    window.clearFlags(
                                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                                    )
                                }

                                val pipGesture =
                                    appPreferences.getValue(appPreferences.playerPipGesture)
                                // Also keeps the play/pause button in the PiP window current
                                if (pipGesture || (backgroundPlayback && isPipSupported)) {
                                    try {
                                        setPictureInPictureParams(
                                            pipParams(pipGesture && event.isPlaying)
                                        )
                                    } catch (_: IllegalArgumentException) {}
                                }
                            }
                        }
                    }
                }

                if (!backgroundPlayback) {
                    launchPlaybackLoops(this)
                }
            }
        }

        // With background playback, progress keeps being saved and intros keep being skipped
        // while the screen is off
        if (backgroundPlayback) {
            launchPlaybackLoops(lifecycleScope)
        }

        audioButton.isEnabled = false
        audioButton.imageAlpha = 75

        lockButton.isEnabled = false
        lockButton.imageAlpha = 75

        subtitleButton.isEnabled = false
        subtitleButton.imageAlpha = 75

        speedButton.isEnabled = false
        speedButton.imageAlpha = 75

        if (isPipSupported) {
            pipButton.isEnabled = false
            pipButton.imageAlpha = 75
        } else {
            pipButton.isVisible = false
        }

        audioButton.setOnClickListener {
            TrackSelectionDialogFragment(C.TRACK_TYPE_AUDIO, viewModel)
                .show(supportFragmentManager, "trackselectiondialog")
        }

        val exoPlayerControlView = findViewById<FrameLayout>(R.id.player_controls)
        val lockedLayout = findViewById<FrameLayout>(R.id.locked_player_view)

        lockButton.setOnClickListener {
            exoPlayerControlView.visibility = View.GONE
            lockedLayout.visibility = View.VISIBLE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            isControlsLocked = true
            controlsLocked = true
        }

        unlockButton.setOnClickListener {
            exoPlayerControlView.visibility = View.VISIBLE
            lockedLayout.visibility = View.GONE
            requestedOrientation = playerOrientation()
            isControlsLocked = false
            controlsLocked = false
        }

        // Turns captions on and off; holding it, or Captions in the menu, picks the track
        subtitleButton.setOnClickListener {
            val on = viewModel.toggleSubtitles()
            Toast.makeText(
                    this,
                    if (on) PlayerR.string.player_captions_on
                    else PlayerR.string.player_captions_off,
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
        subtitleButton.setOnLongClickListener {
            TrackSelectionDialogFragment(C.TRACK_TYPE_TEXT, viewModel)
                .show(supportFragmentManager, "trackselectiondialog")
            true
        }

        transcriptButton.setOnClickListener { toggleSidePanel(SidePanel.TRANSCRIPT) }

        commentsButton.setOnClickListener { toggleSidePanel(SidePanel.COMMENTS) }

        speedButton.setOnClickListener {
            SpeedSelectionDialogFragment(viewModel)
                .show(supportFragmentManager, "speedselectiondialog")
        }

        rotateButton.setOnClickListener {
            portraitMode = !portraitMode
            requestedOrientation = playerOrientation()
        }
        updateOrientationLayout(
            resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        )

        chaptersButton.setOnClickListener {
            ChapterSelectionDialogFragment(viewModel)
                .show(supportFragmentManager, "chapterselectiondialog")
        }

        qualityButton.setOnClickListener {
            QualitySelectionDialogFragment(viewModel)
                .show(supportFragmentManager, "qualityselectiondialog")
        }

        pipButton.setOnClickListener { pictureInPicture() }

        // Set marker color
        val timeBar = binding.playerView.findViewById<DefaultTimeBar>(R.id.exo_progress)
        timeBar.setAdMarkerColor(Color.WHITE)

        // The chapter's name over the bar while it's dragged, with or without trickplay pictures
        chapterScrubListener =
            ChapterScrubListener(
                binding.playerView.findViewById(R.id.chapter_note),
                timeBar,
                viewModel.player,
            )
        timeBar.addListener(chapterScrubListener!!)

        if (appPreferences.getValue(appPreferences.playerTrickplay)) {
            val imagePreview = binding.playerView.findViewById<ImageView>(R.id.image_preview)
            previewScrubListener = PreviewScrubListener(imagePreview, timeBar, viewModel.player)

            timeBar.addListener(previewScrubListener!!)
        }

        if (backgroundPlayback && isPipSupported) {
            ContextCompat.registerReceiver(
                this,
                pipControlReceiver,
                IntentFilter(ACTION_PIP_CONTROL),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            pipControlReceiverRegistered = true
        }

        if (intent.getBooleanExtra(EXTRA_SHOW_VIDEO, false)) viewModel.preferVideo()
        viewModel.initializePlayer(
            itemId = itemId,
            itemKind = itemKind ?: "",
            startFromBeginning = startFromBeginning,
            startPositionMs = intent.extras?.getLong("position", 0L),
            taPlaylistId = intent.extras?.getString("taPlaylistId"),
            shufflePlaylist = intent.getBooleanExtra("taPlaylistShuffle", false),
            jrwiAudioPostId = intent.extras?.getLong(EXTRA_JRWI_AUDIO, 0L)?.takeIf { it > 0 },
        )
        hideSystemUI()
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
                    delay(1000L)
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
            taPlaylistId = intent.extras?.getString("taPlaylistId"),
            shufflePlaylist = intent.getBooleanExtra("taPlaylistShuffle", false),
            jrwiAudioPostId = intent.extras?.getLong(EXTRA_JRWI_AUDIO, 0L)?.takeIf { it > 0 },
        )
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
            is PlayerViewModel.ItemPage.Jrwi ->
                audioPlayer.playJrwiFromVideo(page.postId, itemId, position)
            is PlayerViewModel.ItemPage.TubeArchivist ->
                audioPlayer.playTaVideoSound(
                    itemId = itemId,
                    videoId = page.videoId,
                    positionMs = position,
                    playlistId = page.playlistId,
                    jrwiItemId = page.jrwiItemId,
                )
            is PlayerViewModel.ItemPage.Jellyfin ->
                audioPlayer.playVideoSound(
                    itemId = page.itemId,
                    kind = if (page.isEpisode) BaseItemKind.EPISODE else BaseItemKind.MOVIE,
                    videoId = null,
                    positionMs = position,
                    playlistId = null,
                )
        }
        audioPlayer.requestOpen()
        finish()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_PORTRAIT)
        // The panel moves to the side or the bottom, once the screen has its new size
        if (sidePanel != null) {
            binding.root.doOnNextLayout {
                if (sidePanel == null) return@doOnNextLayout
                makeRoomForTranscript(0, animate = false)
                transcriptSpace = transcriptSpaceNow()
                makeRoomForTranscript(transcriptSpace.size, animate = false)
            }
        }
    }

    /**
     * In portrait the screen is too narrow for the title and all buttons in one row, so the buttons
     * move to a second row with less space between them.
     */
    private fun updateOrientationLayout(portrait: Boolean) {
        val topBar = binding.playerView.findViewById<LinearLayout>(R.id.top_bar) ?: return
        val titleRow = binding.playerView.findViewById<View>(R.id.title_row)
        val buttonsScroll = binding.playerView.findViewById<View>(R.id.extra_buttons_scroll)
        val extraButtons = binding.playerView.findViewById<LinearLayout>(R.id.extra_buttons)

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

        // Gaps between buttons. Dividers only go between visible buttons, so a hidden button
        // leaves no extra gap behind.
        val density = resources.displayMetrics.density
        extraButtons.dividerDrawable = gap(((if (portrait) 4 else 16) * density).toInt())
        extraButtons.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE

        binding.playerView
            .findViewById<ImageButton>(R.id.btn_rotate)
            ?.setImageResource(
                if (portrait) CoreR.drawable.ic_rotate_to_landscape
                else CoreR.drawable.ic_rotate_to_portrait
            )
        upright = portrait
        applyBackground()
    }

    private fun gap(width: Int) =
        GradientDrawable().apply {
            setSize(width, 1)
            setColor(Color.TRANSPARENT)
        }

    /**
     * Puts the optional buttons in the bars, or in the menu behind the cogwheel, in the order
     * chosen in settings, leaving out hidden ones. The cogwheel comes last in the top bar, when the
     * menu has something in it.
     */
    private fun applyButtonLayout(buttons: Map<PlayerButton, View>, menuButton: View) {
        val topBar = binding.playerView.findViewById<LinearLayout>(R.id.extra_buttons) ?: return
        val bottomBar = binding.playerView.findViewById<LinearLayout>(R.id.bottom_buttons) ?: return
        val density = resources.displayMetrics.density

        buttons.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        (menuButton.parent as? ViewGroup)?.removeView(menuButton)
        playerButtons = buttons
        val menu = mutableListOf<PlayerButton>()

        val layout = PlayerButtonLayout.parse(appPreferences.getValue(appPreferences.playerButtons))
        for (config in layout) {
            val view = buttons[config.button] ?: continue
            // A captions switch in a bar leaves picking the track to the menu
            if (
                config.button == PlayerButton.SUBTITLES &&
                    config.placement != PlayerButtonPlacement.HIDDEN
            ) {
                menu += config.button
            }
            val bar =
                when (config.placement) {
                    PlayerButtonPlacement.TOP -> topBar
                    PlayerButtonPlacement.BOTTOM -> bottomBar
                    PlayerButtonPlacement.MENU -> {
                        if (config.button !in menu) menu += config.button
                        continue
                    }
                    PlayerButtonPlacement.HIDDEN -> continue
                }
            // The bottom bar is slimmer, so its buttons are too
            val padding = ((if (bar == topBar) 16 else 12) * density).toInt()
            view.setPadding(padding, padding, padding, padding)
            bar.addView(
                view,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        menuButtons = menu
        // Always there: the menu also has tunneling and the playback info
        val padding = (16 * density).toInt()
        menuButton.setPadding(padding, padding, padding, padding)
        topBar.addView(
            menuButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** The menu behind the cogwheel, with what each setting is now. */
    private fun showPlayerMenu() {
        val state = viewModel.uiState.value
        val items = buildList {
            addAll(menuButtons.mapNotNull { menuItem(it, state) })
            // For finding out why sound and picture drift apart
            add(
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_arrow_down_up,
                    title = getString(PlayerR.string.player_tunneling),
                    value =
                        getString(
                            if (viewModel.tunnelingOn) PlayerR.string.player_on
                            else PlayerR.string.player_sleep_off
                        ),
                ) {
                    val on = !viewModel.tunnelingOn
                    viewModel.setTunneling(on)
                    Toast.makeText(
                            this@PlayerActivity,
                            if (on) PlayerR.string.player_tunneling_on
                            else PlayerR.string.player_tunneling_off,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            )
            add(
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_info,
                    title = getString(PlayerR.string.player_playback_info),
                    opensChoices = true,
                ) {
                    showPlaybackInfo()
                }
            )
        }
        if (items.isEmpty()) return
        PlayerMenuDialogFragment(items).show(supportFragmentManager, "playermenu")
    }

    /**
     * What's playing and how: formats, decoders, tunneling, frames, and how well sound and picture
     * are in step, kept current every second while it's open, so frames dropped while it plays show
     * up. Under it, what happened to sound and picture lately. Copy takes all of it, with the app
     * and the phone it's from, for telling someone what went wrong.
     */
    private fun showPlaybackInfo() {
        val padding = (24 * resources.displayMetrics.density).toInt()
        val text =
            TextView(this).apply {
                setTextIsSelectable(true)
                setPadding(padding, padding / 2, padding, 0)
                TextViewCompat.setTextAppearance(
                    this,
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                )
            }
        fun info(): String = buildString {
            append(
                viewModel.playbackInfo().joinToString("\n") { (label, value) -> "$label: $value" }
            )
            val record = viewModel.syncRecord()
            if (record.isNotEmpty()) {
                append("\n\n")
                append(record.joinToString("\n"))
            }
        }
        fun update() {
            text.text = info()
        }
        update()
        val updates = lifecycleScope.launch {
            while (true) {
                delay(1000)
                update()
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(PlayerR.string.player_playback_info)
            // More lines than fit the screen held sideways
            .setView(ScrollView(this).apply { addView(text) })
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(android.R.string.copy) { _, _ -> copyPlaybackInfo(info()) }
            .setOnDismissListener {
                updates.cancel()
                hideSystemUI()
            }
            .show()
    }

    /** Puts the Playback info on the clipboard, with which app and phone it's from. */
    private fun copyPlaybackInfo(info: String) {
        val version =
            try {
                packageManager.getPackageInfo(packageName, 0).versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        val text = buildString {
            append("Tubedroid ${version.orEmpty()}\n")
            append("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n\n")
            append(info)
        }
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(
            ClipData.newPlainText(getString(PlayerR.string.player_playback_info), text)
        )
        // From Android 13 the phone shows what was copied itself
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, PlayerR.string.player_playback_info_copied, Toast.LENGTH_SHORT)
                .show()
        }
    }

    /** The app's dark colours, with the accent picked in Settings, for what's over the video. */
    @Composable
    private fun PlayerTheme(content: @Composable () -> Unit) {
        FindroidTheme(
            darkTheme = true,
            dynamicColor = appPreferences.getValue(appPreferences.dynamicColors),
            accentColor = appPreferences.getValue(appPreferences.accentColor),
            content = content,
        )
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
                onShuffleChange = viewModel::setShufflePlaylist,
                onOpenPlaylist = {
                    upNextOpen = false
                    viewModel.uiState.value.taPlaylistId?.let(::openPlaylistPage)
                },
            )
        val panel =
            ComposeView(this).apply {
                setContent {
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    PlayerTheme {
                        CompositionLocalProvider(LocalTaBaseUrl provides viewModel.taBaseUrl) {
                            PlayerUpNextPanel(
                                open =
                                    upNextOpen &&
                                        (state.taPlaylistId != null || state.queue.isNotEmpty()),
                                upNext =
                                    PlayerUpNext(
                                        queue = state.queue,
                                        playlistName =
                                            state.taPlaylistName.orEmpty().takeIf {
                                                state.taPlaylistId != null
                                            },
                                        videos = state.taPlaylistVideos,
                                        currentVideoId = state.taVideoId,
                                        loop = state.loopPlaylist,
                                        shuffle = state.shufflePlaylist,
                                    ),
                                actions = actions,
                                onClose = { upNextOpen = false },
                            )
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

    /** Slides Up next open, with how far each video was watched brought up to date. */
    private fun openUpNext() {
        viewModel.refreshTaPlaylistVideos()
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
                        PlayerTheme {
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
                setContent {
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    val space = transcriptSpace
                    val size = with(LocalDensity.current) { space.size.toDp() }
                    // Out here, so closing the comments doesn't lose the place in them
                    val commentsState = remember(state.commentSource) { LazyListState() }
                    PlayerTheme {
                        CompositionLocalProvider(
                            LocalTaBaseUrl provides viewModel.taBaseUrl,
                            LocalJrwiBaseUrl provides viewModel.jrwiBaseUrl,
                        ) {
                            PlayerSidePanel(
                                panel = sidePanel,
                                jrwiLook = {
                                    it == SidePanel.TRANSCRIPT ||
                                        state.commentSource is CommentSource.Jrwi
                                },
                                wide = space.wide,
                                size = size,
                                onClose = { closeSidePanel() },
                                slideMillis = TRANSCRIPT_SLIDE_MS.toInt(),
                                locked = controlsLocked,
                            ) {
                                SidePanelContent(it, state, commentsState)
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
        state: PlayerViewModel.UiState,
        commentsState: LazyListState,
    ) {
        when (panel) {
            SidePanel.TRANSCRIPT ->
                state.transcriptPostId?.let { postId ->
                    JrwiTranscriptLines(
                        postId = postId,
                        transcripts = jrwiTranscripts,
                        positionMs = { viewModel.player.currentPosition },
                        onPlayFrom = { position ->
                            viewModel.player.seekTo(position)
                            viewModel.player.play()
                        },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        contentPadding = PaddingValues(MaterialTheme.spacings.small),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            SidePanel.COMMENTS ->
                state.commentSource?.let { source ->
                    PlayingCommentList(
                        source = source,
                        comments = playingComments,
                        listState = commentsState,
                        modifier = Modifier.fillMaxSize(),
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
     * zoomed to fill the screen goes back to fitting it while the panel is open. There's room for
     * one, so it takes the place of another that's open.
     */
    private fun openSidePanel(panel: SidePanel) {
        if (!canOpen(panel)) return
        upNextOpen = false
        binding.playerView.hideController()
        val another = sidePanel != null
        sidePanel = panel
        updateSidePanelButtons()
        if (another) return
        zoomBeforeTranscript = playerGestureHelper?.isZoomEnabled == true
        if (zoomBeforeTranscript) playerGestureHelper?.updateZoomMode(false)
        transcriptSpace = transcriptSpaceNow()
        makeRoomForTranscript(transcriptSpace.size, animate = true)
    }

    private fun closeSidePanel(animate: Boolean = true) {
        if (sidePanel == null) return
        sidePanel = null
        makeRoomForTranscript(0, animate)
        if (zoomBeforeTranscript) playerGestureHelper?.updateZoomMode(true)
        zoomBeforeTranscript = false
        updateSidePanelButtons()
    }

    /**
     * As bright as the buttons beside them whether their panel is open or not, as a dimmed one
     * reads as unavailable; the panel itself shows it's open.
     */
    private fun updateSidePanelButtons() {
        binding.playerView.findViewById<ImageButton>(R.id.btn_transcript)?.let {
            it.imageAlpha = 255
            it.contentDescription =
                getString(
                    if (sidePanel == SidePanel.TRANSCRIPT) CoreR.string.jrwi_transcript_hide
                    else CoreR.string.jrwi_transcript_show
                )
        }
        binding.playerView.findViewById<ImageButton>(R.id.btn_comments)?.let {
            it.imageAlpha = 255
            it.contentDescription =
                getString(
                    if (sidePanel == SidePanel.COMMENTS) CoreR.string.comments_hide
                    else CoreR.string.comments_show
                )
        }
        updateStateIcons()
    }

    // The accent of what's on, null while the player settings leave it off, and the icons drawn
    // last by button, so they're only made anew when something about them changed
    private var stateAccent: Int? = null
    private val stateIcons = mutableMapOf<Int, Triple<Int, Boolean, Int?>>()

    /**
     * The icons of the buttons that can be on: autoplay, looping, the sleep timer, captions and the
     * two panels. While one is on, the part of its icon that says so has the accent, or all of it
     * where it's a single shape; the other icons stay white, so the accent keeps meaning "on".
     */
    private fun updateStateIcons() {
        val state = viewModel.uiState.value
        stateIcon(
            R.id.btn_autoplay,
            if (state.autoplay) CoreR.drawable.ic_autoplay_on else CoreR.drawable.ic_autoplay_off,
            state.autoplay,
            CoreR.drawable.ic_autoplay_on_part,
        )
        stateIcon(
            R.id.btn_loop,
            if (state.loopVideo) CoreR.drawable.ic_loop_on else CoreR.drawable.ic_loop_off,
            state.loopVideo,
            CoreR.drawable.ic_loop_on_part,
        )
        // Filled in while the sleep timer runs
        stateIcon(
            R.id.btn_sleep_timer,
            if (state.sleepTimer != null) CoreR.drawable.ic_moon_filled else CoreR.drawable.ic_moon,
            state.sleepTimer != null,
            null,
        )
        stateIcon(
            R.id.btn_subtitle,
            CoreR.drawable.ic_closed_caption,
            state.subtitlesOn,
            CoreR.drawable.ic_closed_caption_part,
        )
        stateIcon(
            R.id.btn_transcript,
            CoreR.drawable.ic_transcript,
            sidePanel == SidePanel.TRANSCRIPT,
            CoreR.drawable.ic_transcript_part,
        )
        stateIcon(
            R.id.btn_comments,
            CoreR.drawable.ic_message_square,
            sidePanel == SidePanel.COMMENTS,
            null,
        )
    }

    /** Draws [icon] on the button [id], with [part] of it, or all of it, in the accent if [on]. */
    private fun stateIcon(id: Int, icon: Int, on: Boolean, part: Int?) {
        val button = binding.playerView.findViewById<ImageButton>(id) ?: return
        val accent = stateAccent.takeIf { on }
        val now = Triple(icon, on, accent)
        if (stateIcons[id] == now) return
        stateIcons[id] = now
        if (accent == null || part == null) {
            button.setImageResource(icon)
            button.imageTintList = accent?.let(ColorStateList::valueOf) ?: whiteIcons
            return
        }
        val whole = ContextCompat.getDrawable(this, icon)?.mutate() ?: return
        val lit = ContextCompat.getDrawable(this, part)?.mutate() ?: return
        whole.setTint(Color.WHITE)
        lit.setTint(accent)
        button.setImageDrawable(LitIcon(whole, lit))
    }

    // White, and dimmed while a button can't be used
    private val whiteIcons =
        ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, DISABLED_ICON_ALPHA),
                Color.WHITE,
            ),
        )

    /**
     * Where the transcript goes on the screen as it's held now: at the side, at most 40% of a
     * screen wider than tall; or at the bottom, below the video at the screen's width and room for
     * its controls.
     */
    private fun transcriptSpaceNow(): TranscriptSpace {
        val metrics = resources.displayMetrics
        val width = binding.root.width.takeIf { it > 0 } ?: metrics.widthPixels
        val height = binding.root.height.takeIf { it > 0 } ?: metrics.heightPixels
        val density = metrics.density
        return if (width > height) {
            val size = min((width * 0.4f).toInt(), (TRANSCRIPT_MAX_WIDTH_DP * density).toInt())
            TranscriptSpace(wide = true, size = size)
        } else {
            val video = (width * 9f / 16f + TRANSCRIPT_CONTROLS_DP * density).toInt()
            val player = max(video, (height * 0.4f).toInt()).coerceAtMost((height * 0.6f).toInt())
            TranscriptSpace(wide = false, size = height - player)
        }
    }

    /**
     * Moves the video and what's shown over it, such as the volume and brightness while they're
     * changed, [px] away from the screen's end or bottom, for the transcript there: gliding as the
     * transcript slides in or out with [animate].
     */
    private fun makeRoomForTranscript(px: Int, animate: Boolean) {
        transcriptAnimator?.cancel()
        transcriptAnimator = null
        val wide = transcriptSpace.wide
        if (!animate || transcriptShownPx == px) {
            moveForTranscript(px, wide)
            return
        }
        transcriptAnimator =
            ValueAnimator.ofInt(transcriptShownPx, px).apply {
                duration = TRANSCRIPT_SLIDE_MS
                // As the panel's slide: Material's fast out, slow in
                interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
                addUpdateListener { moveForTranscript(it.animatedValue as Int, wide) }
                start()
            }
    }

    private fun moveForTranscript(px: Int, wide: Boolean) {
        transcriptShownPx = px
        for (child in binding.root.children) {
            // The panels themselves stay over the whole screen
            if (child is ComposeView) continue
            val params = child.layoutParams as? FrameLayout.LayoutParams ?: continue
            val plain =
                plainMargins.getOrPut(child) { intArrayOf(params.marginEnd, params.bottomMargin) }
            params.marginEnd = plain[0] + if (wide) px else 0
            params.bottomMargin = plain[1] + if (wide) 0 else px
            child.layoutParams = params
        }
    }

    /** Opens the page of what's playing, from its title: its post, video, episode or movie. */
    private fun openItemPage() {
        val route =
            when (val page = viewModel.titlePage() ?: return) {
                is PlayerViewModel.ItemPage.Jrwi -> JrwiItemRoute(page.postId)
                is PlayerViewModel.ItemPage.TubeArchivist ->
                    TaVideoRoute(page.videoId, page.playlistId)
                is PlayerViewModel.ItemPage.Jellyfin ->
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
        val inWindow =
            isPipSupported &&
                try {
                    enterPictureInPictureMode(pipParams())
                } catch (e: RuntimeException) {
                    // Such as a video whose size isn't known yet
                    Timber.w(e, "Could not open the small window")
                    false
                }
        if (!inWindow) finishPlayback()
    }

    private fun menuItem(button: PlayerButton, state: PlayerViewModel.UiState): PlayerMenuItem? {
        val view = playerButtons[button] ?: return null
        // Like the buttons, a line only shows when it does something for this video, such as
        // chapters when there are some
        if (!view.isVisible) return null
        val off = getString(PlayerR.string.player_sleep_off)
        return when (button) {
            PlayerButton.AUTOPLAY ->
                PlayerMenuItem(
                    icon =
                        if (state.autoplay) CoreR.drawable.ic_autoplay_on
                        else CoreR.drawable.ic_autoplay_off,
                    title = getString(PlayerR.string.player_autoplay),
                    value = if (state.autoplay) getString(PlayerR.string.player_on) else off,
                ) {
                    view.performClick()
                }
            PlayerButton.LOOP ->
                PlayerMenuItem(
                    icon =
                        if (state.loopVideo) CoreR.drawable.ic_loop_on
                        else CoreR.drawable.ic_loop_off,
                    title = getString(PlayerR.string.player_loop),
                    value = if (state.loopVideo) getString(PlayerR.string.player_on) else off,
                ) {
                    view.performClick()
                }
            PlayerButton.LISTEN ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_headphones,
                    title = getString(PlayerR.string.player_audio_only),
                ) {
                    view.performClick()
                }
            PlayerButton.QUALITY ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_film,
                    title = getString(PlayerR.string.select_quality),
                    value =
                        when (state.currentQuality) {
                            StreamQuality.ORIGINAL -> getString(PlayerR.string.quality_original)
                            StreamQuality.AUDIO_ONLY -> getString(PlayerR.string.player_audio_only)
                            else -> state.currentQuality.key
                        },
                    opensChoices = true,
                ) {
                    view.performClick()
                }
            PlayerButton.SPEED -> {
                val speed = viewModel.playbackSpeed
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_gauge,
                    title = getString(PlayerR.string.player_playback_speed),
                    value = if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x",
                    opensChoices = true,
                ) {
                    view.performClick()
                }
            }
            PlayerButton.SUBTITLES ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_closed_caption,
                    title = getString(PlayerR.string.player_captions),
                    value = selectedTrackName(C.TRACK_TYPE_TEXT) ?: off,
                    opensChoices = true,
                ) {
                    TrackSelectionDialogFragment(C.TRACK_TYPE_TEXT, viewModel)
                        .show(supportFragmentManager, "trackselectiondialog")
                }
            PlayerButton.TRANSCRIPT ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_transcript,
                    title = getString(CoreR.string.jrwi_transcript),
                    value =
                        if (sidePanel == SidePanel.TRANSCRIPT) getString(PlayerR.string.player_on)
                        else off,
                ) {
                    view.performClick()
                }
            PlayerButton.COMMENTS ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_message_square,
                    title = getString(CoreR.string.ta_comments),
                    value =
                        if (sidePanel == SidePanel.COMMENTS) getString(PlayerR.string.player_on)
                        else off,
                ) {
                    view.performClick()
                }
            PlayerButton.LOCK ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_lock,
                    title = getString(PlayerR.string.player_lock_screen),
                ) {
                    view.performClick()
                }
            PlayerButton.SLEEP_TIMER ->
                PlayerMenuItem(
                    icon =
                        if (state.sleepTimer != null) CoreR.drawable.ic_moon_filled
                        else CoreR.drawable.ic_moon,
                    title = getString(PlayerR.string.player_sleep_timer),
                    value =
                        when (val timer = state.sleepTimer) {
                            null -> off
                            is PlayerViewModel.SleepTimer.At ->
                                getString(
                                    PlayerR.string.player_sleep_time_left,
                                    DateUtils.formatElapsedTime(timer.millisLeft / 1000),
                                )
                            PlayerViewModel.SleepTimer.EndOfVideo ->
                                getString(PlayerR.string.player_sleep_end_of_video)
                        },
                    opensChoices = true,
                ) {
                    view.performClick()
                }
            PlayerButton.PIP ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_picture_in_picture,
                    title = getString(PlayerR.string.player_picture_in_picture),
                ) {
                    view.performClick()
                }
            PlayerButton.AUDIO ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_speaker,
                    title = getString(PlayerR.string.player_audio_track),
                    value = selectedTrackName(C.TRACK_TYPE_AUDIO),
                    opensChoices = true,
                ) {
                    view.performClick()
                }
            PlayerButton.CHAPTERS ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_list_chapters,
                    title = getString(PlayerR.string.chapters),
                    opensChoices = true,
                ) {
                    view.performClick()
                }
            PlayerButton.PLAYLIST ->
                PlayerMenuItem(
                    icon = CoreR.drawable.ic_list_video,
                    title = getString(PlayerR.string.player_playlist),
                    value = state.taPlaylistName,
                    opensChoices = true,
                ) {
                    openUpNext()
                }
            PlayerButton.ROTATE ->
                PlayerMenuItem(
                    icon =
                        if (
                            resources.configuration.orientation ==
                                Configuration.ORIENTATION_PORTRAIT
                        )
                            CoreR.drawable.ic_rotate_to_landscape
                        else CoreR.drawable.ic_rotate_to_portrait,
                    title = getString(PlayerR.string.player_rotate_screen),
                ) {
                    view.performClick()
                }
        }
    }

    /** The name of the audio or subtitle track playing, or null when none is. */
    private fun selectedTrackName(type: @C.TrackType Int): String? {
        val groups =
            viewModel.player.currentTracks.groups.filter { it.type == type && it.isSupported }
        val index = groups.indexOfFirst { it.isSelected }
        return if (index >= 0) groups.getTrackNames().getOrNull(index) else null
    }

    private fun onControllerVisibilityChanged(visibility: Int) {
        if (visibility == View.GONE && !isInPictureInPictureMode) {
            hideSystemUI()
        }
        if (skipButtonTimeoutExpired && hasCurrentSegment) {
            skipSegmentButton.visibility = visibility
        }
        fadeController(visibility)
    }

    /**
     * The player shows and hides its controls instantly; this fades them instead. To fade out, the
     * controls are made visible again right after the player hides them, and hidden for real once
     * they are fully transparent. Showing them again in the middle of a fade picks up from there.
     */
    private fun fadeController(visibility: Int) {
        val controller = binding.playerView.findViewById<View>(R.id.exo_controller) ?: return
        controller.animate().cancel()

        if (isInPictureInPictureMode || !binding.playerView.useController) {
            controllerFadingOut = false
            controller.alpha = 1f
            return
        }

        if (visibility == View.VISIBLE) {
            if (!controllerFadingOut) controller.alpha = 0f
            controllerFadingOut = false
            controller.animate().alpha(1f).setDuration(CONTROLS_FADE_IN_MS)
        } else {
            controllerFadingOut = true
            controller.visibility = View.VISIBLE
            controller.animate().alpha(0f).setDuration(CONTROLS_FADE_OUT_MS).withEndAction {
                controllerFadingOut = false
                controller.visibility = View.GONE
                controller.alpha = 1f
            }
        }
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
        if (backgroundPlayer?.get() === this) backgroundPlayer = null
    }

    override fun onResume() {
        super.onResume()
        if (enterPipOnResume) {
            enterPipOnResume = false
            val entered =
                try {
                    enterPictureInPictureMode(pipParams())
                } catch (e: Exception) {
                    Timber.w(e, "Could not reopen picture-in-picture")
                    false
                }
            if (!entered) {
                pipReopenFailed = true
                restoreOrientationAfterPip = false
                requestedOrientation = playerOrientation()
                moveTaskToBack(true)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Playing on with nothing on screen: opening the app brings it back as a small window
        if (!isFinishing && backgroundPlayback && isPipSupported && !pipReopenFailed) {
            backgroundPlayer = WeakReference(this)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                appPreferences.getValue(appPreferences.playerPipGesture) &&
                viewModel.player.isPlaying &&
                !isControlsLocked
        ) {
            pictureInPicture()
        }
    }

    private fun finishPlayback() {
        // Stops the sound together with the picture. With background playback on, the player
        // would otherwise keep going until the screen has finished closing.
        viewModel.player.playWhenReady = false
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

    private fun pipParams(
        enableAutoEnter: Boolean = viewModel.player.isPlaying
    ): PictureInPictureParams {
        val displayAspectRatio = Rational(binding.playerView.width, binding.playerView.height)

        val aspectRatio =
            binding.playerView.player?.videoSize?.let {
                Rational(
                    it.width.coerceAtMost((it.height * 2.39f).toInt()),
                    it.height.coerceAtMost((it.width * 2.39f).toInt()),
                )
            }

        val sourceRectHint =
            if (displayAspectRatio < aspectRatio!!) {
                val space =
                    ((binding.playerView.height -
                            (binding.playerView.width.toFloat() / aspectRatio.toFloat())) / 2)
                        .toInt()
                Rect(
                    0,
                    space,
                    binding.playerView.width,
                    (binding.playerView.width.toFloat() / aspectRatio.toFloat()).toInt() + space,
                )
            } else {
                val space =
                    ((binding.playerView.width -
                            (binding.playerView.height.toFloat() * aspectRatio.toFloat())) / 2)
                        .toInt()
                Rect(
                    space,
                    0,
                    (binding.playerView.height.toFloat() * aspectRatio.toFloat()).toInt() + space,
                    binding.playerView.height,
                )
            }

        val builder =
            PictureInPictureParams.Builder()
                .setAspectRatio(aspectRatio)
                .setSourceRectHint(sourceRectHint)

        if (backgroundPlayback) {
            // Custom buttons replace the default media buttons, so play/pause is added as well
            builder.setActions(pipActions(viewModel.player.isPlaying))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(enableAutoEnter)
        }

        return builder.build()
    }

    // Whether the player shows a JRWI episode in JRWI mode's purple
    private var jrwiLook = false

    // The accent of the JRWI episode's show, the archiver's purple until it's known
    private var jrwiAccent = JrwiPurple.Accent.toArgb()

    // The player's main colour, around an upright video and behind the controls
    private var mainColor = Color.BLACK
    private var upright = false

    /**
     * Shows a JRWI episode, archived or on YouTube, in the archiver's dark purple with its show's
     * accent. Other videos have the app's grey and its accent.
     */
    private fun applyJrwiLook(jrwi: Boolean) {
        if (jrwi == jrwiLook) return
        jrwiLook = jrwi
        applyPlayerColors()
    }

    /** Keeps [jrwiAccent] that of the show playing, also when it's picked anew meanwhile. */
    private suspend fun followShowAccent() {
        val colors = JrwiShowColors.get(this)
        val pictures =
            EntryPointAccessors.fromApplication(applicationContext, KeptOnPhone::class.java)
                .jrwiShowPictures()
        viewModel.uiState
            .map { it.jrwiShow }
            .distinctUntilChanged()
            .collectLatest { show ->
                if (show != null) colors.findAccent(this, pictures, show)
                snapshotFlow { jrwiPlayerAccent(show?.let(colors::accent)).toArgb() }
                    .collect { accent ->
                        if (accent == jrwiAccent) return@collect
                        jrwiAccent = accent
                        if (jrwiLook) applyPlayerColors()
                    }
            }
    }

    /**
     * Pops the play/pause button when it's pressed, and only then: the player also stops for a
     * moment while it loads after a skip. The press itself is left to the player's own controls,
     * which is why this watches the touch instead of taking the button's click.
     */
    @Suppress("ClickableViewAccessibility")
    private fun popPlayPauseWhenPressed() {
        binding.playerView.findViewById<ImageButton>(R.id.exo_play_pause)?.setOnTouchListener {
            button,
            event ->
            // Not when the finger has slid off it before letting go
            val onButton =
                event.x in 0f..button.width.toFloat() && event.y in 0f..button.height.toFloat()
            if (event.actionMasked == MotionEvent.ACTION_UP && onButton) pop(button)
            false
        }
    }

    /**
     * A tap on the time switches between how far the video is and how long until it ends, which is
     * remembered. That takes the playback speed into account, as the audio player's does.
     */
    private fun switchTimeWhenTapped() {
        val pill = binding.playerView.findViewById<View>(R.id.time_pill) ?: return
        val position = pill.findViewById<TextView>(R.id.exo_position) ?: return
        val duration = pill.findViewById<TextView>(R.id.exo_duration) ?: return
        val left = pill.findViewById<TextView>(R.id.time_left) ?: return
        fun show() {
            // Read from the times shown, so it goes along while the bar is dragged
            val total = secondsOf(duration.text)
            val speed = binding.playerView.player?.playbackParameters?.speed ?: 1f
            val seconds = ((total - secondsOf(position.text)).coerceAtLeast(0) / speed).toLong()
            // A live video has no end
            val showLeft = total > 0 && appPreferences.getValue(appPreferences.playerTimeLeft)
            if (showLeft) left.text = getString(PlayerR.string.player_time_left, clock(seconds))
            left.isVisible = showLeft
            position.isVisible = !showLeft
        }
        position.doAfterTextChanged { show() }
        duration.doAfterTextChanged { show() }
        pill.setOnClickListener {
            appPreferences.setValue(
                appPreferences.playerTimeLeft,
                !appPreferences.getValue(appPreferences.playerTimeLeft),
            )
            show()
        }
        ViewCompat.replaceAccessibilityAction(
            pill,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getString(PlayerR.string.player_time_switch),
            null,
        )
        show()
    }

    /** The seconds in a time as the player writes it, such as 1:02:03. */
    private fun secondsOf(time: CharSequence): Long =
        time.split(':').fold(0L) { sum, part ->
            // In the phone's own digits, which may not be 0 to 9
            sum * 60 + part.mapNotNull { it.digitToIntOrNull() }.fold(0L) { n, d -> n * 10 + d }
        }

    private fun clock(seconds: Long): String = DateUtils.formatElapsedTime(seconds)

    /**
     * A short pop of a button: it dips and springs back. Android's animation scale applies, so it
     * doesn't move with animations turned off.
     */
    private fun pop(button: View) {
        button.animate().cancel()
        button.scaleX = 0.82f
        button.scaleY = 0.82f
        button
            .animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260)
            .setInterpolator(android.view.animation.OvershootInterpolator(2.2f))
            .start()
    }

    /**
     * The player's colours: the app's dark grey behind the controls and in the pills, or the
     * archiver's dark purple for a JRWI episode, with the accent on the progress bar, the channel's
     * name and Up next. The play button, the time played, the cogwheel and what's on have the
     * accent too, unless that's turned off in the player settings; the other buttons are white.
     */
    private fun applyPlayerColors() {
        val accentControls = appPreferences.getValue(appPreferences.playerAccentControls)
        val scheme =
            darkAppColorScheme(
                context = this,
                dynamicColor = appPreferences.getValue(appPreferences.dynamicColors),
                accent = appPreferences.getValue(appPreferences.accentColor),
            )
        mainColor = (if (jrwiLook) JrwiColors.Header else scheme.background).toArgb()
        val pill = (if (jrwiLook) JrwiPurple.Card else scheme.surfaceContainerHigh).toArgb()
        val accent = if (jrwiLook) jrwiAccent else scheme.primary.toArgb()
        val onAccent = (if (jrwiLook) JrwiPurple.Ink else scheme.onPrimary).toArgb()
        val pillTint = ColorStateList.valueOf(pill)
        val player = binding.playerView
        applyBackground()
        player
            .findViewById<View>(R.id.player_controls)
            ?.setBackgroundColor(ColorUtils.setAlphaComponent(mainColor, SHADE_ALPHA))
        listOf(R.id.player_controls, R.id.locked_player_view).forEach { id ->
            player.findViewById<ViewGroup>(id)?.let { tintImageButtons(it, whiteIcons) }
        }
        // All were just made white, so those that are on are drawn again
        stateAccent = accent.takeIf { accentControls }
        stateIcons.clear()
        updateStateIcons()
        player.findViewById<ImageButton>(R.id.exo_play_pause)?.apply {
            backgroundTintList = if (accentControls) ColorStateList.valueOf(accent) else pillTint
            imageTintList = ColorStateList.valueOf(if (accentControls) onAccent else Color.WHITE)
        }
        player.findViewById<ImageButton>(R.id.btn_menu)?.imageTintList =
            if (accentControls) ColorStateList.valueOf(accent) else whiteIcons
        listOf(R.id.time_pill, R.id.bottom_buttons_scroll, R.id.btn_skip_segment).forEach { id ->
            player.findViewById<View>(id)?.backgroundTintList = pillTint
        }
        // These keep how see-through they are
        listOf(R.id.up_next_card, R.id.after_choice_card, R.id.chapter_note).forEach { id ->
            player.findViewById<View>(id)?.backgroundTintList = ColorStateList.valueOf(mainColor)
        }
        listOf(R.id.exo_position, R.id.time_left).forEach { id ->
            player
                .findViewById<TextView>(id)
                ?.setTextColor(if (accentControls) accent else Color.WHITE)
        }
        player.findViewById<TextView>(R.id.video_subtitle)?.setTextColor(accent)
        player.findViewById<DefaultTimeBar>(R.id.exo_progress)?.apply {
            setPlayedColor(accent)
            setScrubberColor(accent)
        }
        player.findViewById<Button>(R.id.up_next_play)?.apply {
            backgroundTintList = ColorStateList.valueOf(accent)
            setTextColor(onAccent)
        }
    }

    /** The main colour around an upright video; black beside one that has the screen's width. */
    private fun applyBackground() {
        binding.playerView.setBackgroundColor(if (upright) mainColor else Color.BLACK)
    }

    /** Leaves out the bottom buttons' pill while none of them shows, as they come and go. */
    private fun hideEmptyBottomPill() {
        val buttons = binding.playerView.findViewById<LinearLayout>(R.id.bottom_buttons) ?: return
        val pill = binding.playerView.findViewById<View>(R.id.bottom_buttons_scroll) ?: return
        pill.clipToOutline = true
        buttons.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            pill.isInvisible = buttons.children.none { it.isVisible }
        }
    }

    private fun tintImageButtons(group: ViewGroup, tint: ColorStateList) {
        for (child in group.children) {
            when (child) {
                is ImageButton -> child.imageTintList = tint
                is ViewGroup -> tintImageButtons(child, tint)
            }
        }
    }

    private fun pipActions(isPlaying: Boolean): List<RemoteAction> {
        val playPause =
            if (isPlaying) {
                pipAction(
                    CoreR.drawable.ic_pause,
                    getString(PlayerR.string.player_pip_pause),
                    PIP_CONTROL_PAUSE,
                )
            } else {
                pipAction(
                    CoreR.drawable.ic_play,
                    getString(PlayerR.string.player_pip_play),
                    PIP_CONTROL_PLAY,
                )
            }
        val background =
            pipAction(
                CoreR.drawable.ic_headphones,
                getString(PlayerR.string.player_pip_background),
                PIP_CONTROL_BACKGROUND,
            )
        // Android puts these in a row in the middle at the bottom, so an empty one on the left
        // puts play and pause in the middle with the headphones to its right
        return listOf(pipSpacer(), playPause, background)
    }

    /** A button that can't be seen or pressed, to take up a place in the window's row. */
    private fun pipSpacer(): RemoteAction {
        val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val intent = Intent(ACTION_PIP_CONTROL).setPackage(packageName)
        val pendingIntent =
            PendingIntent.getBroadcast(this, PIP_CONTROL_NONE, intent, PendingIntent.FLAG_IMMUTABLE)
        return RemoteAction(Icon.createWithBitmap(empty), " ", " ", pendingIntent).apply {
            isEnabled = false
        }
    }

    private fun pipAction(iconRes: Int, title: String, control: Int): RemoteAction {
        val intent =
            Intent(ACTION_PIP_CONTROL).setPackage(packageName).putExtra(EXTRA_PIP_CONTROL, control)
        val pendingIntent =
            PendingIntent.getBroadcast(this, control, intent, PendingIntent.FLAG_IMMUTABLE)
        return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pendingIntent)
    }

    private val pipControlReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_PIP_CONTROL) return
                when (intent.getIntExtra(EXTRA_PIP_CONTROL, 0)) {
                    PIP_CONTROL_PLAY -> viewModel.player.play()
                    PIP_CONTROL_PAUSE -> viewModel.player.pause()
                    PIP_CONTROL_BACKGROUND -> {
                        // Closes the window; the player keeps going in the background
                        continueInBackgroundAfterPip = true
                        moveTaskToBack(true)
                    }
                }
            }
        }

    private var pipControlReceiverRegistered = false

    /**
     * The show's next episode goes on in its audio, in the app's audio player, which opens over the
     * app when it's in front; this player closes.
     */
    private fun continueInAudio(postId: Long) {
        releaseSession()
        handedToAudio = true
        audioPlayer.takeOverMediaCard()
        audioPlayer.playJrwi(postId)
        audioPlayer.requestOpen()
        finishPlayback()
    }

    // The video went on in the audio player, whose card takes the video's place by itself
    private var handedToAudio = false

    override fun onDestroy() {
        // Closed for good: Android keeps the video's card, so the audio player's comes back over it
        if (isFinishing && !handedToAudio) audioPlayer.reclaimMediaCard()
        if (backgroundPlayer?.get() === this) backgroundPlayer = null
        if (pipControlReceiverRegistered) {
            unregisterReceiver(pipControlReceiver)
            pipControlReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun pictureInPicture() {
        if (!isPipSupported) {
            return
        }

        try {
            enterPictureInPictureMode(pipParams())
        } catch (_: IllegalArgumentException) {}
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.isInPictureInPictureMode = isInPictureInPictureMode
        inPip = isInPictureInPictureMode
        overOtherApps.inSmallWindow(isInPictureInPictureMode)
        when (isInPictureInPictureMode) {
            true -> {
                upNextOpen = false
                // The small window shows the video alone
                closeSidePanel(animate = false)
                binding.playerView.useController = false
                skipSegmentButton.isVisible = false

                wasZoom = playerGestureHelper?.isZoomEnabled == true
                playerGestureHelper?.updateZoomMode(false)

                // Brightness mode Auto
                window.attributes =
                    window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
            }

            false -> {
                binding.playerView.useController = true
                playerGestureHelper?.updateZoomMode(wasZoom)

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

private const val ACTION_PIP_CONTROL = "dev.jdtech.jellyfin.PIP_CONTROL"
private const val EXTRA_REOPEN_IN_PIP = "reopenInPip"

/** The post ID of a JRWI episode's audio, to play from the archiver rather than Jellyfin. */
const val EXTRA_JRWI_AUDIO = "jrwiAudioPostId"

/** Shows the picture even when Settings stream only the sound, as asked from the audio player. */
const val EXTRA_SHOW_VIDEO = "showVideo"
private const val EXTRA_PIP_CONTROL = "control"
private const val PIP_CONTROL_PLAY = 1
private const val PIP_CONTROL_PAUSE = 2
private const val PIP_CONTROL_BACKGROUND = 3

// The empty button in the small window's row, which does nothing
private const val PIP_CONTROL_NONE = 0
private const val CONTROLS_FADE_IN_MS = 150L

/** Where the transcript is beside the video, and how wide or tall in pixels. */
private data class TranscriptSpace(val wide: Boolean, val size: Int)

// The transcript at the side is at most this wide, and below the video leaves the video's
// controls this much room
private const val TRANSCRIPT_MAX_WIDTH_DP = 420
private const val TRANSCRIPT_CONTROLS_DP = 120
private const val TRANSCRIPT_SLIDE_MS = 250L
private const val CONTROLS_FADE_OUT_MS = 250L

// About 38%, as Material uses for disabled icons
private const val DISABLED_ICON_ALPHA = 97

// How much of the main colour lies over the video while the controls show, out of 255
private const val SHADE_ALPHA = 170
