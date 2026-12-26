package dev.jdtech.jellyfin.player.local.presentation

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.jrwi.JrwiAfterEpisode
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.links.jellyfinUuid
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.AvSyncGuard
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.LastPlayed
import dev.jdtech.jellyfin.player.local.domain.PlayedDownload
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.QueuedItem
import dev.jdtech.jellyfin.player.local.domain.SYNC_WATCH_MS
import dev.jdtech.jellyfin.player.local.domain.TrickplaySheets
import dev.jdtech.jellyfin.player.local.domain.offlineAwareMediaSources
import dev.jdtech.jellyfin.playqueue.PlayQueue
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.PlayedRule
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.repository.WatchedAgain
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaNowPlaying
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

@HiltViewModel
class PlayerViewModel
@Inject
constructor(
    private val application: Application,
    private val playlistManager: PlaylistManager,
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val savedStateHandle: SavedStateHandle,
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val taPlaylistSessions: TaPlaylistSessions,
    private val taPlaylists: TaPlaylistRepository,
    private val playQueue: PlayQueueStore,
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val playedDownloads: PlayedDownloads,
    private val showNext: JrwiShowNext,
    private val progressSync: CoordinatorProgressSync,
    private val streams: ServerStreams,
    private val lastPlayed: LastPlayed,
) : ViewModel(), Player.Listener {
    val player: Player

    private val _uiState =
        MutableStateFlow(
            UiState(
                currentItemTitle = "",
                currentSegment = null,
                currentSkipButtonStringRes = R.string.player_controls_skip_intro,
                currentTrickplay = null,
                currentChapters = emptyList(),
                fileLoaded = false,
                currentQuality = StreamQuality.ORIGINAL,
                canChangeQuality = false,
            )
        )
    val uiState = _uiState.asStateFlow()

    private val eventsChannel = Channel<PlayerEvents>()
    val eventsChannelFlow = eventsChannel.receiveAsFlow()

    data class UiState(
        val currentItemTitle: String,
        /** The channel of the video, or the show of the episode, under the title. */
        val currentItemSubtitle: String? = null,
        val currentSegment: FindroidSegment?,
        val currentSkipButtonStringRes: Int,
        val currentTrickplay: Trickplay?,
        val currentChapters: List<PlayerChapter>,
        val fileLoaded: Boolean,
        val currentQuality: StreamQuality,
        /** False for downloaded items, which play from the device. */
        val canChangeQuality: Boolean,
        /** Whether the current item has subtitles to choose from. */
        val hasSubtitles: Boolean = false,
        /** Whether a subtitle track is showing. */
        val subtitlesOn: Boolean = false,
        /** Whether only the sound of the current item is streamed. */
        val isAudioOnly: Boolean = false,
        /** Whether the next video plays on its own when this one ends. */
        val autoplay: Boolean = true,
        /** Whether the video starts over when it ends, for this player only. */
        val loopVideo: Boolean = false,
        /** The video that plays next, shown while the current one is about to end. */
        val upNext: UpNext? = null,
        /**
         * Once a JRWI episode with a Just Rolled With It about it has ended: where to go next,
         * asked for a few seconds before the setting's choice plays.
         */
        val afterChoice: AfterChoice? = null,
        /** The sleep timer, when one is set. */
        val sleepTimer: SleepTimer? = null,
        /** The TubeArchivist playlist playing, and its name. */
        val taPlaylistId: String? = null,
        val taPlaylistName: String? = null,
        /** Whether the playlist starts over after its last video. */
        val loopPlaylist: Boolean = false,
        /** Whether the playlist plays in a random order. */
        val shufflePlaylist: Boolean = false,
        /** The playlist's videos in the order they play in, for the playlist in the player. */
        val taPlaylistVideos: List<TaVideo> = emptyList(),
        /** Which of them is playing, or null while a video of the play queue does. */
        val taVideoId: String? = null,
        /** What waits in the play queue, before the rest of the playlist. */
        val queue: List<PlayQueueEntry> = emptyList(),
        /** Whether it's a JRWI episode, archived or on YouTube, for the player's JRWI look. */
        val isJrwi: Boolean = false,
        /** The show of that episode, whose accent the player takes. */
        val jrwiShow: String? = null,
        /**
         * The JRWI post whose transcript follows what plays, timed in its timeline: the episode's
         * video, or its audio while that plays here. Null without a transcript (v0.23).
         */
        val transcriptPostId: Long? = null,
        /** Whose comments go with what plays, as its page has them; null without such a page. */
        val commentSource: CommentSource? = null,
    )

    /**
     * The video that's about to play, in how many seconds, and a picture of it to load: a
     * downloaded copy or one on the server. With [inAudio] the next episode goes on in the app's
     * audio player rather than this one.
     */
    data class UpNext(
        val title: String,
        val secondsLeft: Int,
        val image: String? = null,
        val inAudio: Boolean = false,
    )

    /**
     * Where to go once an episode a Just Rolled With It is about has ended: the Rolled, already
     * watched when [rolledWatched], or the next episode ([nextTitle], null after the show's last).
     * [rolledFirst] is what plays when [secondsLeft] runs out.
     */
    data class AfterChoice(
        /** Null after the last Rolled in its tab, when only the next episode is offered. */
        val rolledTitle: String?,
        val rolledImage: String?,
        val rolledWatched: Boolean,
        val nextTitle: String?,
        val nextImage: String?,
        val rolledFirst: Boolean,
        /** Null with autoplay off: nothing plays until one is picked. */
        val secondsLeft: Int?,
        /** What ended was a Rolled itself, and the one offered is the next in its tab. */
        val nextRolled: Boolean = false,
        /** The next episode goes on in its audio, in the app's audio player. */
        val nextAudio: Boolean = false,
        /** The Rolled plays in its audio, in the app's audio player. */
        val rolledAudio: Boolean = false,
        /** The next episode's other version to offer, `audio` or `video`; null with none. */
        val otherVersion: String? = null,
    )

    /** When the sleep timer stops playback. */
    sealed interface SleepTimer {
        /** Pauses at this moment, in [SystemClock.elapsedRealtime] milliseconds. */
        data class At(val endsAt: Long) : SleepTimer {
            val millisLeft: Long
                get() = (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        }

        /** Stops when the video ends, without the next one playing. */
        data object EndOfVideo : SleepTimer
    }

    private var items: MutableList<PlayerItem> = mutableListOf()

    // The item that was already put back in step, so it is only done once per item
    private var resyncedMediaId: String? = null
    private var resyncJob: Job? = null

    // Watches sound and picture staying in step while a video plays, and what happened to them
    private val syncGuard = AvSyncGuard(appPreferences.getValue(appPreferences.playerSyncGuard))
    private var syncWatchJob: Job? = null

    // What fetches and reads the scrubbing thumbnails of the video that's playing, and which video
    // they're of
    private var trickplayJob: Job? = null
    private var trickplayMediaId: String? = null

    // Whether each video is put back in step once it has played for a moment, needed or not
    private val resyncAfterStart = appPreferences.getValue(appPreferences.playerResyncAfterStart)

    // Whether playback was tunneled when the picture was last turned off, as it will be again
    // when it comes back
    private var tunneledBeforeHidden = false

    // Counts down to pausing, for the sleep timer
    private var sleepJob: Job? = null

    // Whether the next video plays when one ends: JRWI episodes have a setting of their own
    private val autoplay: Boolean
        get() = appPreferences.getValue(autoplayPreference())

    private fun autoplayPreference() =
        if (jrwiItem != null) appPreferences.playerAutoplayJrwi else appPreferences.playerAutoplay

    // Asked for in this player only, and not kept for the next one
    private var loopVideo = false

    // Where this player last told the archive, TubeArchivist and Jellyfin the video was, for each
    // that took it, so a place another device saved since can be told from its own
    private var savedJrwiMs: Long? = null
    private var savedTaMs: Long? = null
    private var savedJellyfinMs: Long? = null
    private var catchUpJob: Job? = null

    // A TubeArchivist video that's the YouTube upload of a JRWI episode whose members-only video
    // is archived too: not linked, as the episode's progress stays with the archived video, but
    // watched through it the episode counts as watched, as playing either version does
    private var uploadOfItemId: Long? = null
    private var uploadMarkedFor: Long? = null
    private var upNextCancelledFor: String? = null

    // Whether the playlist starts over after its last video, as on YouTube. Only for this time
    // the player is open
    private var loopPlaylist = false

    /**
     * What plays after the current video once nothing waits in the play queue: the next of the
     * playlist or season it's from ([playlistManager]), or of its JRWI show. Kept as it is while a
     * queued video plays, as that comes in between.
     */
    private var sourceNext: PlayerItem? = null

    /** The media ID of the JRWI episode whose show has decided [sourceNext]. */
    private var jrwiNextFor: String? = null

    /** The media ID of the video that last started. */
    private var startedMediaId: String? = null

    /** The first video of the play queue that Jellyfin has, which plays before [sourceNext]. */
    private var queuedNext: QueuedItem? = null
    private var queuedJob: Job? = null

    /**
     * The media ID of the video a queued one was played after, while a queued one plays: what comes
     * after that video comes after the queue.
     */
    private var queuedAfter: String? = null

    /** What the queued video playing is, a Jellyfin `BaseItemKind` name. */
    private var queuedKind: String? = null

    /** Where videos the player goes on to start, in milliseconds, by their media ID. */
    private val startAt = mutableMapOf<String, Long>()

    // The TubeArchivist playlist being played through, if the video was started from one
    // Also told to the menu, which offers to open the playlist
    private var taPlaylistId: String? = null
        set(value) {
            field = value
            _uiState.update {
                it.copy(taPlaylistId = value, taPlaylistName = taPlaylistName.ifBlank { null })
            }
        }

    private var taPlaylistName: String = ""

    // Switching to sound only while the player is in the background
    private var backgroundAudioOnlyJob: Job? = null
    private var qualityBeforeBackground: StreamQuality? = null

    private val trackSelector = DefaultTrackSelector(application)

    // The names of the decoders in use, which only ExoPlayer's events tell. Before the player is
    // made, which listens with it
    private var videoDecoderName: String? = null
    private var audioDecoderName: String? = null
    private val decoderNames =
        object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                videoDecoderName = decoderName
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                audioDecoderName = decoderName
            }
        }

    var playWhenReady = true
    private var currentMediaItemIndex = savedStateHandle["mediaItemIndex"] ?: 0
    private var playbackPosition: Long = savedStateHandle["position"] ?: 0

    /** The kind of item the player was opened with, a Jellyfin `BaseItemKind` name. */
    private var startKind = "Episode"

    /** Whether [initializePlayer] has run in this view model, which then starts other videos. */
    private var started = false
    private var currentMediaItemSegments: List<FindroidSegment> = emptyList()

    // TubeArchivist: the video ID of the current item, its SponsorBlock segments and when its
    // progress was last saved there
    // Also told to the app's pages, which mark the video while it's open here
    private var taVideoId: String? = null
        set(value) {
            field = value
            TaNowPlaying.set(value, isPlayingNow)
            updateCommentSource()
        }

    /**
     * The Jellyfin item whose TubeArchivist video was looked up, which [taVideoId] belongs to (null
     * when it has none). Null while the current item's lookup is still going.
     */
    private var taVideoItemId: String? = null

    /**
     * The TubeArchivist video of [mediaId], or null when [taVideoId] belongs to another item: just
     * after a change of video it's still the last one's until the new one is looked up.
     */
    private fun taVideoIdFor(mediaId: String?): String? = taVideoId?.takeIf {
        mediaId != null && taVideoItemId == mediaId
    }

    private var isPlayingNow = false
    private var taSegments: List<FindroidSegment> = emptyList()
    private var taLastReport = 0L

    /** Takes the watched mark off what's watched again. */
    private val watchedAgain by lazy { WatchedAgain(taApi, progressSync, jrwiPlayerId) }
    private var coordinatorLastReport = 0L

    // JRWI: the archiver's item of what's playing, whose video and audio share one position, and
    // the media ID of its audio while the audio is what's playing
    private var jrwiItem: JrwiItem? = null
        set(value) {
            field = value
            _uiState.update {
                it.copy(
                    isJrwi = value != null,
                    jrwiShow = value?.show,
                    transcriptPostId = value?.let(::transcriptPost),
                    autoplay = autoplay,
                )
            }
            updateCommentSource()
        }

    /** The page that the title opens says whose comments they are ([titlePage]). */
    private fun updateCommentSource() {
        val jrwi = jrwiItem
        val videoId =
            if (taVideoId == null) null else taVideoIdFor(player.currentMediaItem?.mediaId)
        val source =
            when {
                jrwi != null &&
                    (videoId == null || appPreferences.getValue(appPreferences.playerJrwiTitles)) ->
                    CommentSource.Jrwi.of(jrwi, audio = playsJrwiAudio(jrwi))
                else -> videoId?.let { CommentSource.TubeArchivist(it) }
            }
        _uiState.update { it.copy(commentSource = source) }
    }

    private fun playsJrwiAudio(item: JrwiItem): Boolean =
        item.audio?.let { jrwiAudioMediaId == jrwiAudioMediaId(it.postId).toString() } == true

    /** The post whose transcript lines are timed for what plays of [item]: its audio or video. */
    private fun transcriptPost(item: JrwiItem): Long? =
        item.transcriptPost(audio = playsJrwiAudio(item))

    /**
     * The JRWI show's next episode when it goes on in its audio, by the media ID of the episode
     * playing: the app's audio player takes over once this one ends, as its audio is downloaded and
     * its video isn't, or the settings pick audio.
     */
    private var jrwiAudioNext: Pair<String, JrwiItem>? = null

    /** The JRWI show's next episode after the episode playing, by its media ID. */
    private var jrwiNextItem: Pair<String, JrwiItem>? = null

    /** The next episode's other version than the one it goes on in, by the playing media ID. */
    private var jrwiNextOther: Pair<String, NextOther>? = null

    /** A next episode's version picked on the "where to next" card in place of its default. */
    private sealed interface NextOther {
        data class AsAudio(val item: JrwiItem) : NextOther

        data class AsVideo(val playerItem: PlayerItem, val startMs: Long?) : NextOther
    }

    /**
     * The Just Rolled With It to offer once the episode playing as the key ends, and from where.
     */
    private var jrwiRolled: Pair<String, RolledOffer>? = null

    /**
     * A Just Rolled With It played after an episode, by its archiver ID, and the episode to go on
     * to after it: the one after that episode, not after the Rolled in its own tab.
     */
    private var afterRolled: Pair<Long, JrwiItem?>? = null
    private var choiceJob: Job? = null

    /**
     * [rolled] and [playerItem] are null after the last Rolled in its tab: the episode alone. With
     * [inAudio], the Rolled plays in the app's audio player, and [playerItem] is null.
     */
    private class RolledOffer(
        val rolled: JrwiItem?,
        val playerItem: PlayerItem?,
        val startMs: Long?,
        val next: JrwiItem?,
        val nextRolled: Boolean,
        val inAudio: Boolean = false,
    ) {
        /** There's a Rolled to offer, in either player. */
        val playable: Boolean
            get() = rolled != null && (playerItem != null || inAudio)
    }

    private var jrwiNextJob: Job? = null

    private var jrwiAudioMediaId: String? = null
    private var jrwiLastReport = 0L

    // This player, as the archive's saves name it (v0.33): new each time a player opens
    private val jrwiPlayerId = UUID.randomUUID().toString()
    private val sponsorBlockMode = appPreferences.getValue(appPreferences.tubeArchivistSponsorBlock)

    /** Whether the player needs to check for skippable segments while playing. */
    val checksSegments: Boolean
        get() =
            segmentsSkipButton ||
                segmentsAutoSkip ||
                (taApi.isConfigured && sponsorBlockMode != SPONSORBLOCK_OFF)

    // Segments preferences
    var segmentsSkipButton: Boolean = false
    private var segmentsSkipButtonTypes: Set<String> = emptySet()
    var segmentsSkipButtonDuration: Long = 0L
    var segmentsAutoSkip: Boolean = false
    private var segmentsAutoSkipTypes: Set<String> = emptySet()
    private var segmentsAutoSkipMode: String = "always"

    var playbackSpeed: Float = 1f

    var isInPictureInPictureMode: Boolean = false

    init {
        viewModelScope.launch { playedDownloads.deleted.collect { onDownloadDeleted(it) } }
        // Who writes progress, asked afresh as the player opens (phase 3)
        viewModelScope.launch { progressSync.appWrites(fresh = true) }
        viewModelScope.launch { followSavesElsewhere() }
        viewModelScope.launch { followJrwiSavesElsewhere() }
        segmentsSkipButton = appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButton)
        segmentsSkipButtonTypes =
            appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonType)
        segmentsSkipButtonDuration =
            appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonDuration)
        segmentsAutoSkip = appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkip)
        segmentsAutoSkipTypes =
            appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkipType)
        segmentsAutoSkipMode =
            appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkipMode)

        val audioAttributes =
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build()

        trackSelector.setParameters(
            trackSelector
                .buildUponParameters()
                .setTunnelingEnabled(appPreferences.getValue(appPreferences.playerTunneling))
                .setPreferredAudioLanguage(
                    appPreferences.getValue(appPreferences.preferredAudioLanguage)
                )
                .setPreferredTextLanguage(
                    appPreferences.getValue(appPreferences.preferredSubtitleLanguage)
                )
        )

        val renderersFactory =
            syncGuard
                .renderersFactory(application)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val seekBackMs = appPreferences.getValue(appPreferences.playerSeekBackInc)
        // What was just played stays loaded for a few seconds, back to a frame the picture can
        // start from. A skip back, the picture coming back after the background, and a resync then
        // play from what's loaded, rather than loading the stream again. Kept short, as it comes
        // out of the same memory as what's loaded ahead
        val loadControl =
            DefaultLoadControl.Builder()
                .setBackBuffer(
                    seekBackMs.coerceIn(0L, BACK_BUFFER_MAX_MS).toInt(),
                    /* retainBackBufferFromKeyframe= */ true,
                )
                .build()
        player =
            ExoPlayer.Builder(application, renderersFactory)
                // Offline, only what's on the phone plays
                .setMediaSourceFactory(
                    offlineAwareMediaSources(application) {
                        appPreferences.getValue(appPreferences.offlineMode)
                    }
                )
                .setAudioAttributes(audioAttributes, true)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setSeekBackIncrementMs(seekBackMs)
                .setSeekForwardIncrementMs(
                    appPreferences.getValue(appPreferences.playerSeekForwardInc)
                )
                .setPauseAtEndOfMediaItems(true)
                .build()
                .also {
                    it.addAnalyticsListener(decoderNames)
                    syncGuard.attach(it)
                }
        // Once there's a player to put them in
        viewModelScope.launch { playQueue.queue.collect { prepareQueued(it) } }
    }

    fun initializePlayer(
        itemId: UUID,
        itemKind: String,
        startFromBeginning: Boolean,
        startPositionMs: Long? = null,
        taPlaylistId: String? = null,
        jrwiAudioPostId: Long? = null,
        shufflePlaylist: Boolean = false,
    ) {
        player.addListener(this)
        _uiState.update { it.copy(autoplay = autoplay) }
        startKind = itemKind.ifBlank { "Episode" }
        jrwiItem = null
        jrwiAudioMediaId = null
        sourceNext = null
        jrwiNextFor = null
        queuedAfter = null
        startAt.clear()
        // The play queue's first video goes on waiting behind the new one
        setQueuedNext(queuedNext)
        // The audio of a JRWI episode, from the archiver rather than Jellyfin
        if (jrwiAudioPostId != null) {
            // Nothing of a TubeArchivist video that played before it in this player
            taVideoId = null
            taSegments = emptyList()
            startJrwiAudio(jrwiAudioPostId, startFromBeginning)
            return
        }
        // Where the last video started, or played to, isn't this one's: a video opened while the
        // player is still open (its activity is reused) starts from its own place. Only the first
        // start keeps the place restored after Android ended the app
        if (started) playbackPosition = 0L
        started = true
        // A position from TubeArchivist, which may be newer than the one in Jellyfin
        if (!startFromBeginning && startPositionMs != null && startPositionMs > 0) {
            playbackPosition = startPositionMs
        }

        viewModelScope.launch {
            // Started from a TubeArchivist playlist: its other videos play before and after
            loadTaPlaylist(taPlaylistId)

            val startItem =
                try {
                    playlistManager.getInitialItem(
                        itemId = itemId,
                        itemKind = BaseItemKind.fromName(itemKind),
                        mediaSourceIndex = null,
                        startFromBeginning = startFromBeginning,
                    )
                } catch (e: Exception) {
                    Timber.e(e)
                    Toast.makeText(application, e.localizedMessage, Toast.LENGTH_LONG).show()
                    null
                }

            if (startItem == null) {
                Timber.e("No start item, stopping player initialization")
                return@launch
            }

            if (shufflePlaylist) {
                playlistManager.shuffled = true
                _uiState.update { it.copy(shufflePlaylist = true) }
            }
            showTaPlaylistVideos()
            items = mutableListOf(startItem)
            currentMediaItemIndex = 0

            val mediaItems = mutableListOf<MediaItem>()
            try {
                for (item in items) {
                    mediaItems.add(item.toMediaItem())
                }
            } catch (e: Exception) {
                Timber.e(e)
            }

            val startPosition =
                if (playbackPosition == 0L) {
                    items.getOrNull(currentMediaItemIndex)?.playbackPosition ?: C.TIME_UNSET
                } else {
                    playbackPosition
                }

            player.setMediaItems(mediaItems, 0, startPosition)
            player.prepare()
            player.play()
        }
    }

    /**
     * Plays the audio of a JRWI episode from the archiver, where it left off. Its progress goes to
     * the archiver, and to the episode's video when it's paused or left.
     */
    private fun startJrwiAudio(postId: Long, startFromBeginning: Boolean) {
        viewModelScope.launch {
            // Nothing of a playlist played before it
            loadTaPlaylist(null)
            // On the phone, it plays from there, and without a connection from what was kept
            val download = jrwiDownloads.forAudio(postId)
            val item =
                try {
                    jrwiApi.getItem(postId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val saved = download?.let { jrwiDownloads.savedItem(it.itemId) }
                    if (saved == null) {
                        Timber.e(e)
                        Toast.makeText(application, e.localizedMessage, Toast.LENGTH_LONG).show()
                        eventsChannel.trySend(PlayerEvents.NavigateBack)
                        return@launch
                    }
                    saved
                }
            val audio = item.audio
            val file = download?.let { jrwiDownloads.audioFile(it.itemId) }?.takeIf { it.exists() }
            val url =
                file?.let { Uri.fromFile(it).toString() } ?: jrwiApi.fileUrlWithToken(audio?.url)
            if (audio == null || url == null) {
                eventsChannel.trySend(PlayerEvents.NavigateBack)
                return@launch
            }
            val progress =
                if (startFromBeginning) null else jrwiProgress.progress(item, audio = true)
            val seconds = progress?.takeIf { !it.finished }?.position ?: 0.0
            val mediaId = jrwiAudioMediaId(audio.postId)
            // Before the item, which reads it for the transcript's timeline
            jrwiAudioMediaId = mediaId.toString()
            jrwiItem = item
            jrwiLastReport = 0L
            val playerItem =
                PlayerItem(
                    name = item.title,
                    itemId = mediaId,
                    mediaSourceId = "jrwi-${audio.postId}",
                    playbackPosition = (seconds * 1000).toLong(),
                    mediaSourceUri = url,
                    // Played as it is, so there's no other quality to pick
                    isLocal = true,
                    isAudioOnly = true,
                    subtitle = jrwiProgress.showNameOrNull(item.show) ?: download?.showName,
                )
            items = mutableListOf(playerItem)
            currentMediaItemIndex = 0
            player.setMediaItems(listOf(playerItem.toMediaItem()), 0, playerItem.playbackPosition)
            player.prepare()
            player.play()
        }
    }

    /** The page of what's playing. */
    sealed interface ItemPage {
        data class Jrwi(val postId: Long) : ItemPage

        /**
         * [jrwiItemId] is the archiver's item of a JRWI episode that plays through TubeArchivist.
         */
        data class TubeArchivist(
            val videoId: String,
            val playlistId: String?,
            val jrwiItemId: Long? = null,
        ) : ItemPage

        data class Jellyfin(val itemId: UUID, val isEpisode: Boolean) : ItemPage
    }

    /**
     * The page of what's playing: its JRWI post, its TubeArchivist video, or else its Jellyfin
     * episode or movie.
     */
    fun currentItemPage(): ItemPage? {
        // A JRWI video that's only on YouTube plays as a TubeArchivist video, so that page it is
        val jrwi = jrwiItem
        val videoId = taVideoIdFor(player.currentMediaItem?.mediaId)
        if (jrwi != null && videoId == null) return ItemPage.Jrwi(jrwi.id)
        videoId?.let {
            // One from the play queue isn't in the playlist it came in between of
            val playlistId = taPlaylistId.takeIf { queuedAfter == null }
            return ItemPage.TubeArchivist(it, playlistId, jrwi?.id)
        }
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        val item = items.firstOrNull { it.itemId.toString() == mediaId } ?: return null
        return ItemPage.Jellyfin(item.itemId, isEpisode = item.indexNumber != null)
    }

    /**
     * The page that tapping the title opens: [currentItemPage], or for a JRWI episode that plays
     * through TubeArchivist its JRWI page, unless that's turned off in the settings. It goes by the
     * same as the player's colors do ([UiState.isJrwi]).
     */
    fun titlePage(): ItemPage? {
        val page = currentItemPage()
        val jrwiItemId = (page as? ItemPage.TubeArchivist)?.jrwiItemId ?: return page
        return if (appPreferences.getValue(appPreferences.playerJrwiTitles)) {
            ItemPage.Jrwi(jrwiItemId)
        } else page
    }

    /** Whether [mediaId] is the audio of a JRWI episode, played from the archiver. */
    private fun isJrwiAudio(mediaId: String?): Boolean =
        mediaId != null && mediaId == jrwiAudioMediaId

    /** Looks up whether a Jellyfin video is a JRWI episode, whose audio shares its progress. */
    private suspend fun loadJrwiInfo(itemId: UUID) {
        jrwiItem = null
        jrwiLastReport = 0L
        if (!jrwiApi.isConfigured) return
        // A video downloaded from its JRWI page kept its episode, for playing without a connection
        val item =
            jrwiProgress.itemForEpisode(itemId)
                ?: jrwiDownloads.savedVideoForEpisode(itemId.toString())?.item
                ?: return
        // Kept without audio too, for the title to open the post
        if (player.currentMediaItem?.mediaId == itemId.toString()) {
            jrwiItem = item
            queueJrwiNext(item, itemId.toString())
        }
    }

    /**
     * Queues the JRWI show's next episode after [item], playing as [mediaId], in place of what
     * Jellyfin would play next: as its show's page lists them, its archived video, or
     * TubeArchivist's copy when it's on YouTube, from where it was left. Nothing after it at the
     * show's end, or before an episode without a video, as the audio player stops before one
     * without audio. A TubeArchivist playlist's own order comes first, and an episode from the play
     * queue is followed by what the queue came in between of.
     */
    private fun queueJrwiNext(item: JrwiItem, mediaId: String) {
        if (taPlaylistId != null || playlistManager.currentTaVideoId != null) return
        if (queuedAfter != null) return
        jrwiNextJob?.cancel()
        jrwiNextJob = viewModelScope.launch {
            // A Rolled played after an episode goes on to that episode's next one
            val afterThis = afterRolled?.takeIf { it.first == item.id }
            // At the end of a Rolled: the next Rolled, or the episode after those it's about
            val rolled =
                if (item.covers.isNotEmpty()) {
                    showNext.afterRolled(item, video = true, episodeAfter = afterThis?.second)
                } else if (afterThis != null) null else showNext.rolledAfter(item, video = true)
            val next = afterThis?.second ?: rolled?.next ?: showNext.after(item, video = true)
            // A downloaded version first, else the version picked in the settings
            val preferAudio =
                appPreferences.getValue(appPreferences.playerJrwiNextVersion) == "audio"
            val inAudio = next?.takeIf {
                showNext.versionFor(it, preferAudio) == JrwiNextVersion.AUDIO && it.audio != null
            }
            val playerItem =
                next
                    ?.takeIf { inAudio == null }
                    ?.let { showNext.videoEpisodeId(it) }
                    ?.let { episodeId ->
                        try {
                            playlistManager.episodePlayerItem(episodeId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Could not load the show's next episode $episodeId")
                            null
                        }
                    }
            val startMs =
                if (next == null || playerItem == null) null
                else
                    jrwiProgress
                        .progress(next, audio = false)
                        ?.takeIf { !it.finished && it.position > 0 }
                        ?.let { (it.position * 1000).toLong() }
            val rolledOffer =
                when {
                    rolled == null -> null
                    // After the tab's last Rolled, or one Jellyfin doesn't have, the question with
                    // the next episode alone, when Jellyfin has that
                    else ->
                        offerFor(rolled)
                            ?: if (rolled.nextRolled && (playerItem != null || inAudio != null)) {
                                RolledOffer(null, null, null, rolled.next, true)
                            } else null
                }
            // The other version, offered on the "where to next" card
            val other: NextOther? =
                when {
                    next == null -> null
                    inAudio != null ->
                        showNext.videoEpisodeId(next)?.let { episodeId ->
                            try {
                                NextOther.AsVideo(
                                    playlistManager.episodePlayerItem(episodeId),
                                    jrwiProgress
                                        .progress(next, audio = false)
                                        ?.takeIf { !it.finished && it.position > 0 }
                                        ?.let { (it.position * 1000).toLong() },
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                null
                            }
                        }
                    playerItem != null && next.audio != null -> NextOther.AsAudio(next)
                    else -> null
                }
            if (player.currentMediaItem?.mediaId != mediaId) return@launch
            jrwiRolled = rolledOffer?.let { mediaId to it }
            sourceNext = playerItem
            jrwiNextFor = mediaId
            jrwiAudioNext = inAudio?.let { mediaId to it }
            jrwiNextItem =
                next?.takeIf { playerItem != null || inAudio != null }?.let { mediaId to it }
            jrwiNextOther = other?.let { mediaId to it }
            if (playerItem != null && startMs != null) {
                startAt[playerItem.itemId.toString()] = startMs
            }
            applyNext()
        }
    }

    /**
     * The Rolled to offer, in the version the next episode's rule picks: a downloaded one first,
     * else the one picked in the settings, else the one it has. Its video in Jellyfin and where it
     * was left, or its audio in the app's audio player, also when Jellyfin hasn't its video. Null
     * when it can be played in neither.
     */
    private suspend fun offerFor(after: JrwiAfterEpisode): RolledOffer? {
        val rolled = after.rolled ?: return null
        val preferAudio = appPreferences.getValue(appPreferences.playerJrwiNextVersion) == "audio"
        val version = showNext.versionFor(rolled, preferAudio) ?: return null
        val inAudio = RolledOffer(rolled, null, null, after.next, after.nextRolled, inAudio = true)
        if (version == JrwiNextVersion.AUDIO && rolled.audio != null) return inAudio
        val playerItem =
            try {
                showNext.videoEpisodeId(rolled)?.let { playlistManager.episodePlayerItem(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the Rolled ${rolled.id}")
                null
            } ?: return inAudio.takeIf { rolled.audio != null }
        val startMs =
            jrwiProgress
                .progress(rolled, audio = false)
                ?.takeIf { !it.finished && it.position > 0 }
                ?.let { (it.position * 1000).toLong() }
        return RolledOffer(rolled, playerItem, startMs, after.next, after.nextRolled)
    }

    /**
     * The video whose next one comes once [mediaId] ends: itself, or for one from the play queue
     * the video that was played before the queue.
     */
    private fun sourceOf(mediaId: String?): String? = queuedAfter ?: mediaId

    /**
     * Whether a JRWI video [mediaId] ends with the "where to next" card in place of Up next: it has
     * a next episode to go on to, or a Rolled to offer, and nothing waits in the play queue.
     */
    private fun whereToNext(mediaId: String?): Boolean =
        mediaId != null &&
            queuedNext == null &&
            (jrwiNextItem?.first == sourceOf(mediaId) || rolledOfferFor(mediaId) != null)

    /** The next episode to go on to in the audio player once [mediaId] ends. */
    private fun audioNextFor(mediaId: String?): JrwiItem? =
        jrwiAudioNext?.takeIf { it.first == sourceOf(mediaId) }?.second

    /** The next episode's other version to offer once [mediaId] ends. */
    private fun nextOtherFor(mediaId: String?): NextOther? =
        jrwiNextOther?.takeIf { it.first == sourceOf(mediaId) }?.second

    /** Hands the next episode to the app's audio player, which plays its audio, and closes. */
    private fun continueInAudio(next: JrwiItem): Boolean {
        val audio = next.audio ?: return false
        eventsChannel.trySend(PlayerEvents.ContinueInAudio(audio.postId))
        return true
    }

    /** The Rolled to offer once [mediaId] ends, when autoplay would go on. */
    private fun rolledOfferFor(mediaId: String?): RolledOffer? =
        jrwiRolled?.takeIf { it.first == sourceOf(mediaId) }?.second

    /**
     * Asks, for a few seconds, whether to watch the Rolled or go on to the next episode, then plays
     * what the setting picks.
     */
    private fun offerAfterChoice(mediaId: String, offer: RolledOffer?, timed: Boolean) {
        choiceJob?.cancel()
        val nextItem =
            if (player.hasNextMediaItem()) player.getMediaItemAt(player.nextMediaItemIndex)
            else null
        // Or the next episode in the audio player
        val audioNext = if (nextItem == null) audioNextFor(mediaId) else null
        val nextRolled = offer?.nextRolled == true
        val setting =
            if (nextRolled) appPreferences.playerAtRolledEnd else appPreferences.playerAfterRolled
        val rolled = offer?.rolled
        val rolledItem = offer?.playerItem
        val canRoll = offer?.playable == true
        val other = nextOtherFor(mediaId)
        if (!canRoll && nextItem == null && audioNext == null) return
        val rolledFirst =
            canRoll &&
                ((nextItem == null && audioNext == null) ||
                    appPreferences.getValue(setting) == "rolled")
        choiceJob = viewModelScope.launch {
            // Without autoplay it waits for an answer: asked once, with no seconds
            val countdown = if (timed) (AFTER_CHOICE_SECONDS downTo 1).toList() else listOf(null)
            for (left in countdown) {
                _uiState.update {
                    it.copy(
                        afterChoice =
                            AfterChoice(
                                rolledTitle = rolled?.title?.takeIf { canRoll },
                                rolledImage =
                                    rolledItem?.let { r -> upNextImage(r.itemId.toString()) }
                                        ?: rolled
                                            ?.takeIf { offer.inAudio }
                                            ?.let { r ->
                                                jrwiDownloads.thumbnailUri(r.id)
                                                    ?: jrwiApi.fileUrlWithToken(r.thumbnail)
                                            },
                                rolledAudio = offer?.inAudio == true,
                                rolledWatched = rolled?.progress?.finished == true,
                                nextTitle =
                                    nextItem?.mediaMetadata?.title?.toString() ?: audioNext?.title,
                                nextImage =
                                    nextItem?.let { item -> upNextImage(item.mediaId) }
                                        ?: audioNext?.let { n ->
                                            jrwiDownloads.thumbnailUri(n.id)
                                                ?: jrwiApi.fileUrlWithToken(n.thumbnail)
                                        },
                                rolledFirst = rolledFirst,
                                secondsLeft = left,
                                nextRolled = nextRolled,
                                nextAudio = nextItem == null && audioNext != null,
                                otherVersion =
                                    when (other) {
                                        is NextOther.AsAudio -> "audio"
                                        is NextOther.AsVideo -> "video"
                                        null -> null
                                    },
                            )
                    )
                }
                if (left == null) return@launch
                delay(1_000)
            }
            if (player.currentMediaItem?.mediaId != mediaId) return@launch
            if (rolledFirst) chooseRolled() else chooseNextEpisode()
        }
    }

    /**
     * The Rolled, picked on the question after an episode: it plays next, then the episode's next.
     */
    fun chooseRolled() {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val offer = rolledOfferFor(mediaId) ?: return
        val rolled = offer.rolled ?: return
        if (offer.inAudio) {
            // Its audio in the app's audio player, which goes on to the episode after those it's
            // about once it ends, as here
            choiceJob?.cancel()
            _uiState.update { it.copy(afterChoice = null) }
            jrwiRolled = null
            if (!continueInAudio(rolled)) chooseNextEpisode()
            return
        }
        val rolledItem = offer.playerItem ?: return
        choiceJob?.cancel()
        _uiState.update { it.copy(afterChoice = null) }
        // A Rolled played after an episode goes on to that episode's next; the next Rolled in the
        // tab goes on to the episode after those it's about, found when it starts
        afterRolled = if (offer.nextRolled) null else rolled.id to offer.next
        jrwiRolled = null
        goOnTo(rolledItem, offer.startMs)
    }

    /** The next episode, picked on the question after an episode. */
    fun chooseNextEpisode() {
        choiceJob?.cancel()
        _uiState.update { it.copy(afterChoice = null) }
        jrwiRolled = null
        val audioNext = audioNextFor(player.currentMediaItem?.mediaId)
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
        } else if (audioNext == null || !continueInAudio(audioNext)) {
            eventsChannel.trySend(PlayerEvents.NavigateBack)
        }
    }

    /**
     * The next episode in its other version than the one it would go on in, picked on the "where to
     * next" card: its audio in the app's audio player, or its video here.
     */
    fun chooseOtherVersion() {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val other = nextOtherFor(mediaId) ?: return
        choiceJob?.cancel()
        _uiState.update { it.copy(afterChoice = null) }
        jrwiRolled = null
        when (other) {
            is NextOther.AsAudio -> if (!continueInAudio(other.item)) chooseNextEpisode()
            is NextOther.AsVideo -> {
                jrwiAudioNext = null
                goOnTo(other.playerItem, other.startMs)
            }
        }
    }

    /** Neither: the player closes, as it does at the end without autoplay. */
    fun dismissAfterChoice() {
        choiceJob?.cancel()
        _uiState.update { it.copy(afterChoice = null) }
        eventsChannel.trySend(PlayerEvents.NavigateBack)
    }

    /** Goes on to [next], picked in place of what would have played, from [startMs] on. */
    private fun goOnTo(next: PlayerItem, startMs: Long?) {
        startMs?.let { startAt[next.itemId.toString()] = it }
        setFollowing(next)
        player.seekToNextMediaItem()
        player.play()
    }

    /**
     * Puts what plays next right after the current video: the first of the play queue, or else the
     * next of what the video is from.
     */
    private fun applyNext() {
        setFollowing(queuedNext?.item ?: sourceNext)
        updateUpNext()
    }

    /** Has [next] and nothing else after the current video, in the player and in [items]. */
    private fun setFollowing(next: PlayerItem?) {
        val index = currentIndex() ?: return
        val following = items.drop(index + 1)
        if (following.map { it.itemId } == listOfNotNull(next?.itemId)) return
        if (following.isNotEmpty()) {
            player.removeMediaItems(index + 1, player.mediaItemCount)
            items = items.take(index + 1).toMutableList()
        }
        if (next != null) {
            items.add(next)
            player.addMediaItem(next.toMediaItem())
        }
    }

    /** Has [previous] and nothing else before the current video. */
    private fun setPreceding(previous: PlayerItem?) {
        val index = currentIndex() ?: return
        if (items.take(index).map { it.itemId } == listOfNotNull(previous?.itemId)) return
        if (index > 0) {
            player.removeMediaItems(0, index)
            items = items.drop(index).toMutableList()
        }
        if (previous != null) {
            items.add(0, previous)
            player.addMediaItem(0, previous.toMediaItem())
        }
    }

    /** Where the video playing is in [items], or null while there's none or it's changing. */
    private fun currentIndex(): Int? =
        player.currentMediaItemIndex.takeIf {
            items.getOrNull(it)?.itemId?.toString() == player.currentMediaItem?.mediaId
        }

    /**
     * Gets the first video of the play queue ready to play next, as the queue changes. One that
     * Jellyfin doesn't have is passed over, and stays in the queue.
     */
    private fun prepareQueued(queue: PlayQueue) {
        _uiState.update { it.copy(queue = queue.entries) }
        queuedJob?.cancel()
        if (queuedNext?.let { it.entry.key in queue } == false) queuedNext = null
        queuedJob = viewModelScope.launch {
            var first: QueuedItem? = null
            for (entry in queue.entries) {
                first =
                    queuedNext?.takeIf { it.entry.key == entry.key }
                        ?: playlistManager.queued(entry)
                        ?: continue
                break
            }
            setQueuedNext(first)
            applyNext()
        }
    }

    private fun setQueuedNext(queued: QueuedItem?) {
        queuedNext = queued
        queued
            ?.item
            ?.takeIf { it.playbackPosition > 0 }
            ?.let { startAt[it.itemId.toString()] = it.playbackPosition }
    }

    /** Plays one of the videos in the play queue now, leaving the others in it. */
    fun playQueued(key: String) {
        val entry = playQueue.queue.value.entries.firstOrNull { it.key == key } ?: return
        viewModelScope.launch {
            val queued = queuedNext?.takeIf { it.entry.key == key } ?: playlistManager.queued(entry)
            if (queued == null) {
                showVideoMissing()
                return@launch
            }
            queuedJob?.cancel()
            _uiState.update { it.copy(upNext = null, afterChoice = null) }
            choiceJob?.cancel()
            reportLeaving()
            setQueuedNext(queued)
            setFollowing(queued.item)
            player.seekToNextMediaItem()
            player.play()
        }
    }

    fun removeQueued(key: String) = playQueue.remove(key)

    fun reorderQueue(keys: List<String>) = playQueue.reorder(keys)

    fun clearQueue() = playQueue.clear()

    private fun showVideoMissing() {
        Toast.makeText(application, R.string.player_playlist_video_missing, Toast.LENGTH_LONG)
            .show()
    }

    /**
     * Looks up whether a TubeArchivist video is one of the archiver's YouTube-only videos, so its
     * progress goes to the archive as well. The YouTube upload of an episode whose members-only
     * video is archived too only gets its transcript, as its progress stays with that video.
     */
    private suspend fun loadJrwiYoutubeInfo(itemId: UUID, videoId: String) {
        val isCurrent = { player.currentMediaItem?.mediaId == itemId.toString() }
        val item = jrwiProgress.itemForYoutube(videoId)
        if (item != null) {
            // Over the copy kept with a download of TubeArchivist's video too, which can be from
            // before the episode had a transcript
            val kept = jrwiItem
            if (isCurrent() && (kept == null || kept.id == item.id)) {
                jrwiItem = item
                queueJrwiNext(item, itemId.toString())
            }
            return
        }
        val post = jrwiProgress.youtubePost(videoId) ?: return
        if (isCurrent() && jrwiItem == null) {
            uploadOfItemId = post.itemId ?: post.id
            if (post.transcript) _uiState.update { it.copy(transcriptPostId = post.id) }
            // Its episode still asks where to next at the end, as the archived video does
            val episode =
                try {
                    jrwiApi.getItem(post.itemId ?: post.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not get the episode of YouTube video $videoId")
                    null
                }
            if (episode != null && isCurrent() && jrwiItem == null) {
                queueJrwiNext(episode, itemId.toString())
            }
        }
    }

    /**
     * Played most of the way through a JRWI episode's YouTube upload, the episode is marked
     * watched: both versions on the archive, and its archived video. Once, and finished even when
     * the player closes meanwhile.
     */
    @OptIn(DelicateCoroutinesApi::class)
    private fun markUploadWatched(itemId: Long) {
        if (uploadMarkedFor == itemId) return
        uploadMarkedFor = itemId
        GlobalScope.launch { jrwiProgress.setWatchedById(itemId, true) }
    }

    /**
     * Saves the position of a JRWI episode in the archive, which keeps one record for its video and
     * audio. Playing the audio also hands the position to the video, when [force]d.
     */
    private fun reportJrwiProgress(force: Boolean, finished: Boolean = false) {
        if (finishedElsewhere) return
        if (finished) uploadOfItemId?.let { markUploadWatched(it) }
        val item = jrwiItem ?: return
        val now = System.currentTimeMillis()
        if (!finished) {
            if (!force && now - jrwiLastReport < TA_PROGRESS_INTERVAL_MS) return
            // Paused and already saved
            if (force && jrwiLastReport < 0) return
        }
        jrwiLastReport = if (force || finished) -1L else now
        val seconds = player.currentPosition / 1000.0
        val length = player.duration.takeIf { it > 0 }?.div(1000.0)
        val audio = isJrwiAudio(player.currentMediaItem?.mediaId)
        viewModelScope.launch {
            saveJrwiProgress(item, audio, seconds, length, finished, handOff = force)
        }
    }

    private suspend fun saveJrwiProgress(
        item: JrwiItem,
        audio: Boolean,
        seconds: Double,
        lengthSeconds: Double?,
        finished: Boolean,
        handOff: Boolean,
    ) {
        try {
            if (audio) {
                jrwiProgress.audioPlayed(
                    item,
                    seconds,
                    finished,
                    handOff,
                    lengthSeconds,
                    player = jrwiPlayerId,
                )
            } else {
                jrwiProgress.videoPlayed(item, seconds, finished, lengthSeconds, jrwiPlayerId)
            }
            if (jrwiItem?.id == item.id) {
                savedJrwiMs = if (finished) null else (seconds * 1000).toLong()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not save the JRWI progress of ${item.id}")
        }
    }

    /** The item's picture in Jellyfin; none for a download played without the server. */
    private fun PlayerItem.artworkUri(): android.net.Uri? {
        // Offline, the controls go without a picture rather than ask the server for one
        if (appPreferences.getValue(appPreferences.offlineMode)) return null
        val base = repository.getBaseUrl().trimEnd('/').takeIf { it.startsWith("http") }
        return base?.let { "$it/Items/$itemId/Images/Primary?maxWidth=720&quality=90".toUri() }
    }

    private fun PlayerItem.toMediaItem(): MediaItem {
        val streamUrl = mediaSourceUri
        val mediaSubtitles = externalSubtitles.map { externalSubtitle ->
            MediaItem.SubtitleConfiguration.Builder(externalSubtitle.uri)
                .setLabel(
                    externalSubtitle.title.ifBlank { application.getString(R.string.external) }
                )
                .setMimeType(externalSubtitle.mimeType)
                .setLanguage(externalSubtitle.language)
                .build()
        }

        Timber.d("Stream url: $streamUrl")
        val mediaItem =
            MediaItem.Builder()
                .setMediaId(itemId.toString())
                .setUri(streamUrl)
                // Converted streams are HLS playlists
                .setMimeType(if (isTranscoded) MimeTypes.APPLICATION_M3U8 else null)
                .setMediaMetadata(
                    // For the phone's media controls and lock screen: the picture from Jellyfin,
                    // and the channel or show under the name
                    MediaMetadata.Builder()
                        .setTitle(name)
                        .setDisplayTitle(name)
                        .setArtist(subtitle)
                        .setSubtitle(subtitle)
                        .setArtworkUri(artworkUri())
                        .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                        .build()
                )
                .setSubtitleConfigurations(mediaSubtitles)
                .build()

        return mediaItem
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun releasePlayer() {
        val mediaId = player.currentMediaItem?.mediaId
        val position = player.currentPosition
        val duration = player.duration
        val finalTaVideoId = taVideoIdFor(mediaId)
        // Paused while another player moved the video on or finished it: closing doesn't undo that
        val closedFinished = finishedElsewhere
        finishedElsewhere = false
        val newer =
            if (closedFinished) (player.duration.coerceAtLeast(0L) to true)
            else newerFromAnotherPlayer(mediaId).takeIf { !player.isPlaying }
        taVideoId = null
        // Before the JRWI episode is forgotten, which tells its download's colour. Finished on
        // another device counts as played, wherever it was left here
        if (closedFinished) {
            offerPlayedDownload(mediaId)
        } else {
            offerPlayedDownload(mediaId, position, duration)
        }
        val finalJrwiItem = jrwiItem
        val jrwiAudio = isJrwiAudio(mediaId)
        jrwiItem = null
        uploadOfItemId
            ?.takeIf { duration > 0 && position >= duration * WATCHED_PART }
            ?.let { markUploadWatched(it) }
        // Closed with most of it watched: nothing left to carry on with from the media controls
        if (duration > 0 && position >= duration * WATCHED_PART) {
            mediaId
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?.let { lastPlayed.finished(itemId = it) }
        }
        GlobalScope.launch {
            delay(200L)
            if (finalJrwiItem != null && !closedFinished) {
                // Closed before the end: the archive decides from the place whether that's
                // watched, by its own rule (v0.22)
                val finished = false
                saveJrwiProgress(
                    finalJrwiItem,
                    jrwiAudio,
                    position / 1000.0,
                    duration.takeIf { it > 0 }?.div(1000.0),
                    finished,
                    handOff = true,
                )
            }
            // The archiver's audio isn't in Jellyfin
            if (jrwiAudio) return@launch
            // Before the saves, which then give it its place to carry on from
            mediaId
                ?.takeIf { newer == null }
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?.let { id ->
                    watchedAgain.beforeSave(repository, id, position, duration.takeIf { it > 0 })
                }
            val seconds = position / 1000.0
            val itemId = mediaId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            // The coordinator's save, for a TubeArchivist video or one of Jellyfin's own items
            if (finalJrwiItem == null && itemId != null && newer == null) {
                val kept =
                    progressSync.save(
                        youtubeId = finalTaVideoId,
                        jellyfinItem = itemId.takeIf { finalTaVideoId == null },
                        positionSeconds = seconds,
                        durationSeconds = duration.takeIf { it > 0 }?.div(1000.0),
                        player = jrwiPlayerId,
                    )
                if (kept == null && finalTaVideoId != null && !progressSync.appWrites()) {
                    taOfflineStore.addPendingProgress(finalTaVideoId, seconds)
                }
            }
            if (finalTaVideoId != null && newer == null && progressSync.appWrites()) {
                try {
                    progressSync.wrote(
                        CoordinatorWriteTarget.TUBEARCHIVIST,
                        finalTaVideoId,
                        seconds,
                        watched = null,
                        player = jrwiPlayerId,
                        played = finalJrwiItem?.video?.postId?.toString(),
                    ) {
                        taApi.postProgress(finalTaVideoId, seconds)
                    }
                    taOfflineStore.clearPendingProgress(finalTaVideoId)
                } catch (e: Exception) {
                    Timber.w(e, "Could not save progress in TubeArchivist")
                    taOfflineStore.addPendingProgress(finalTaVideoId, seconds)
                }
            }
            if (finalTaVideoId != null) MediaChanges.watched(videoId = finalTaVideoId)
            try {
                if (itemId != null && duration != C.TIME_UNSET) {
                    Timber.d("Sending playback stop")
                    val played = finalTaVideoId ?: finalJrwiItem?.video?.postId?.toString()
                    // The session ends where the newer save left the video, finished ones at
                    // their end, so Jellyfin isn't put back to this player's older place
                    val stopAt =
                        newer?.let { (positionMs, finished) ->
                            if (finished && duration > 0) duration else positionMs
                        } ?: position
                    val stop: suspend () -> Unit = {
                        repository.postPlaybackStop(
                            itemId,
                            stopAt.times(10000),
                            stopAt.div(duration.toFloat()).times(100).toInt(),
                        )
                    }
                    if (played == null) stop()
                    else
                        progressSync.wrote(
                            CoordinatorWriteTarget.JELLYFIN,
                            jellyfinId(itemId),
                            stopAt / 1000.0,
                            watched = null,
                            player = jrwiPlayerId,
                            played = played,
                            write = stop,
                        )
                }
            } catch (e: Exception) {
                Timber.e(e)
            }
        }

        clearTrickplay()
        playWhenReady = false
        playbackPosition = 0L
        currentMediaItemIndex = 0
        player.removeListener(this)
        player.release()
    }

    fun updatePlaybackProgress() {
        // Finished on another device and closing: this player's older place isn't saved over it
        if (finishedElsewhere) return
        Timber.d("Updating playback progress")
        viewModelScope.launch(Dispatchers.Main) {
            savedStateHandle["position"] = player.currentPosition
            if (isJrwiAudio(player.currentMediaItem?.mediaId)) {
                reportJrwiProgress(force = !player.isPlaying)
            } else if (
                player.currentMediaItem != null && player.currentMediaItem!!.mediaId.isNotEmpty()
            ) {
                val itemId = UUID.fromString(player.currentMediaItem!!.mediaId)
                reportJrwiProgress(force = !player.isPlaying)
                val position = player.currentPosition
                val paused = !player.isPlaying
                // Paused, the place stays put: Jellyfin is told it once, not every few seconds,
                // and not at all once another player (the audio player, another device) has moved
                // the video on since, so the old place doesn't keep overwriting the newer one
                if (paused) {
                    val told = itemId.toString() to position
                    if (jellyfinPausedAt == told || newerFromAnotherPlayer(told.first) != null) {
                        return@launch
                    }
                    jellyfinPausedAt = told
                } else {
                    jellyfinPausedAt = null
                }
                // Taken now, as the item can change while the save waits
                val played = playedFor(itemId.toString())
                watchedAgain.beforeSave(
                    repository,
                    itemId,
                    position,
                    player.duration.takeIf { it > 0 },
                )
                try {
                    jellyfinWrite(itemId, position, played) {
                        repository.postPlaybackProgress(
                            itemId,
                            position.times(10000),
                            !player.isPlaying,
                        )
                    }
                    if (player.currentMediaItem?.mediaId == itemId.toString()) {
                        savedJellyfinMs = position
                    }
                } catch (e: Exception) {
                    Timber.e(e)
                }
                reportTaProgress(force = !player.isPlaying)
                reportCoordinatorProgress(itemId, force = !player.isPlaying)
            }
        }
    }

    /** Saves the position in TubeArchivist as well, every so often and whenever paused. */
    private fun reportTaProgress(force: Boolean) {
        val videoId = taVideoIdFor(player.currentMediaItem?.mediaId) ?: return
        val played = jrwiItem?.video?.postId?.toString()
        val now = System.currentTimeMillis()
        if (!force && now - taLastReport < TA_PROGRESS_INTERVAL_MS) return
        // Paused and already saved there
        if (force && taLastReport < 0) return
        taLastReport = if (force) -1L else now
        val seconds = player.currentPosition / 1000.0
        viewModelScope.launch {
            // The coordinator writes it (phase 3), from the save reportCoordinatorProgress sends
            if (!progressSync.appWrites()) return@launch
            try {
                progressSync.wrote(
                    CoordinatorWriteTarget.TUBEARCHIVIST,
                    videoId,
                    seconds,
                    watched = null,
                    player = jrwiPlayerId,
                    played = played,
                ) {
                    taApi.postProgress(videoId, seconds)
                }
                taOfflineStore.clearPendingProgress(videoId)
                if (taVideoId == videoId) savedTaMs = (seconds * 1000).toLong()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Sent when TubeArchivist can be reached again
                Timber.w(e, "Could not save progress in TubeArchivist")
                taOfflineStore.addPendingProgress(videoId, seconds)
            }
            // Pages showing the video update when it's left or paused, not every few seconds
            if (force) MediaChanges.watched(videoId = videoId)
        }
    }

    /**
     * Sends the place to the coordinator (phase 3), every so often and whenever paused: a
     * TubeArchivist video by its YouTube ID, and Jellyfin's own movies and episodes by their item.
     * JRWI episodes go to the archiver only, which the coordinator copies from. While the
     * coordinator writes progress, a save it couldn't take waits on the phone with its time.
     */
    private fun reportCoordinatorProgress(itemId: UUID, force: Boolean) {
        if (finishedElsewhere) return
        // Not looked up yet: saved at the next report, under the right video
        if (taVideoItemId != itemId.toString()) return
        val now = System.currentTimeMillis()
        if (!force && now - coordinatorLastReport < TA_PROGRESS_INTERVAL_MS) return
        if (force && coordinatorLastReport < 0) return
        coordinatorLastReport = if (force) -1L else now
        val positionMs = player.currentPosition
        val durationMs = player.duration.takeIf { it > 0 }
        if (jrwiItem != null) return
        val videoId = taVideoIdFor(itemId.toString())
        viewModelScope.launch { saveToCoordinator(itemId, videoId, positionMs, durationMs) }
    }

    /**
     * Saves [positionMs] of [itemId] with the coordinator, under [videoId], its TubeArchivist video
     * as known when the place was taken, so a change of video meanwhile can't put it on another.
     */
    private suspend fun saveToCoordinator(
        itemId: UUID,
        videoId: String?,
        positionMs: Long,
        durationMs: Long?,
    ) {
        val seconds = positionMs / 1000.0
        val kept =
            progressSync.save(
                youtubeId = videoId,
                jellyfinItem = itemId.takeIf { videoId == null },
                positionSeconds = seconds,
                durationSeconds = durationMs?.div(1000.0),
                player = jrwiPlayerId,
            )
        if (kept != null && videoId != null && taVideoIdFor(itemId.toString()) == videoId) {
            savedTaMs = positionMs
        }
        // Nothing else saves a TubeArchivist video's place then: kept to send later
        if (kept == null && videoId != null && !progressSync.appWrites()) {
            taOfflineStore.addPendingProgress(videoId, seconds)
        }
    }

    /**
     * A play session report to Jellyfin, which goes on as before, noted for the coordinator's
     * comparison when it's a place the coordinator writes too: TubeArchivist's copy of a video, or
     * an archived JRWI video.
     */
    private suspend fun <T> jellyfinWrite(
        itemId: UUID,
        positionMs: Long,
        played: String?,
        write: suspend () -> T,
    ): T {
        if (played == null) return write()
        return progressSync.wrote(
            CoordinatorWriteTarget.JELLYFIN,
            jellyfinId(itemId),
            positionMs / 1000.0,
            watched = null,
            player = jrwiPlayerId,
            played = played,
            write = write,
        )
    }

    /** What [mediaId] plays, for the comparison: its TubeArchivist video or archived JRWI post. */
    private fun playedFor(mediaId: String): String? =
        taVideoIdFor(mediaId) ?: jrwiItem?.video?.postId?.toString()

    /**
     * The last place another device or player saved in a TubeArchivist video or Jellyfin item, told
     * by the coordinator as it happens (phase 3), so coming back to the player needs no asking: the
     * YouTube ID or item ID, the place, and whether it was finished there.
     */
    @Volatile private var savedElsewhere: Triple<String, Long, Boolean>? = null

    /**
     * Where another player left [mediaId]'s video after this one last saved it, and whether it was
     * finished there: this player's own place is then the older one, and saving it would put the
     * video back. Null when this player saved last, or it isn't known (no coordinator stream).
     */
    private fun newerFromAnotherPlayer(mediaId: String?): Pair<Long, Boolean>? {
        if (mediaId == null || taVideoItemId != mediaId) return null
        val key = taVideoIdFor(mediaId) ?: mediaId
        return savedElsewhere
            ?.takeIf { (savedKey) -> savedKey == key }
            ?.let { (_, positionMs, finished) -> positionMs to finished }
    }

    /** The item and place last told to Jellyfin while paused, so a paused player tells it once. */
    private var jellyfinPausedAt: Pair<String, Long>? = null

    private suspend fun followSavesElsewhere() {
        streams.coordinator.collect { update ->
            val saved = (update as? CoordinatorUpdate.Progress)?.progress ?: return@collect
            val key =
                saved.youtubeId
                    ?: saved.jellyfinId?.let { jellyfinUuid(it) }?.toString()
                    ?: return@collect
            // This player's own save is newer than what another one left
            if (saved.player == jrwiPlayerId) {
                if (savedElsewhere?.first == key) savedElsewhere = null
                return@collect
            }
            val position = saved.position ?: return@collect
            savedElsewhere = Triple(key, (position * 1000).toLong(), saved.finished)
            // Finished on another device or player while this one waits on it, in the PiP
            // window too: there's nothing left to watch here
            val current = player.currentMediaItem?.mediaId
            if (saved.finished && newerFromAnotherPlayer(current) != null) closeFinishedElsewhere()
        }
    }

    /**
     * The archive's saves, told as they happen: a JRWI episode this player waits on, finished by
     * another device or player, closes it, as TubeArchivist videos do through the coordinator.
     */
    private suspend fun followJrwiSavesElsewhere() {
        streams.archiver.collect { update ->
            val saved = (update as? JrwiUpdate.Progress)?.saved ?: return@collect
            val episode = jrwiItem ?: return@collect
            if (saved.itemId != episode.id || !saved.finished) return@collect
            if (saved.player == jrwiPlayerId) return@collect
            closeFinishedElsewhere()
        }
    }

    /**
     * Set once what's playing was finished on another device, until the player is closed: its place
     * is then saved nowhere, so the finished mark stays.
     */
    @Volatile private var finishedElsewhere = false

    /**
     * Closes the player when what it holds was finished elsewhere, unless it's playing here, as
     * whoever is watching is then watching on this phone.
     */
    private fun closeFinishedElsewhere() {
        if (finishedElsewhere || player.isPlaying) return
        finishedElsewhere = true
        eventsChannel.trySend(PlayerEvents.FinishedElsewhere)
    }

    /**
     * Whether another device or player finished [mediaId] after this one last saved a place in it,
     * for coming back to the player. Only once this player has saved something there, so opening a
     * finished video to watch it again doesn't close it.
     */
    private suspend fun finishedElsewhereSince(mediaId: String): Boolean {
        val episode = jrwiItem
        if (episode != null) {
            if (savedJrwiMs == null) return false
            val progress = jrwiProgress.progress(episode, audio = isJrwiAudio(mediaId))
            return progress != null && progress.finished && progress.player != jrwiPlayerId
        }
        if (isJrwiAudio(mediaId) || taVideoItemId != mediaId) return false
        val videoId = taVideoIdFor(mediaId)
        val key = videoId ?: mediaId
        // Told as it happened, while the app was away
        val told = savedElsewhere
        if (told != null && told.first == key && told.third) return true
        if (coordinatorLastReport == 0L || !progressSync.takesSaves()) return false
        val kept =
            progressSync.kept(
                youtubeId = videoId,
                jellyfinItem = UUID.fromString(mediaId).takeIf { videoId == null },
            ) ?: return false
        if (!kept.finished || kept.player == jrwiPlayerId) return false
        // So closing leaves it at its end rather than this player's place
        savedElsewhere = Triple(key, ((kept.position ?: 0.0) * 1000).toLong(), true)
        return true
    }

    /** Looks the item up in TubeArchivist, for its SponsorBlock segments and saving progress. */
    private suspend fun loadTubeArchivistInfo(itemId: UUID) {
        taVideoId = null
        taVideoItemId = null
        taSegments = emptyList()
        taLastReport = 0L
        coordinatorLastReport = 0L
        val isCurrent = { player.currentMediaItem?.mediaId == itemId.toString() }
        try {
            findTubeArchivistVideo(itemId, isCurrent)
        } finally {
            // Looked up, found or not: saves and catching up may go ahead
            if (isCurrent() && taVideoItemId == null) taVideoItemId = itemId.toString()
            if (isCurrent()) rememberLastPlayed(itemId)
        }
    }

    /**
     * Kept for carrying on with its sound from the phone's media controls once the app's closed.
     */
    private fun rememberLastPlayed(itemId: UUID) {
        val item = items.firstOrNull { it.itemId == itemId } ?: return
        lastPlayed.set(
            LastPlayed.Video(
                title = item.name,
                subtitle = item.subtitle,
                itemId = itemId,
                kind = queuedKind ?: startKind,
                videoId = taVideoIdFor(itemId.toString()),
            )
        )
    }

    private suspend fun findTubeArchivistVideo(itemId: UUID, isCurrent: () -> Boolean) {
        if (!taApi.isConfigured) return

        // Saved with the download, so this works without a connection
        val savedVideoId = taOfflineStore.videoIdForItem(itemId)
        if (savedVideoId != null) {
            val saved = taOfflineStore.load(savedVideoId)
            if (!isCurrent()) return
            taVideoItemId = itemId.toString()
            taVideoId = savedVideoId
            watchedAgain.taVideo(itemId, savedVideoId)
            if (sponsorBlockMode != SPONSORBLOCK_OFF && saved != null) {
                taSegments = saved.video.sponsorBlockSegments()
            }
        }

        try {
            val videoId = savedVideoId ?: taJellyfinLookup.videoIdForItem(itemId) ?: return
            if (!isCurrent()) return
            taVideoItemId = itemId.toString()
            taVideoId = videoId
            watchedAgain.taVideo(itemId, videoId)
            // Opened from its page while it waited in the play queue
            playQueue.started(videoId = videoId)
            // Apart from the segments, so a slow archiver doesn't hold them up
            viewModelScope.launch { loadJrwiYoutubeInfo(itemId, videoId) }
            if (sponsorBlockMode == SPONSORBLOCK_OFF) return
            val segments = taApi.getVideo(videoId).sponsorBlockSegments()
            if (isCurrent()) taSegments = segments
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load TubeArchivist info")
        }
    }

    /** Skippable SponsorBlock segments, in the player's milliseconds. */
    private fun TaVideo.sponsorBlockSegments(): List<FindroidSegment> =
        sponsorblock?.segments.orEmpty().mapNotNull { segment ->
            val start = segment.segment.getOrNull(0) ?: return@mapNotNull null
            val end = segment.segment.getOrNull(1) ?: return@mapNotNull null
            // Segments that only mark a point (such as highlights) can't be skipped
            if (end - start < 1.0 || segment.actionType == "poi") return@mapNotNull null
            FindroidSegment(
                type = FindroidSegmentType.UNKNOWN,
                startTicks = (start * 1000).toLong(),
                endTicks = (end * 1000).toLong(),
                sponsorBlockCategory = segment.category,
            )
        }

    fun updateCurrentSegment() {
        Timber.d("Updating current segment")
        viewModelScope.launch(Dispatchers.Main) {
            val segments = currentMediaItemSegments + taSegments
            if (segments.isEmpty()) {
                return@launch
            }

            val milliSeconds = player.currentPosition

            // Get current segment, - 100 milliseconds to avoid showing button after segment ends
            val currentSegment = segments.find { segment ->
                milliSeconds in segment.startTicks..<(segment.endTicks - 100L)
            }

            if (currentSegment == null) {
                // Remove button if not pressed and there is no current segment
                if (_uiState.value.currentSegment != null) {
                    _uiState.update { it.copy(currentSegment = null) }
                }
                return@launch
            }

            Timber.tag("SegmentInfo").d("currentSegment: %s", currentSegment)

            // SponsorBlock follows its own setting
            if (currentSegment.sponsorBlockCategory != null) {
                if (sponsorBlockMode == SPONSORBLOCK_AUTO) {
                    skipSegment(currentSegment)
                } else if (_uiState.value.currentSegment != currentSegment) {
                    _uiState.update {
                        it.copy(
                            currentSegment = currentSegment,
                            currentSkipButtonStringRes = getSkipButtonTextStringId(currentSegment),
                        )
                    }
                }
                return@launch
            }

            if (
                segmentsAutoSkip &&
                    segmentsAutoSkipTypes.contains(currentSegment.type.toString()) &&
                    (segmentsAutoSkipMode == Constants.PlayerMediaSegmentsAutoSkip.ALWAYS ||
                        (segmentsAutoSkipMode == Constants.PlayerMediaSegmentsAutoSkip.PIP &&
                            isInPictureInPictureMode))
            ) {
                // Auto Skip segment
                skipSegment(currentSegment)
            } else if (segmentsSkipButtonTypes.contains(currentSegment.type.toString())) {
                // Skip Button segment
                _uiState.update {
                    it.copy(
                        currentSegment = currentSegment,
                        currentSkipButtonStringRes = getSkipButtonTextStringId(currentSegment),
                    )
                }
            } else {
                _uiState.update { it.copy(currentSegment = null) }
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        Timber.d("Playing MediaItem: ${mediaItem?.mediaId}")
        // A looping video starting over: the same video, with nothing to look up again
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        readPlayedRule()
        savedJrwiMs = null
        savedTaMs = null
        savedJellyfinMs = null
        uploadOfItemId = null
        // Another video: nothing of the last one may be saved to it or applied to it before its own
        // is looked up
        if (mediaItem?.mediaId != taVideoItemId) {
            taVideoId = null
            taVideoItemId = null
            taSegments = emptyList()
        }
        savedElsewhere = null
        // Another video: the question after the last one goes
        choiceJob?.cancel()
        if (_uiState.value.afterChoice != null) _uiState.update { it.copy(afterChoice = null) }
        // A video of the play queue, or a JRWI show's next episode, carries on from where it was
        // left
        startAt.remove(mediaItem?.mediaId)?.let { player.seekTo(it) }
        noteSource(mediaItem?.mediaId, reason)
        // Watched before, it's being watched again: the mark comes off at its first save
        items
            .firstOrNull { it.itemId.toString() == mediaItem?.mediaId }
            ?.let { watchedAgain.start(it.itemId, it.played) }
        // The same video loaded again, as in another quality, has the same thumbnails
        if (mediaItem?.mediaId != trickplayMediaId) clearTrickplay()
        // A video that plays straight on from the last one doesn't pause in between
        resyncJob?.cancel()
        if (player.isPlaying) resyncOnce()
        savedStateHandle["mediaItemIndex"] = player.currentMediaItemIndex
        viewModelScope.launch {
            try {
                items
                    .first { it.itemId.toString() == player.currentMediaItem?.mediaId }
                    .let { item ->
                        val hideNumbers = appPreferences.getValue(appPreferences.hideEpisodeNumbers)
                        val itemTitle =
                            if (
                                !hideNumbers &&
                                    item.parentIndexNumber != null &&
                                    item.indexNumber != null
                            ) {
                                if (item.indexNumberEnd == null) {
                                    "S${item.parentIndexNumber}:E${item.indexNumber} - ${item.name}"
                                } else {
                                    "S${item.parentIndexNumber}:E${item.indexNumber}-${item.indexNumberEnd} - ${item.name}"
                                }
                            } else {
                                item.name
                            }
                        _uiState.update {
                            it.copy(
                                currentItemTitle = itemTitle,
                                currentItemSubtitle = item.subtitle,
                                currentSegment = null,
                                currentChapters = item.chapters,
                                fileLoaded = false,
                                currentQuality = playlistManager.quality,
                                canChangeQuality = !item.isLocal,
                                isAudioOnly = item.isAudioOnly,
                            )
                        }

                        // The archiver's audio has nothing more to look up in Jellyfin
                        if (isJrwiAudio(item.itemId.toString())) return@let

                        launch { loadJrwiInfo(item.itemId) }

                        repository.postPlaybackStart(item.itemId)

                        if (segmentsSkipButton || segmentsAutoSkip) {
                            getSegments(item.itemId)
                        }

                        launch { loadTubeArchivistInfo(item.itemId) }

                        if (appPreferences.getValue(appPreferences.playerTrickplay)) {
                            getTrickplay(item)
                        }

                        prepareAround(item)

                        Timber.tag("PlayerItems").d(items.map { it.indexNumber }.toString())
                    }
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    /**
     * As a video starts: whether it's from the play queue, which it then leaves, with what came
     * before the queue still to go on with, or a video that what follows it is worked out from.
     */
    private fun noteSource(mediaId: String?, reason: Int) {
        val again = mediaId == startedMediaId
        val before = startedMediaId
        startedMediaId = mediaId
        val queued = queuedNext?.takeIf {
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                it.item.itemId.toString() == mediaId
        }
        when {
            // Unless it's what would have come after the queue anyway
            queued != null && sourceNext?.itemId != queued.item.itemId ->
                queuedAfter = queuedAfter ?: before
            // The same video loaded again, as in another quality
            again && queuedAfter != null -> Unit
            else -> {
                queuedAfter = null
                if (jrwiNextFor != mediaId) sourceNext = null
            }
        }
        if (queued != null) queuedNext = null
        queuedKind =
            when {
                queuedAfter == null -> null
                queued != null -> queued.kind.serialName
                else -> queuedKind
            }
        mediaId
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?.let { playQueue.started(itemId = it, videoId = queued?.entry?.videoId) }
    }

    /** Puts the videos before and after [item] around it, once it has started. */
    private suspend fun prepareAround(item: PlayerItem) {
        // One from the play queue has no place of its own in the playlist or season
        if (queuedAfter == null) {
            val mediaId = item.itemId.toString()
            val known = playlistManager.moveTo(item.itemId)
            _uiState.update { it.copy(taVideoId = playlistManager.currentTaVideoId) }
            rememberPlaylistPosition()
            if (known) {
                val previous = playlistManager.getPreviousPlayerItem(items)
                val next = playlistManager.getNextPlayerItem(items)
                if (player.currentMediaItem?.mediaId != mediaId) return
                setPreceding(previous)
                // A JRWI show's next episode comes first, when it was found before this came in
                if (jrwiNextFor != mediaId) sourceNext = next
            }
        } else {
            _uiState.update { it.copy(taVideoId = null) }
        }
        applyNext()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // Report playback stopped for current item and transition to the next one
        if (
            !playWhenReady &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                player.playbackState == ExoPlayer.STATE_READY
        ) {
            val endedVideoId = taVideoIdFor(player.currentMediaItem?.mediaId)
            reportJrwiProgress(force = true, finished = true)
            player.currentMediaItem
                ?.mediaId
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?.let { lastPlayed.finished(itemId = it) }
            viewModelScope.launch {
                val mediaId = player.currentMediaItem?.mediaId
                val position = player.currentPosition
                val duration = player.duration
                // Played to its end: the coordinator's rule marks it watched
                if (!isJrwiAudio(mediaId)) {
                    mediaId
                        ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?.takeIf { jrwiItem == null && taVideoItemId == it.toString() }
                        ?.let {
                            saveToCoordinator(
                                it,
                                endedVideoId,
                                position,
                                duration.takeIf { d -> d > 0 },
                            )
                        }
                }
                try {
                    if (!isJrwiAudio(mediaId)) {
                        repository.postPlaybackStop(
                            UUID.fromString(mediaId),
                            position.times(10000),
                            position.div(duration.toFloat()).times(100).toInt(),
                        )
                    }
                } catch (e: Exception) {
                    Timber.e(e)
                }
                endedVideoId?.let { MediaChanges.watched(videoId = it) }
                offerPlayedDownload(mediaId)
                // A video just added to the play queue may still be looked up
                if (queuedNext == null) withTimeoutOrNull(QUEUED_WAIT_MS) { queuedJob?.join() }
                if (player.currentMediaItem?.mediaId != mediaId) return@launch
                val cancelled = upNextCancelledFor == mediaId
                // The sleep timer was set to stop here
                val sleep = _uiState.value.sleepTimer == SleepTimer.EndOfVideo
                val startOver = loopsAfter(mediaId)
                _uiState.update {
                    it.copy(upNext = null, sleepTimer = if (sleep) null else it.sleepTimer)
                }
                val rolled = rolledOfferFor(mediaId)
                if (!cancelled && !sleep && mediaId != null && whereToNext(mediaId)) {
                    // A JRWI episode asks where to next: its Rolled, the next episode, or that
                    // in its other version; with autoplay off too, only without the seconds
                    // running out
                    offerAfterChoice(mediaId, rolled, timed = autoplay)
                } else if (
                    // What was put in the play queue plays with autoplay off too
                    (autoplay || queuedNext != null) &&
                        !cancelled &&
                        !sleep &&
                        player.hasNextMediaItem()
                ) {
                    player.seekToNextMediaItem()
                    player.play()
                } else if (
                    autoplay &&
                        !cancelled &&
                        !sleep &&
                        audioNextFor(mediaId)?.let { continueInAudio(it) } == true
                ) {
                    // The app's audio player goes on with the next episode
                } else if (startOver) {
                    restartTaPlaylist()
                } else {
                    // The playlist carries on from the next video next time
                    taPlaylistId?.let { playlistId ->
                        val next = playlistManager.nextTaVideoId
                        if (next != null) {
                            taPlaylistSessions.update(playlistId, taPlaylistName, next)
                        } else {
                            taPlaylistSessions.remove(playlistId)
                        }
                    }
                    eventsChannel.trySend(PlayerEvents.NavigateBack)
                }
            }
        }
    }

    /**
     * Whether the playlist starts over once [mediaId], its last video, ends: it loops, and the next
     * video would have played on its own.
     */
    private fun loopsAfter(mediaId: String?): Boolean =
        loopPlaylist &&
            autoplay &&
            taPlaylistId != null &&
            playlistManager.firstTaTitle != null &&
            !player.hasNextMediaItem() &&
            mediaId != upNextCancelledFor &&
            _uiState.value.sleepTimer != SleepTimer.EndOfVideo

    /** Turns starting the playlist over after its last video on or off. */
    fun setLoopPlaylist(enabled: Boolean) {
        loopPlaylist = enabled
        _uiState.update { it.copy(loopPlaylist = enabled) }
        updateUpNext()
    }

    /**
     * Plays the playlist's videos in a random order from the one playing on, or in its own order
     * again.
     */
    fun setShufflePlaylist(enabled: Boolean) {
        playlistManager.shuffled = enabled
        _uiState.update { it.copy(shufflePlaylist = enabled) }
        showTaPlaylistVideos()
        val mediaId = startedMediaId
        if (currentIndex() == null) return
        viewModelScope.launch {
            val previous = playlistManager.getPreviousPlayerItem(items)
            val next = playlistManager.getNextPlayerItem(items)
            if (startedMediaId != mediaId || playlistManager.shuffled != enabled) return@launch
            if (queuedAfter == null) setPreceding(previous)
            sourceNext = next
            applyNext()
        }
    }

    /** Starts the playlist over from its first video, once its last one has ended. */
    private fun restartTaPlaylist() {
        startInTaPlaylist(onFailure = { eventsChannel.trySend(PlayerEvents.NavigateBack) }) {
            playlistManager.restart()
        }
    }

    /** Plays one of the playlist's videos, picked from the playlist in the player. */
    fun playTaPlaylistVideo(videoId: String) {
        if (queuedAfter == null && videoId == playlistManager.currentTaVideoId) return
        _uiState.update { it.copy(upNext = null) }
        reportLeaving()
        startInTaPlaylist(onFailure = ::showVideoMissing) { playlistManager.startAt(videoId) }
    }

    /** Swaps what's in the player for the playlist's video that [start] gives. */
    private fun startInTaPlaylist(onFailure: () -> Unit, start: suspend () -> PlayerItem?) {
        viewModelScope.launch {
            val first =
                try {
                    start()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Could not move in the playlist")
                    null
                }
            if (first == null) {
                onFailure()
                return@launch
            }
            // Not a queued video loaded again, when it happens to be the one that's playing
            queuedAfter = null
            items = mutableListOf(first)
            currentMediaItemIndex = 0
            player.setMediaItems(listOf(first.toMediaItem()), 0, first.playbackPosition)
            player.prepare()
            player.play()
        }
    }

    /**
     * Gets the TubeArchivist playlist [playlistId] ready to play from, or none for null. When it
     * can't be loaded, the video plays without it.
     */
    private suspend fun loadTaPlaylist(playlistId: String?) {
        taVideosJob?.cancel()
        taPlaylistVideos = emptyList()
        taPlaylistId = null
        _uiState.update { it.copy(taPlaylistVideos = emptyList(), shufflePlaylist = false) }
        val playlist =
            try {
                playlistId?.let { taPlaylists.playable(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load playlist $playlistId, playing the video alone")
                null
            }
        playlistManager.setTubeArchivistPlaylist(playlist)
        if (playlist == null) return
        taPlaylistName = playlist.playlist.name
        taPlaylistId = playlistId
        refreshTaPlaylistVideos()
    }

    // The playlist's videos as loaded, in its own order
    private var taPlaylistVideos: List<TaVideo> = emptyList()
    private var taVideosJob: Job? = null

    /**
     * Loads the playlist's videos again, with how far each was watched, as the playlist opens: what
     * the phone knows of them first, until TubeArchivist answers with them in full.
     */
    fun refreshTaPlaylistVideos() {
        val playlistId = taPlaylistId ?: return
        taVideosJob?.cancel()
        taVideosJob = viewModelScope.launch {
            try {
                val first = taPlaylistVideos.isEmpty()
                taPlaylists.content(playlistId, keptFirst = first).collect { content ->
                    taPlaylistVideos = content.videos
                    showTaPlaylistVideos()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the videos of playlist $playlistId")
            }
        }
    }

    /** Shows the playlist's videos in the order they play in. */
    private fun showTaPlaylistVideos() {
        val byId = taPlaylistVideos.associateBy { it.youtubeId }
        _uiState.update {
            it.copy(taPlaylistVideos = playlistManager.taVideoIds.mapNotNull(byId::get))
        }
    }

    /** The address of TubeArchivist, for the thumbnails in the player's playlist. */
    val taBaseUrl: String?
        get() = taApi.baseUrl

    /** The address of the JRWI archiver, for the pictures of its comments. */
    val jrwiBaseUrl: String?
        get() = jrwiApi.baseUrl

    /** Notes where the TubeArchivist playlist is, so Home can carry on from there. */
    private fun rememberPlaylistPosition() {
        val playlistId = taPlaylistId ?: return
        val videoId = playlistManager.currentTaVideoId ?: return
        taPlaylistSessions.update(playlistId, taPlaylistName, videoId)
    }

    /**
     * Back from the background: when another device saved a newer place for the video since this
     * player last saved its own, goes there, and says so. The archive is asked for a JRWI episode,
     * TubeArchivist for one of its videos, and Jellyfin for the rest, as each holds the place the
     * app's pages start from. Nothing changes while the video plays, as this player is then the one
     * saving. With [resume], playback starts again once that's settled, as it was before the app
     * was left; null leaves it as it is.
     */
    fun catchUpWithServer(resume: Boolean?) {
        catchUpJob?.cancel()
        val mediaId = player.currentMediaItem?.mediaId
        if (player.isPlaying || mediaId == null) {
            resume?.let { player.playWhenReady = it }
            return
        }
        catchUpJob = viewModelScope.launch {
            try {
                val finished =
                    try {
                        withTimeoutOrNull(CATCH_UP_TIMEOUT_MS) { finishedElsewhereSince(mediaId) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Could not check whether it was finished elsewhere")
                        null
                    }
                if (finished == true && player.currentMediaItem?.mediaId == mediaId) {
                    closeFinishedElsewhere()
                    return@launch
                }
                val newer =
                    try {
                        withTimeoutOrNull(CATCH_UP_TIMEOUT_MS) { newerElsewhere(mediaId) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Could not check for a newer place")
                        null
                    }
                if (newer != null && player.currentMediaItem?.mediaId == mediaId) {
                    player.seekTo(newer)
                    eventsChannel.trySend(PlayerEvents.CaughtUp(newer))
                }
            } finally {
                // Closing as it was finished elsewhere: not started again on the way out
                if (!finishedElsewhere) resume?.let { player.playWhenReady = it }
            }
        }
    }

    /**
     * Where another device left the video [mediaId], when it's more than a few seconds from where
     * this player last saved it there. Null when this player saved nothing there yet, the episode
     * was finished elsewhere, or the server's place is the start, which is where Jellyfin puts a
     * video played to its end or barely begun.
     */
    private suspend fun newerElsewhere(mediaId: String): Long? {
        val episode = jrwiItem
        if (episode != null) {
            val saved = savedJrwiMs ?: return null
            val progress =
                jrwiProgress.progress(episode, audio = isJrwiAudio(mediaId)) ?: return null
            if (progress.finished) return null
            return movedFrom(saved, (progress.position * 1000).toLong())
        }
        if (isJrwiAudio(mediaId)) return null
        // Not looked up yet, so the video it is isn't known: nothing to compare
        if (taVideoItemId != mediaId) return null
        val videoId = taVideoIdFor(mediaId)
        // Told as it happened, while the app was away
        savedElsewhere
            ?.takeIf { (key) -> key == (videoId ?: mediaId) }
            ?.let { (_, positionMs, finished) ->
                savedElsewhere = null
                if (finished) return null
                return positionMs.takeIf {
                    it > 0 && abs(it - player.currentPosition) > CATCH_UP_TOLERANCE_MS
                }
            }
        // The coordinator knows which player saved last (phase 3), so no margin is needed
        if (progressSync.takesSaves()) {
            val kept =
                progressSync.kept(
                    youtubeId = videoId,
                    jellyfinItem = UUID.fromString(mediaId).takeIf { videoId == null },
                )
            if (kept?.position != null) {
                if (kept.player == jrwiPlayerId || kept.finished) return null
                val positionMs = (kept.position!! * 1000).toLong()
                return positionMs.takeIf {
                    it > 0 && abs(it - player.currentPosition) > CATCH_UP_TOLERANCE_MS
                }
            }
        }
        if (videoId != null && taApi.isConfigured) {
            val saved = savedTaMs ?: return null
            val position = taApi.getVideo(videoId).player?.position ?: return null
            return movedFrom(saved, (position * 1000).toLong())
        }
        val saved = savedJellyfinMs ?: return null
        val item = repository.getItem(UUID.fromString(mediaId)) ?: return null
        return movedFrom(saved, item.playbackPositionTicks / 10_000)
    }

    private fun movedFrom(savedMs: Long, serverMs: Long): Long? = serverMs.takeIf {
        it > 0 && abs(it - savedMs) > CATCH_UP_TOLERANCE_MS
    }

    /**
     * Turns starting the video over when it ends on or off, for whatever this player plays next
     * too, until it's closed. While it's on, nothing plays after it and there's no Up next card. It
     * starts over from its beginning without a gap, as ExoPlayer repeats it; a sleep timer set to
     * the end of the video comes first, so the video then stops there.
     */
    fun setLoopVideo(enabled: Boolean) {
        loopVideo = enabled
        _uiState.update { it.copy(loopVideo = enabled) }
        applyLoop()
        updateUpNext()
    }

    /**
     * Has ExoPlayer repeat the video while it loops, with nothing waiting at its end; otherwise the
     * player pauses at the end of each video, for autoplay, the playlist and the sleep timer to
     * decide what comes next.
     */
    private fun applyLoop() {
        val loop = loopVideo && _uiState.value.sleepTimer != SleepTimer.EndOfVideo
        (player as? ExoPlayer)?.pauseAtEndOfMediaItems = !loop
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    /**
     * Turns playing the next video on its own on or off, for this and later videos: for JRWI
     * episodes while one plays, else for the rest.
     */
    fun setAutoplay(enabled: Boolean) {
        appPreferences.setValue(autoplayPreference(), enabled)
        if (enabled) upNextCancelledFor = null
        _uiState.update { it.copy(autoplay = enabled, upNext = if (enabled) it.upNext else null) }
    }

    /**
     * Shows the next video during the last seconds of this one, when it's going to play on its own.
     */
    fun updateUpNext() {
        val mediaId = player.currentMediaItem?.mediaId
        val duration = player.duration
        val remaining = duration - player.currentPosition
        // A looping playlist's first video comes after its last
        val startOver = loopsAfter(mediaId)
        // Or the JRWI show's next episode, in the audio player
        val audioNext = if (player.hasNextMediaItem()) null else audioNextFor(mediaId)
        val upNext =
            (if (
                (autoplay || queuedNext != null) &&
                    !loopVideo &&
                    _uiState.value.sleepTimer != SleepTimer.EndOfVideo &&
                    mediaId != null &&
                    mediaId != upNextCancelledFor &&
                    // A JRWI episode asks where to next at its end instead
                    !whereToNext(mediaId) &&
                    (player.hasNextMediaItem() || startOver || audioNext != null) &&
                    duration > 0 &&
                    remaining in 0..UP_NEXT_MS
            ) {
                if (player.hasNextMediaItem()) {
                    val next = player.getMediaItemAt(player.nextMediaItemIndex)
                    UpNext(
                        title = next.mediaMetadata.title?.toString().orEmpty(),
                        secondsLeft = ceil(remaining / 1000.0).toInt(),
                        image = upNextImage(next.mediaId),
                    )
                } else if (audioNext != null) {
                    UpNext(
                        title = audioNext.title,
                        secondsLeft = ceil(remaining / 1000.0).toInt(),
                        image =
                            jrwiDownloads.thumbnailUri(audioNext.id)
                                ?: jrwiApi.fileUrlWithToken(audioNext.thumbnail),
                        inAudio = true,
                    )
                } else {
                    UpNext(
                        title = playlistManager.firstTaTitle.orEmpty(),
                        secondsLeft = ceil(remaining / 1000.0).toInt(),
                    )
                }
            } else {
                null
            })
        if (upNext != _uiState.value.upNext) _uiState.update { it.copy(upNext = upNext) }
    }

    /**
     * Offers to delete the download of [mediaId] once it has played: at its end, or when it's left
     * where it counts as watched ([PlayedRule]). A JRWI episode's audio offers its own download.
     */
    private fun offerPlayedDownload(
        mediaId: String?,
        position: Long? = null,
        duration: Long? = null,
    ) {
        if (mediaId == null || mediaId == offeredDownloadFor) return
        val jrwi = isJrwiAudio(mediaId) || jrwiItem != null
        if (position != null && !playedRules.watched(position, duration ?: 0L, jrwi)) return
        offeredDownloadFor = mediaId
        if (isJrwiAudio(mediaId)) {
            jrwiItem?.let { playedDownloads.playedJrwiAudio(it.id, it.title) }
            return
        }
        val itemId = runCatching { UUID.fromString(mediaId) }.getOrNull() ?: return
        val item = items.firstOrNull { it.itemId == itemId } ?: return
        if (!item.isLocal) return
        playedDownloads.playedVideo(itemId, item.name, jrwiItemId = jrwiItem?.id)
    }

    // The video whose download was last offered for deleting, so it's asked about once
    private var offeredDownloadFor: String? = null

    // The watched rules for that, read as each video starts
    @Volatile private var playedRules = PlayedRule.OWN

    private fun readPlayedRule() {
        viewModelScope.launch { playedRules = PlayedRule.read(progressSync, jrwiApi) }
    }

    /**
     * A download deleted from the popup while its video is still in the player's queue: played
     * again from there, it streams from the server, or else it leaves the queue.
     */
    private fun onDownloadDeleted(offer: PlayedDownload) {
        val itemId =
            offer.jellyfinItemId?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return
        viewModelScope.launch {
            val item = items.firstOrNull { it.itemId == itemId } ?: return@launch
            val reloaded =
                try {
                    playlistManager.reloadPlayerItem(item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "The deleted video can't be streamed")
                    null
                }
            val index = items.indexOfFirst { it.itemId == itemId }
            if (index < 0 || index == player.currentMediaItemIndex) return@launch
            if (reloaded != null && !reloaded.isLocal) {
                items[index] = reloaded
                player.replaceMediaItem(index, reloaded.toMediaItem())
            } else {
                items.removeAt(index)
                player.removeMediaItem(index)
            }
        }
    }

    // The picture found for the next video, kept so the files aren't looked at on every update
    private var upNextImageFor: Pair<String, String?>? = null

    /**
     * The next video's picture: the copy saved with its download, or else the one on the Jellyfin
     * server, which TubeArchivist's plugin sets to the video's thumbnail.
     */
    private fun upNextImage(itemId: String): String? {
        upNextImageFor?.let { (id, image) -> if (id == itemId) return image }
        val image =
            try {
                val saved = File(application.filesDir, "images/$itemId/primary")
                if (saved.exists()) {
                    Uri.fromFile(saved).toString()
                } else {
                    repository.getBaseUrl().trimEnd('/') +
                        "/items/$itemId/Images/Primary?fillWidth=$UP_NEXT_IMAGE_WIDTH&quality=90"
                }
            } catch (e: Exception) {
                Timber.w(e, "No picture for the next video")
                null
            }
        upNextImageFor = itemId to image
        return image
    }

    /** Tells Jellyfin and TubeArchivist where the video was left, as something else starts. */
    private fun reportLeaving() {
        val mediaId = player.currentMediaItem?.mediaId
        val duration = player.duration
        offerPlayedDownload(mediaId, player.currentPosition, duration)
        // Paused while another player moved the video on: leaving it doesn't put it back
        val newer = newerFromAnotherPlayer(mediaId).takeIf { !player.isPlaying }
        val position =
            newer?.let { (positionMs, finished) ->
                if (finished && duration > 0) duration else positionMs
            } ?: player.currentPosition
        if (newer == null) reportTaProgress(force = true)
        mediaId
            ?.takeIf { !isJrwiAudio(it) && newer == null }
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?.let { reportCoordinatorProgress(it, force = true) }
        // Left before the end: the archive decides from the place whether that's watched
        reportJrwiProgress(force = true)
        if (mediaId != null && duration > 0 && !isJrwiAudio(mediaId)) {
            viewModelScope.launch {
                try {
                    repository.postPlaybackStop(
                        UUID.fromString(mediaId),
                        position.times(10000),
                        position.div(duration.toFloat()).times(100).toInt(),
                    )
                    if (player.currentMediaItem?.mediaId == mediaId) savedJellyfinMs = position
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e)
                }
            }
        }
    }

    /** Plays the next video right away, saving where this one was left first. */
    fun playNextNow() {
        _uiState.update { it.copy(upNext = null) }
        val mediaId = player.currentMediaItem?.mediaId
        val startOver = loopsAfter(mediaId)
        if (!player.hasNextMediaItem() && !startOver) {
            // The show's next episode, in the audio player
            audioNextFor(mediaId)?.let { continueInAudio(it) }
            return
        }
        reportLeaving()
        if (startOver) {
            restartTaPlaylist()
        } else {
            player.seekToNextMediaItem()
            player.play()
        }
    }

    /**
     * Pauses in [minutes], turning the sound down over the last seconds so it doesn't stop
     * abruptly. Replaces a timer already set.
     */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        val endsAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        _uiState.update { it.copy(sleepTimer = SleepTimer.At(endsAt), upNext = null) }
        applyLoop()
        sleepJob = viewModelScope.launch {
            // Only players that let their volume be set fade out
            val canFade = player.isCommandAvailable(Player.COMMAND_SET_VOLUME)
            var volumeBefore: Float? = null
            try {
                while (true) {
                    val left = endsAt - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    if (canFade && left <= SLEEP_FADE_MS) {
                        val before = volumeBefore ?: player.volume.also { volumeBefore = it }
                        player.volume = before * (left.toFloat() / SLEEP_FADE_MS)
                    }
                    delay(
                        if (left <= SLEEP_FADE_MS) SLEEP_FADE_STEP_MS
                        else minOf(left - SLEEP_FADE_MS, 1000L)
                    )
                }
                player.pause()
                reportTaProgress(force = true)
                _uiState.update { it.copy(sleepTimer = null) }
                eventsChannel.trySend(PlayerEvents.SleepTimerPaused)
            } finally {
                // Back to how loud it was, for when playback is started again
                volumeBefore?.let { player.volume = it }
            }
        }
    }

    /** Stops when this video ends, rather than playing the next one. */
    fun setSleepTimerAtEnd() {
        sleepJob?.cancel()
        sleepJob = null
        _uiState.update { it.copy(sleepTimer = SleepTimer.EndOfVideo, upNext = null) }
        applyLoop()
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _uiState.update { it.copy(sleepTimer = null) }
        applyLoop()
    }

    /** Lets this video end without the next one playing after it. */
    fun cancelUpNext() {
        upNextCancelledFor = player.currentMediaItem?.mediaId
        _uiState.update { it.copy(upNext = null) }
    }

    override fun onPlaybackStateChanged(state: Int) {
        var stateString = "UNKNOWN_STATE             -"
        when (state) {
            ExoPlayer.STATE_IDLE -> {
                stateString = "ExoPlayer.STATE_IDLE      -"
            }
            ExoPlayer.STATE_BUFFERING -> {
                stateString = "ExoPlayer.STATE_BUFFERING -"
            }
            ExoPlayer.STATE_READY -> {
                stateString = "ExoPlayer.STATE_READY     -"
                _uiState.update { it.copy(fileLoaded = true) }
            }
            ExoPlayer.STATE_ENDED -> {
                stateString = "ExoPlayer.STATE_ENDED     -"
                if (loopsAfter(player.currentMediaItem?.mediaId)) {
                    // A looping playlist starts over instead
                    restartTaPlaylist()
                } else {
                    // Watched to the end of the playlist
                    taPlaylistId?.let { playlistId ->
                        if (playlistManager.nextTaVideoId == null) {
                            taPlaylistSessions.remove(playlistId)
                        }
                    }
                    eventsChannel.trySend(PlayerEvents.NavigateBack)
                }
            }
        }
        Timber.d("Changed player state to $stateString")
    }

    override fun onCleared() {
        super.onCleared()
        Timber.d("Clearing Player ViewModel")
        releasePlayer()
    }

    fun switchToTrack(trackType: @C.TrackType Int, index: Int) {
        // Index -1 equals disable track
        if (index == -1) {
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(trackType)
                    .setTrackTypeDisabled(trackType, true)
                    .build()
        } else {
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(
                        TrackSelectionOverride(
                            player.currentTracks.groups
                                .filter { it.type == trackType && it.isSupported }[index]
                                .mediaTrackGroup,
                            0,
                        )
                    )
                    .setTrackTypeDisabled(trackType, false)
                    .build()
        }
    }

    // The subtitle track turned off last, to turn back on
    private var lastSubtitleTrack: String? = null

    /**
     * Turns subtitles off, or back on with the track that was on before, or else the first one.
     * Returns whether they're on now.
     */
    fun toggleSubtitles(): Boolean {
        val groups =
            player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        if (groups.isEmpty()) return false
        val selected = groups.indexOfFirst { it.isSelected }
        if (selected >= 0) {
            lastSubtitleTrack = groups[selected].mediaTrackGroup.id
            switchToTrack(C.TRACK_TYPE_TEXT, -1)
            return false
        }
        val previous = groups.indexOfFirst { it.mediaTrackGroup.id == lastSubtitleTrack }
        switchToTrack(C.TRACK_TYPE_TEXT, previous.coerceAtLeast(0))
        return true
    }

    /**
     * Plays the picture as well when Settings stream only the sound, as asked for from the audio
     * player. Called before [initializePlayer].
     */
    fun preferVideo() {
        if (playlistManager.quality == StreamQuality.AUDIO_ONLY) {
            playlistManager.quality = StreamQuality.ORIGINAL
        }
    }

    /**
     * Streams every item that isn't downloaded in [quality] from now on, carrying on from the same
     * spot. [showErrors] tells the user when the server couldn't convert the video.
     */
    fun selectQuality(quality: StreamQuality, showErrors: Boolean = true) {
        if (quality == playlistManager.quality) return
        playlistManager.quality = quality
        _uiState.update { it.copy(currentQuality = quality) }

        viewModelScope.launch {
            val index = player.currentMediaItemIndex
            val position = player.currentPosition
            val playWhenReady = player.playWhenReady

            // All at once: the server is asked for each queued video's stream, and the one
            // playing waits for them all
            val reloaded = coroutineScope {
                items.map { item -> async { reloadedOrSame(item) } }.awaitAll()
            }

            val current = reloaded.getOrNull(index)
            if (
                showErrors &&
                    quality != StreamQuality.ORIGINAL &&
                    current != null &&
                    !current.isTranscoded
            ) {
                Toast.makeText(application, R.string.quality_failed, Toast.LENGTH_LONG).show()
            }
            _uiState.update { it.copy(isAudioOnly = current?.isAudioOnly == true) }

            // It played on while the streams were asked for, so it carries on from where it got to
            val resumeAt =
                if (player.currentMediaItemIndex == index) player.currentPosition else position
            items = reloaded.toMutableList()
            // What waits behind the play queue isn't in the player yet
            val byId = reloaded.associateBy { it.itemId }
            sourceNext = sourceNext?.let { byId[it.itemId] ?: reloadedOrSame(it) }
            queuedNext = queuedNext?.let {
                QueuedItem(it.entry, it.kind, byId[it.item.itemId] ?: reloadedOrSame(it.item))
            }
            player.setMediaItems(items.map { it.toMediaItem() }, index, resumeAt)
            player.prepare()
            player.playWhenReady = playWhenReady
        }
    }

    /** [item] with its stream in the quality picked, or as it was when that can't be loaded. */
    private suspend fun reloadedOrSame(item: PlayerItem): PlayerItem =
        if (item.isLocal) {
            item
        } else {
            try {
                playlistManager.reloadPlayerItem(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e)
                item
            }
        }

    /**
     * Called when the player screen goes away while playback carries on. If the setting is on, it
     * switches to streaming only the sound after a short wait, so quickly checking another app
     * doesn't interrupt playback.
     */
    fun onPlayerHidden() {
        backgroundAudioOnlyJob?.cancel()
        if (!appPreferences.getValue(appPreferences.playerBackgroundAudioOnly)) return
        backgroundAudioOnlyJob = viewModelScope.launch {
            delay(BACKGROUND_AUDIO_ONLY_DELAY_MS)
            val current = items.getOrNull(player.currentMediaItemIndex) ?: return@launch
            if (current.isLocal || playlistManager.quality == StreamQuality.AUDIO_ONLY) {
                return@launch
            }
            qualityBeforeBackground = playlistManager.quality
            selectQuality(StreamQuality.AUDIO_ONLY, showErrors = false)
        }
    }

    /** Called when the player screen is shown again; brings the picture back if it was dropped. */
    fun onPlayerShown() {
        backgroundAudioOnlyJob?.cancel()
        backgroundAudioOnlyJob = null
        val previous = qualityBeforeBackground ?: return
        qualityBeforeBackground = null
        selectQuality(previous)
    }

    /**
     * Turns video decoding off while playing in the background and back on when the player is shown
     * again. The picture coming back joins the sound as it plays on and catches up by itself, which
     * the guard watches, and resyncs if it stays behind. Tunneled, where the phone times the
     * picture and nothing can be measured, or without the guard, it's put back in step with a
     * resync as before.
     */
    fun setVideoEnabled(enabled: Boolean) {
        val exo = player as? ExoPlayer ?: return
        val parameters = player.trackSelectionParameters
        if (parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == !enabled) return
        try {
            if (!enabled) tunneledBeforeHidden = exo.isTunnelingEnabled
            player.trackSelectionParameters =
                parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled).build()
            if (enabled && (!syncGuard.enabled || tunneledBeforeHidden)) {
                resync("picture back after the background")
            }
            // The guard has nothing to look at without the picture, so it rests until it's back
            watchSync(player.isPlaying)
        } catch (e: IllegalStateException) {
            Timber.e(e)
        }
    }

    /** Whether tunneled playback is asked for, which the menu and settings turn on and off. */
    val tunnelingOn: Boolean
        get() = trackSelector.parameters.tunnelingEnabled

    /**
     * Turns tunneled playback on or off, for this video and from now on. ExoPlayer restarts the
     * decoders for it, so sound and picture are put back in step after.
     */
    fun setTunneling(enabled: Boolean) {
        appPreferences.setValue(appPreferences.playerTunneling, enabled)
        trackSelector.setParameters(
            trackSelector.buildUponParameters().setTunnelingEnabled(enabled)
        )
        resync(if (enabled) "tunneled playback turned on" else "tunneled playback turned off")
    }

    /**
     * What's playing and how, for the player's Playback info: the formats, the decoders, whether
     * playback is tunneled, and the frames shown and dropped. For finding out why sound and picture
     * drift apart.
     */
    fun playbackInfo(): List<Pair<String, String>> {
        val exo = player as? ExoPlayer ?: return emptyList()
        val video = exo.videoFormat
        val audio = exo.audioFormat
        val counters = exo.videoDecoderCounters
        val uri = exo.currentMediaItem?.localConfiguration?.uri
        val local = uri?.scheme == "file" || uri?.scheme == "content"
        return buildList {
            add(
                "Source" to
                    if (local) "Downloaded"
                    else "Streamed, ${playlistManager.quality.name.lowercase()}"
            )
            video?.let { format ->
                add(
                    "Video" to
                        listOfNotNull(
                                format.codecs ?: format.sampleMimeType,
                                "${format.width}×${format.height}",
                                format.frameRate.takeIf { it > 0 }?.let { "%.2f fps".format(it) },
                                format.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                            )
                            .joinToString(", ")
                )
            }
            add("Video decoder" to decoderDescription(videoDecoderName))
            audio?.let { format ->
                add(
                    "Audio" to
                        listOfNotNull(
                                format.codecs ?: format.sampleMimeType,
                                format.sampleRate.takeIf { it > 0 }?.let { "$it Hz" },
                                format.channelCount.takeIf { it > 0 }?.let { "$it channels" },
                            )
                            .joinToString(", ")
                )
            }
            add("Audio decoder" to decoderDescription(audioDecoderName))
            add(
                "Tunneled playback" to
                    when {
                        !tunnelingOn -> "Off"
                        exo.isTunnelingEnabled -> "On, in use"
                        else -> "On, but not possible for this video on this phone"
                    }
            )
            counters?.let {
                it.ensureUpdated()
                add(
                    "Frames" to
                        "${it.renderedOutputBufferCount} shown, ${it.droppedBufferCount} dropped, " +
                            "${it.skippedOutputBufferCount} skipped"
                )
                add("Most dropped in a row" to it.maxConsecutiveDroppedBufferCount.toString())
            }
            add("Speed" to "${exo.playbackParameters.speed}x")
            add(
                "Buffered ahead" to
                    "%.1f s".format((exo.bufferedPosition - exo.currentPosition) / 1000.0)
            )
            addAll(syncGuard.info())
        }
    }

    /**
     * What happened to sound and picture lately, oldest first, each with its time of day:
     * rebuffers, the sound running dry, resyncs and why. Shown under the Playback info.
     */
    fun syncRecord(): List<String> = syncGuard.record()

    private fun decoderDescription(name: String?): String =
        when {
            name == null -> "Not known yet"
            // Android's own decoders run on the processor rather than the video hardware
            name.startsWith("c2.android.") || name.startsWith("OMX.google.") -> "$name (software)"
            name.contains("ffmpeg", ignoreCase = true) -> "$name (software)"
            else -> name
        }

    fun selectSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        playbackSpeed = speed
    }

    private suspend fun getSegments(itemId: UUID) {
        try {
            currentMediaItemSegments = repository.getSegments(itemId)
        } catch (e: Exception) {
            currentMediaItemSegments = emptyList()
            Timber.e(e)
        }
    }

    /**
     * Sets up the scrubbing thumbnails of the video that's now playing. Their sheets are fetched in
     * the background and read when the scrubber gets to them, so this doesn't wait for any of it.
     */
    private fun getTrickplay(item: PlayerItem) {
        // Another video may have started while this one's details were being fetched
        val mediaId = item.itemId.toString()
        if (player.currentMediaItem?.mediaId != mediaId) return
        if (mediaId == trickplayMediaId && trickplayJob?.isActive == true) return
        clearTrickplay()
        val trickplayInfo = item.trickplayInfo ?: return
        Timber.d("Trickplay Resolution: ${trickplayInfo.width}")

        val job = SupervisorJob(viewModelScope.coroutineContext[Job])
        val sheets =
            TrickplaySheets(trickplayInfo, CoroutineScope(viewModelScope.coroutineContext + job)) {
                sheet ->
                repository.getTrickplayData(item.itemId, trickplayInfo.width, sheet)
            }
        trickplayJob = job
        trickplayMediaId = mediaId
        _uiState.update { it.copy(currentTrickplay = sheets) }
        sheets.fetchAll()
    }

    /** Drops the scrubbing thumbnails, which are those of the video that played until now. */
    private fun clearTrickplay() {
        trickplayJob?.cancel()
        trickplayJob = null
        trickplayMediaId = null
        _uiState.update { it.copy(currentTrickplay = null) }
    }

    fun skipSegment(segment: FindroidSegment) {
        if (shouldSkipToNextEpisode(segment)) {
            player.seekToNextMediaItem()
        } else {
            player.seekTo(segment.endTicks)
        }
        _uiState.update { it.copy(currentSegment = null) }
    }

    // Check if the outro segment's end time is within n milliseconds of the player's total duration
    private fun shouldSkipToNextEpisode(segment: FindroidSegment): Boolean {
        return if (segment.type == FindroidSegmentType.OUTRO && player.hasNextMediaItem()) {
            val segmentEndTimeMillis = segment.endTicks
            val playerDurationMillis = player.duration
            val thresholdMillis =
                playerDurationMillis -
                    appPreferences.getValue(appPreferences.playerMediaSegmentsNextEpisodeThreshold)

            segmentEndTimeMillis > thresholdMillis
        } else {
            false
        }
    }

    private fun getSkipButtonTextStringId(segment: FindroidSegment): Int {
        segment.sponsorBlockCategory?.let { category ->
            return when (category) {
                "sponsor" -> R.string.player_controls_skip_sponsor
                "selfpromo" -> R.string.player_controls_skip_selfpromo
                "interaction" -> R.string.player_controls_skip_interaction
                "intro" -> R.string.player_controls_skip_intro
                "outro" -> R.string.player_controls_skip_outro
                "preview" -> R.string.player_controls_skip_preview
                "music_offtopic" -> R.string.player_controls_skip_music_offtopic
                "filler" -> R.string.player_controls_skip_filler
                else -> R.string.player_controls_skip_unknown
            }
        }
        return when (shouldSkipToNextEpisode(segment)) {
            true -> R.string.player_controls_next_episode
            false ->
                when (segment.type) {
                    FindroidSegmentType.INTRO -> R.string.player_controls_skip_intro
                    FindroidSegmentType.OUTRO -> R.string.player_controls_skip_outro
                    FindroidSegmentType.RECAP -> R.string.player_controls_skip_recap
                    FindroidSegmentType.COMMERCIAL -> R.string.player_controls_skip_commercial
                    FindroidSegmentType.PREVIEW -> R.string.player_controls_skip_preview
                    else -> R.string.player_controls_skip_unknown
                }
        }
    }

    /**
     * Get chapters of current item
     *
     * @return list of [PlayerChapter]
     */
    private fun getChapters(): List<PlayerChapter> {
        return uiState.value.currentChapters
    }

    /**
     * Get the index of the current chapter
     *
     * @return the index of the current chapter
     */
    private fun getCurrentChapterIndex(): Int? {
        val chapters = getChapters()

        for (i in chapters.indices.reversed()) {
            if (chapters[i].startPosition < player.currentPosition) {
                return i
            }
        }

        return null
    }

    /**
     * Get the index of the next chapter
     *
     * @return the index of the next chapter
     */
    private fun getNextChapterIndex(): Int? {
        val chapters = getChapters()
        val currentChapterIndex = getCurrentChapterIndex() ?: return null

        return minOf(chapters.size - 1, currentChapterIndex + 1)
    }

    /**
     * Get the index of the previous chapter. Only use this for seeking as it will return the
     * current chapter when player position is more than 5 seconds past the start of the chapter
     *
     * @return the index of the previous chapter
     */
    private fun getPreviousChapterIndex(): Int? {
        val chapters = getChapters()
        val currentChapterIndex = getCurrentChapterIndex() ?: return null

        // Return current chapter when more than 5 seconds past chapter start
        if (player.currentPosition > chapters[currentChapterIndex].startPosition + 5000L) {
            return currentChapterIndex
        }

        return maxOf(0, currentChapterIndex - 1)
    }

    /** The chapter that is playing, for marking it in the chapter list. */
    fun currentChapterIndex(): Int? {
        val chapters = getChapters()
        if (chapters.isEmpty()) return null
        return chapters
            .indexOfLast { it.startPosition <= player.currentPosition }
            .takeIf { it >= 0 }
    }

    /** Jumps to a chapter picked from the chapter list. */
    fun seekToChapterIndex(chapterIndex: Int) {
        seekToChapter(chapterIndex)
    }

    fun isLastChapter(): Boolean =
        getChapters().let { chapters -> getCurrentChapterIndex() == chapters.size - 1 }

    /**
     * Seek to chapter
     *
     * @param [chapterIndex] the index of the chapter to seek to
     * @return the [PlayerChapter] which has been sought to
     */
    private fun seekToChapter(chapterIndex: Int): PlayerChapter? {
        return getChapters().getOrNull(chapterIndex)?.also { chapter ->
            player.seekTo(chapter.startPosition)
        }
    }

    /**
     * Seek to the next chapter
     *
     * @return the [PlayerChapter] which has been sought to
     */
    fun seekToNextChapter(): PlayerChapter? {
        return getNextChapterIndex()?.let { seekToChapter(it) }
    }

    /**
     * Seek to the previous chapter Will seek to start of current chapter if player position is more
     * than 5 seconds past start of chapter
     *
     * @return the [PlayerChapter] which has been sought to
     */
    fun seekToPreviousChapter(): PlayerChapter? {
        return getPreviousChapterIndex()?.let { seekToChapter(it) }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        eventsChannel.trySend(PlayerEvents.IsPlayingChanged(isPlaying))
        isPlayingNow = isPlaying
        TaNowPlaying.setPlaying(isPlaying)
        // Playing again, this player moves the video now: its saves are the newest again. Coming
        // back to the app has already gone to another player's newer place before this
        if (isPlaying) {
            savedElsewhere = null
            jellyfinPausedAt = null
        }
        if (isPlaying) resyncOnce()
        watchSync(isPlaying)
    }

    /**
     * Videos, streamed and downloaded alike, can start with sound and picture out of step, which a
     * seek puts right. With this turned on in settings, each video gets that seek once it has
     * played for a moment, to where it already is, whether it needs it or not. Waits until it's
     * actually playing, so a video that starts paused is still done. Off, as it is unless turned
     * on, a video is only resynced when the guard measures that it needs it.
     */
    private fun resyncOnce() {
        if (!resyncAfterStart) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        if (mediaId == resyncedMediaId || resyncJob?.isActive == true) return
        resync("a moment after starting") { resyncedMediaId = mediaId }
    }

    /**
     * Puts sound and picture back in step with a seek to where it already is, once it has played
     * for a moment: from now if it's playing, or from when it next is, such as after the stream has
     * loaded again. Also for when the picture comes back after playing in the background, and after
     * tunneling is turned on or off. [reason] says why, for the Playback info.
     */
    private fun resync(reason: String, onDone: () -> Unit = {}) {
        if (player !is ExoPlayer) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        resyncJob?.cancel()
        resyncJob = viewModelScope.launch {
            var waitedMs = 0L
            while (!player.isPlaying && waitedMs < RESYNC_WAIT_MS) {
                delay(RESYNC_POLL_MS)
                waitedMs += RESYNC_POLL_MS
            }
            delay(RESYNC_DELAY_MS)
            if (player.isPlaying && player.currentMediaItem?.mediaId == mediaId) {
                onDone()
                resyncNow(reason)
            }
        }
    }

    /**
     * Puts sound and picture back in step right now, with a seek that starts both afresh from
     * what's already loaded. It goes a millisecond back from where it is: a seek to the very
     * millisecond the player is at is one the player takes as done already and drops, which is what
     * became of most of these before.
     */
    private fun resyncNow(reason: String) {
        syncGuard.resynced(reason)
        player.seekTo((player.currentPosition - RESYNC_BACK_MS).coerceAtLeast(0L))
    }

    /**
     * Has the guard look at sound and picture twice a second while it plays, and resyncs when it
     * finds they've come apart and stayed apart, which is rare. Not while the picture is off, as in
     * the background, where there's nothing to measure and the phone can sleep in between instead.
     */
    private fun watchSync(isPlaying: Boolean) {
        syncWatchJob?.cancel()
        syncWatchJob = null
        val pictureOff =
            player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
        if (!isPlaying || !syncGuard.enabled || pictureOff) return
        syncWatchJob = viewModelScope.launch {
            while (true) {
                delay(SYNC_WATCH_MS)
                val reason = syncGuard.watch() ?: continue
                // Not on top of a resync that's already on its way
                if (resyncJob?.isActive != true) resyncNow(reason)
            }
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        super.onTracksChanged(tracks)
        // The same subtitles the subtitle picker lists
        val subtitles = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        _uiState.update {
            it.copy(
                hasSubtitles = subtitles.isNotEmpty(),
                subtitlesOn = subtitles.any { group -> group.isSelected },
            )
        }
    }
}

sealed interface PlayerEvents {
    data object NavigateBack : PlayerEvents

    /** The show's next episode goes on in the app's audio player, from its audio [postId]. */
    data class ContinueInAudio(val postId: Long) : PlayerEvents

    data class IsPlayingChanged(val isPlaying: Boolean) : PlayerEvents

    /** The sleep timer ran out and paused playback. */
    data object SleepTimerPaused : PlayerEvents

    /** Back in the app, the video went to [positionMs], where another device left it. */
    data class CaughtUp(val positionMs: Long) : PlayerEvents

    /** What was playing was finished on another device or player, so the player closes. */
    data object FinishedElsewhere : PlayerEvents
}

// How long the check for a place saved elsewhere may take when coming back, and how far that place
// has to be from this player's own to count as another device's
private const val CATCH_UP_TIMEOUT_MS = 4_000L
private const val CATCH_UP_TOLERANCE_MS = 10_000L

// How long the player waits in the background before dropping the picture
private const val BACKGROUND_AUDIO_ONLY_DELAY_MS = 10_000L

// How long a video plays before sound and picture are put back in step, and how long that waits
// for it to be playing, looking this often
private const val RESYNC_DELAY_MS = 1_000L
private const val RESYNC_WAIT_MS = 15_000L
private const val RESYNC_POLL_MS = 250L

// How far back from where it is a resync seeks, so the player doesn't take it as already there
private const val RESYNC_BACK_MS = 1L

// How much of what was just played stays loaded at most: as far as the back button goes
private const val BACK_BUFFER_MAX_MS = 5_000L

// How long before the end the next video is shown
private const val UP_NEXT_MS = 10_000L

// How long the end of a video waits for a video just added to the play queue to be looked up
private const val QUEUED_WAIT_MS = 5_000L

// How long the question after an episode with a Rolled waits for an answer
private const val AFTER_CHOICE_SECONDS = 8
// The sleep timer turns the sound down over this long before pausing, a little at a time
private const val SLEEP_FADE_MS = 15_000L
private const val SLEEP_FADE_STEP_MS = 200L
// Pixels, about twice the thumbnail's size on screen
private const val UP_NEXT_IMAGE_WIDTH = 320

// What happens at a SponsorBlock segment
private const val SPONSORBLOCK_OFF = "off"
private const val SPONSORBLOCK_AUTO = "auto"

// How often the position is saved in TubeArchivist while playing
private const val TA_PROGRESS_INTERVAL_MS = 15_000L

// How much of a video or audio counts as watched, as Jellyfin counts it
private const val WATCHED_PART = 0.9

/** The media ID the audio of a JRWI post plays under, as it isn't a Jellyfin item. */
fun jrwiAudioMediaId(postId: Long): UUID =
    UUID.nameUUIDFromBytes("jrwi-audio-$postId".toByteArray())
