package dev.jdtech.jellyfin.player.local.presentation

import android.app.Application
import android.net.Uri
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
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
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
import dev.jdtech.jellyfin.player.local.domain.NextOption
import dev.jdtech.jellyfin.player.local.domain.NextPick
import dev.jdtech.jellyfin.player.local.domain.PlaceSync
import dev.jdtech.jellyfin.player.local.domain.PlayedDownload
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.Playing
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.QueuedItem
import dev.jdtech.jellyfin.player.local.domain.SYNC_WATCH_MS
import dev.jdtech.jellyfin.player.local.domain.SkipAction
import dev.jdtech.jellyfin.player.local.domain.SkipRules
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import dev.jdtech.jellyfin.player.local.domain.TrickplaySheets
import dev.jdtech.jellyfin.player.local.domain.UpNext
import dev.jdtech.jellyfin.player.local.domain.WhereToNext
import dev.jdtech.jellyfin.player.local.domain.at
import dev.jdtech.jellyfin.player.local.domain.getTrackNames
import dev.jdtech.jellyfin.player.local.domain.offlineAwareMediaSources
import dev.jdtech.jellyfin.player.local.domain.skipLabel
import dev.jdtech.jellyfin.player.local.domain.sponsorBlockSegments
import dev.jdtech.jellyfin.player.local.domain.upNextSeconds
import dev.jdtech.jellyfin.playqueue.PlayQueue
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.PlayedRule
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    private val places: PlaceSync,
    private val lastPlayed: LastPlayed,
) : ViewModel(), Player.Listener {
    val player: Player

    /** Saves how far the video is. */
    private val progress: VideoProgress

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
        /** The sound tracks to pick from, and the one playing. */
        val audioTracks: TrackChoice = TrackChoice(),
        /** The same for captions, with none picked while they're off. */
        val captions: TrackChoice = TrackChoice(),
        /** How fast it plays. */
        val speed: Float = 1f,
        /** Whether only the sound of the current item is streamed. */
        val isAudioOnly: Boolean = false,
        /** Whether the next video plays on its own when this one ends. */
        val autoplay: Boolean = true,
        /** Whether the video starts over when it ends, for this player only. */
        val loopVideo: Boolean = false,
        /**
         * The video that plays next, shown while the current one is about to end. A JRWI episode
         * asks at its end instead ([whereToNext]).
         */
        val upNext: UpNext? = null,
        /** The sleep timer, when one is set. */
        val sleepTimer: SleepTimer? = null,
        /** The TubeArchivist playlist being played, when what plays is from one. */
        val playlist: PlayingPlaylist? = null,
        /** What waits in the play queue, before the rest of the playlist. */
        val queue: List<PlayQueueEntry> = emptyList(),
        /** The archive's look for a JRWI episode, archived or on YouTube, or the app's own. */
        val style: PlayerStyle = PlayerStyle.App,
        /**
         * The JRWI post whose transcript follows what plays, timed in its timeline: the episode's
         * video, or its audio while that plays here. Null without a transcript (v0.23).
         */
        val transcriptPostId: Long? = null,
        /** Whose comments go with what plays, as its page has them; null without such a page. */
        val commentSource: CommentSource? = null,
    )

    /** The [names] of the tracks of one kind, and which is picked, or null for none. */
    data class TrackChoice(val names: List<String> = emptyList(), val selected: Int? = null)

    /** The TubeArchivist playlist being played, for this time the player is open. */
    data class PlayingPlaylist(
        val id: String,
        val name: String,
        /** Its videos, in the order they play in. */
        val videos: List<TaVideo> = emptyList(),
        /** Which of them is playing, or null while a video of the play queue does. */
        val currentVideoId: String? = null,
        /** Whether it starts over after its last video, as on YouTube. */
        val loop: Boolean = false,
        /** Whether it plays in a random order. */
        val shuffle: Boolean = false,
    )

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

    /** The sleep timer, which [UiState.sleepTimer] follows. */
    val sleep =
        SleepTimerControl(viewModelScope, player = ::currentPlayer) {
            updatePlaybackProgress()
            eventsChannel.trySend(PlayerEvents.SleepTimerPaused)
        }

    private fun currentPlayer(): Player = player

    // Whether the next video plays when one ends: JRWI episodes have a setting of their own
    private val autoplay: Boolean
        get() = appPreferences.getValue(appPreferences.autoplayFor(jrwi = jrwiItem != null))

    private var catchUpJob: Job? = null

    // A TubeArchivist video that's the YouTube upload of a JRWI episode whose members-only video
    // is archived too: not linked, as the episode's progress stays with the archived video, but
    // watched through it the episode counts as watched, as playing either version does
    private var uploadOfItemId: Long? = null
    private var uploadMarkedFor: Long? = null
    private var upNextCancelledFor: String? = null

    /**
     * What plays after the current video once nothing waits in the play queue: the next of the
     * playlist or season it's from ([playlistManager]), or of its JRWI show. Kept as it is while a
     * queued video plays, as that comes in between.
     */
    private var sourceNext: PlayerItem? = null

    /** What follows the JRWI episode playing, whose show then decides [sourceNext]. */
    private var jrwiFollowing: VideoFollowing? = null
    private var jrwiNextJob: Job? = null
    private val followingLookup = VideoFollowingLookup(showNext, jrwiProgress, playlistManager)

    /** The question at the end of a JRWI episode. */
    val whereToNext = WhereToNext(viewModelScope, showNext, video = true)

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

    // TubeArchivist: the video ID of the current item and its SponsorBlock segments. Also told to
    // the app's pages, which mark the video while it's open here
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

    // JRWI: the archiver's item of what's playing
    private var jrwiItem: JrwiItem? = null
        set(value) {
            field = value
            _uiState.update {
                it.copy(
                    style = value?.let { item -> PlayerStyle.Jrwi(item.show) } ?: PlayerStyle.App,
                    transcriptPostId = value?.transcriptPost(audio = false),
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
                    CommentSource.Jrwi.of(jrwi, audio = false)
                else -> videoId?.let { CommentSource.TubeArchivist(it) }
            }
        _uiState.update { it.copy(commentSource = source) }
    }

    private val skipRules = SkipRules(appPreferences)

    /** Whether the player needs to check for skippable segments while playing. */
    val checksSegments: Boolean
        get() = skipRules.usesMediaSegments || (taApi.isConfigured && skipRules.usesSponsorBlock)

    /** How long the button that skips a segment stays once the controls are gone. */
    val skipButtonSeconds: Long =
        appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonDuration)

    var isInPictureInPictureMode: Boolean = false

    init {
        viewModelScope.launch { playedDownloads.deleted.collect { onDownloadDeleted(it) } }
        // Who writes progress, asked afresh as the player opens (phase 3)
        viewModelScope.launch { progressSync.appWrites(fresh = true) }
        viewModelScope.launch { followAutoplay() }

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
        progress = VideoProgress(player, ::nowPlaying, places)
        // Once there's a player for them
        viewModelScope.launch {
            places.follow(
                current = { nowPlaying().takeIf { !player.isPlaying } },
                onFinished = ::closeFinishedElsewhere,
            )
        }
        viewModelScope.launch { playQueue.queue.collect { prepareQueued(it) } }
        viewModelScope.launch {
            sleep.timer.collect { timer ->
                _uiState.update {
                    it.copy(sleepTimer = timer, upNext = if (timer == null) it.upNext else null)
                }
                applyLoop()
            }
        }
    }

    fun initializePlayer(
        itemId: UUID,
        itemKind: String,
        startFromBeginning: Boolean,
        startPositionMs: Long? = null,
        taPlaylistId: String? = null,
        shufflePlaylist: Boolean = false,
    ) {
        player.addListener(this)
        startKind = itemKind.ifBlank { "Episode" }
        whereToNext.close()
        jrwiItem = null
        sourceNext = null
        jrwiFollowing = null
        queuedAfter = null
        startAt.clear()
        // The play queue's first video goes on waiting behind the new one
        setQueuedNext(queuedNext)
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
            }
            showPlaylist()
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
            val playlistId = playlist?.id.takeIf { queuedAfter == null }
            return ItemPage.TubeArchivist(it, playlistId, jrwi?.id)
        }
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        val item = items.firstOrNull { it.itemId.toString() == mediaId } ?: return null
        return ItemPage.Jellyfin(item.itemId, isEpisode = item.indexNumber != null)
    }

    /**
     * The page that tapping the title opens: [currentItemPage], or for a JRWI episode that plays
     * through TubeArchivist its JRWI page, unless that's turned off in the settings. It goes by the
     * same as the player's colors do ([UiState.style]).
     */
    fun titlePage(): ItemPage? {
        val page = currentItemPage()
        val jrwiItemId = (page as? ItemPage.TubeArchivist)?.jrwiItemId ?: return page
        return if (appPreferences.getValue(appPreferences.playerJrwiTitles)) {
            ItemPage.Jrwi(jrwiItemId)
        } else page
    }

    /** Looks up whether a Jellyfin video is a JRWI episode, whose audio shares its progress. */
    private suspend fun loadJrwiInfo(itemId: UUID) {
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
     * Looks up what follows [item], playing as [mediaId], and queues the JRWI show's next episode
     * in place of what Jellyfin would play next, when that goes on in this player: as its show's
     * page lists them, from where it was left. A TubeArchivist playlist's own order comes first,
     * and an episode from the play queue is followed by what the queue came in between of.
     */
    private fun queueJrwiNext(item: JrwiItem, mediaId: String) {
        if (playlist != null || playlistManager.currentTaVideoId != null) return
        if (queuedAfter != null) return
        jrwiNextJob?.cancel()
        jrwiNextJob = viewModelScope.launch {
            val following = followingLookup.of(whereToNext.following(item), mediaId)
            if (player.currentMediaItem?.mediaId != mediaId) return@launch
            jrwiFollowing = following
            val next = following.next as? NextEpisode.Here
            sourceNext = next?.playerItem
            next?.startMs?.let { startAt[next.playerItem.itemId.toString()] = it }
            applyNext()
        }
    }

    /**
     * What follows the JRWI episode [mediaId], or for one from the play queue the episode that was
     * played before the queue. Null when nothing does, or something waits in the play queue, which
     * comes first.
     */
    private fun followingOf(mediaId: String?): VideoFollowing? = jrwiFollowing?.takeIf {
        mediaId != null &&
            queuedNext == null &&
            it.mediaId == (queuedAfter ?: mediaId) &&
            (it.next != null || it.rolled != null)
    }

    /** Asks where to go next, now that the JRWI episode [following] is about has ended. */
    private fun askWhereToNext(following: VideoFollowing) =
        whereToNext.ask(
            rolled = following.rolled?.let(::optionOf),
            episode = following.next?.let(::optionOf),
            nextRolled = following.after?.nextRolled == true,
            otherVersion =
                when (following.otherVersion) {
                    is NextEpisode.Here -> JrwiNextVersion.VIDEO
                    is NextEpisode.InAudio -> JrwiNextVersion.AUDIO
                    null -> null
                },
            timed = autoplay,
            goOn = ::goOn,
        )

    private fun optionOf(next: NextEpisode): NextOption =
        NextOption(
            title = next.item.title,
            picture =
                when (next) {
                    is NextEpisode.Here -> upNextPicture(next.playerItem.itemId.toString())
                    is NextEpisode.InAudio ->
                        jrwiDownloads.thumbnailUri(next.item.id)
                            ?: jrwiApi.fileUrlWithToken(next.item.thumbnail)
                },
            watched = next.item.progress?.finished == true,
            inAudio = next is NextEpisode.InAudio,
        )

    /** Goes on to what was [pick]ed at the end of a JRWI episode. */
    fun goOn(pick: NextPick) {
        val following = followingOf(player.currentMediaItem?.mediaId) ?: return
        val next =
            when (pick) {
                NextPick.ROLLED -> following.rolled
                NextPick.EPISODE -> following.next
                NextPick.OTHER_VERSION -> following.otherVersion
            } ?: return
        whereToNext.close()
        if (pick == NextPick.ROLLED) following.after?.let(whereToNext::rolledPicked)
        when (next) {
            is NextEpisode.Here -> goOnTo(next.playerItem, next.startMs)
            is NextEpisode.InAudio ->
                eventsChannel.trySend(PlayerEvents.ContinueInAudio(next.postId))
        }
    }

    /** Neither: the player closes, as it does at the end without autoplay. */
    fun stopHere() {
        whereToNext.close()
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
            _uiState.update { it.copy(upNext = null) }
            whereToNext.close()
            leaveVideo()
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

    private fun releasePlayer() {
        val mediaId = player.currentMediaItem?.mediaId
        val position = player.currentPosition
        val duration = player.duration
        progress.close()
        // Before the JRWI episode is forgotten, which tells its download's colour. Finished on
        // another device counts as played, wherever it was left here
        if (finishedElsewhere) offerPlayedDownload(mediaId)
        else offerPlayedDownload(mediaId, position, duration)
        // Closed with most of it watched: nothing left to carry on with from the media controls
        if (duration > 0 && position >= duration * WATCHED_PART) {
            uploadOfItemId?.let { markUploadWatched(it) }
            mediaId?.toUuid()?.let { lastPlayed.finished(itemId = it) }
        }
        taVideoId = null
        jrwiItem = null

        clearTrickplay()
        playWhenReady = false
        playbackPosition = 0L
        currentMediaItemIndex = 0
        player.removeListener(this)
        player.release()
    }

    /** What plays, as the servers that keep its place know it; null while there's nothing. */
    private fun nowPlaying(): Playing? {
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        return Playing(
            key = mediaId,
            itemId = mediaId.toUuid() ?: return null,
            videoId = taVideoIdFor(mediaId),
            episode = jrwiItem,
            known = jrwiItem != null || taVideoItemId == mediaId,
        )
    }

    /** Saves how far the video is; asked every few seconds, and as the player is left. */
    fun updatePlaybackProgress() {
        viewModelScope.launch(Dispatchers.Main) {
            savedStateHandle["position"] = player.currentPosition
            progress.save()
        }
    }

    // Set once what's playing was finished on another device, until the player is closed
    private var finishedElsewhere = false

    /**
     * Closes the player when what it holds was finished elsewhere, unless it's playing here, as
     * whoever is watching is then watching on this phone.
     */
    private fun closeFinishedElsewhere() {
        if (finishedElsewhere || player.isPlaying) return
        finishedElsewhere = true
        eventsChannel.trySend(PlayerEvents.FinishedElsewhere)
    }

    /** Looks the item up in TubeArchivist, for its SponsorBlock segments and saving progress. */
    private suspend fun loadTubeArchivistInfo(itemId: UUID) {
        taVideoId = null
        taVideoItemId = null
        taSegments = emptyList()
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
            if (skipRules.usesSponsorBlock && saved != null) {
                taSegments = saved.video.sponsorBlockSegments()
            }
        }

        try {
            val videoId = savedVideoId ?: taJellyfinLookup.videoIdForItem(itemId) ?: return
            if (!isCurrent()) return
            taVideoItemId = itemId.toString()
            taVideoId = videoId
            // Opened from its page while it waited in the play queue
            playQueue.started(videoId = videoId)
            // Apart from the segments, so a slow archiver doesn't hold them up
            viewModelScope.launch { loadJrwiYoutubeInfo(itemId, videoId) }
            if (!skipRules.usesSponsorBlock) return
            val segments = taApi.getVideo(videoId).sponsorBlockSegments()
            if (isCurrent()) taSegments = segments
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load TubeArchivist info")
        }
    }

    /** Skips the segment playing now, or shows the button for it, as the settings say. */
    fun updateCurrentSegment() {
        viewModelScope.launch(Dispatchers.Main) {
            val segment = (currentMediaItemSegments + taSegments).at(player.currentPosition)
            val action =
                if (segment == null) SkipAction.NOTHING
                else skipRules.actionAt(segment, inPip = isInPictureInPictureMode)
            if (segment != null && action == SkipAction.SKIP) {
                skipSegment(segment)
                return@launch
            }
            val offered = segment.takeIf { action == SkipAction.OFFER }
            _uiState.update {
                it.copy(
                    currentSegment = offered,
                    currentSkipButtonStringRes =
                        offered?.let(::skipButtonLabel) ?: it.currentSkipButtonStringRes,
                )
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        Timber.d("Playing MediaItem: ${mediaItem?.mediaId}")
        // A looping video starting over: the same video, with nothing to look up again
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        readPlayedRule()
        uploadOfItemId = null
        // Another video: nothing of the last one may be saved to it or applied to it before its own
        // is looked up
        if (mediaItem?.mediaId != startedMediaId) jrwiItem = null
        if (mediaItem?.mediaId != taVideoItemId) {
            taVideoId = null
            taVideoItemId = null
            taSegments = emptyList()
        }
        // Another video: the question after the last one goes
        whereToNext.close()
        progress.start()
        mediaItem?.mediaId?.let { mediaId ->
            val item = items.firstOrNull { it.itemId.toString() == mediaId }
            places.start(mediaId, item?.itemId, watched = item?.played == true)
        }
        // A video of the play queue, or a JRWI show's next episode, carries on from where it was
        // left
        startAt.remove(mediaItem?.mediaId)?.let { player.seekTo(it) }
        noteSource(mediaItem?.mediaId, reason)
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

                        launch { loadJrwiInfo(item.itemId) }

                        repository.postPlaybackStart(item.itemId)

                        if (skipRules.usesMediaSegments) {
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
                if (jrwiFollowing?.mediaId != mediaId) sourceNext = null
            }
        }
        if (queued != null) queuedNext = null
        queuedKind =
            when {
                queuedAfter == null -> null
                queued != null -> queued.kind.serialName
                else -> queuedKind
            }
        mediaId?.toUuid()?.let { playQueue.started(itemId = it, videoId = queued?.entry?.videoId) }
    }

    /** Puts the videos before and after [item] around it, once it has started. */
    private suspend fun prepareAround(item: PlayerItem) {
        // One from the play queue has no place of its own in the playlist or season
        if (queuedAfter == null) {
            val mediaId = item.itemId.toString()
            val known = playlistManager.moveTo(item.itemId)
            showPlaylist()
            rememberPlaylistPosition()
            if (known) {
                val previous = playlistManager.getPreviousPlayerItem(items)
                val next = playlistManager.getNextPlayerItem(items)
                if (player.currentMediaItem?.mediaId != mediaId) return
                setPreceding(previous)
                // A JRWI show's next episode comes first, when it was found before this came in
                if (jrwiFollowing?.mediaId != mediaId) sourceNext = next
            }
        } else {
            showPlaylist()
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
            val mediaId = player.currentMediaItem?.mediaId
            uploadOfItemId?.let { markUploadWatched(it) }
            mediaId?.toUuid()?.let { lastPlayed.finished(itemId = it) }
            val saving = viewModelScope.launch { progress.end() }
            viewModelScope.launch {
                // Before the next one starts, though servers that are slow don't hold it up
                withTimeoutOrNull(END_SAVE_WAIT_MS) { saving.join() }
                offerPlayedDownload(mediaId)
                // A video just added to the play queue may still be looked up
                if (queuedNext == null) withTimeoutOrNull(QUEUED_WAIT_MS) { queuedJob?.join() }
                // Something else was picked meanwhile, or it plays again from earlier on
                if (player.currentMediaItem?.mediaId != mediaId || player.isPlaying) return@launch
                val cancelled = upNextCancelledFor == mediaId
                // The sleep timer was set to stop here
                val stops = sleep.stopsAtEnd
                val startOver = loopsAfter(mediaId)
                if (stops) sleep.cancel()
                _uiState.update { it.copy(upNext = null) }
                val following = followingOf(mediaId)
                if (!cancelled && !stops && following != null) {
                    // A JRWI episode asks where to next: its Rolled, the next episode, or that
                    // in its other version; with autoplay off too, only without the seconds
                    // running out
                    askWhereToNext(following)
                } else if (
                    // What was put in the play queue plays with autoplay off too
                    (autoplay || queuedNext != null) &&
                        !cancelled &&
                        !stops &&
                        player.hasNextMediaItem()
                ) {
                    player.seekToNextMediaItem()
                    player.play()
                } else if (startOver) {
                    restartTaPlaylist()
                } else {
                    // The playlist carries on from the next video next time
                    playlist?.let { playing ->
                        val next = playlistManager.nextTaVideoId
                        if (next != null) {
                            taPlaylistSessions.update(playing.id, playing.name, next)
                        } else {
                            taPlaylistSessions.remove(playing.id)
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
        playlist?.loop == true &&
            autoplay &&
            playlistManager.firstTaTitle != null &&
            !player.hasNextMediaItem() &&
            mediaId != upNextCancelledFor &&
            !sleep.stopsAtEnd

    /** Turns starting the playlist over after its last video on or off. */
    fun setLoopPlaylist(enabled: Boolean) {
        _uiState.update { it.copy(playlist = it.playlist?.copy(loop = enabled)) }
        updateUpNext()
    }

    /**
     * Plays the playlist's videos in a random order from the one playing on, or in its own order
     * again.
     */
    fun setShufflePlaylist(enabled: Boolean) {
        playlistManager.shuffled = enabled
        showPlaylist()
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
        leaveVideo()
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
        playlistVideosJob?.cancel()
        playlistVideos = emptyMap()
        _uiState.update { it.copy(playlist = null) }
        val loaded =
            try {
                playlistId?.let { taPlaylists.playable(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load playlist $playlistId, playing the video alone")
                null
            }
        playlistManager.setTubeArchivistPlaylist(loaded)
        if (playlistId == null || loaded == null) return
        _uiState.update {
            it.copy(playlist = PlayingPlaylist(id = playlistId, name = loaded.playlist.name))
        }
        refreshPlaylistVideos()
    }

    /** The TubeArchivist playlist being played, if the video was started from one. */
    private val playlist: PlayingPlaylist?
        get() = _uiState.value.playlist

    // The playlist's videos as loaded, by their YouTube IDs. The order they play in, and which one
    // plays, are the playlist manager's
    private var playlistVideos: Map<String, TaVideo> = emptyMap()
    private var playlistVideosJob: Job? = null

    /**
     * Loads the playlist's videos again, with how far each was watched, as the playlist opens: what
     * the phone knows of them first, until TubeArchivist answers with them in full.
     */
    fun refreshPlaylistVideos() {
        val playlistId = playlist?.id ?: return
        playlistVideosJob?.cancel()
        playlistVideosJob = viewModelScope.launch {
            try {
                val first = playlistVideos.isEmpty()
                taPlaylists.content(playlistId, keptFirst = first).collect { content ->
                    playlistVideos = content.videos.associateBy { it.youtubeId }
                    showPlaylist()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the videos of playlist $playlistId")
            }
        }
    }

    /** Shows the playlist as the playlist manager plays it: its order, and where it is. */
    private fun showPlaylist() {
        _uiState.update {
            it.copy(
                playlist =
                    it.playlist?.copy(
                        videos = playlistManager.taVideoIds.mapNotNull(playlistVideos::get),
                        currentVideoId =
                            playlistManager.currentTaVideoId.takeIf { queuedAfter == null },
                        shuffle = playlistManager.shuffled,
                    )
            )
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
        val playing = playlist ?: return
        val videoId = playlistManager.currentTaVideoId ?: return
        taPlaylistSessions.update(playing.id, playing.name, videoId)
    }

    /**
     * Back from the background: when another device saved a newer place for the video since this
     * player last saved its own, goes there, and says so. Nothing changes while the video plays, as
     * this player is then the one saving. With [resume], playback starts again once that's settled,
     * as it was before the app was left; null leaves it as it is.
     */
    fun catchUpWithServer(resume: Boolean?) {
        catchUpJob?.cancel()
        val playing = nowPlaying()
        if (player.isPlaying || playing == null) {
            resume?.let { player.playWhenReady = it }
            return
        }
        catchUpJob = viewModelScope.launch {
            try {
                val left = places.lookElsewhere(playing, player.currentPosition) ?: return@launch
                if (player.isPlaying || player.currentMediaItem?.mediaId != playing.key) {
                    return@launch
                }
                if (left.finished) {
                    closeFinishedElsewhere()
                } else {
                    player.seekTo(left.positionMs)
                    eventsChannel.trySend(PlayerEvents.CaughtUp(left.positionMs))
                }
            } finally {
                // Closing as it was finished elsewhere: not started again on the way out
                if (!finishedElsewhere) resume?.let { player.playWhenReady = it }
            }
        }
    }

    /**
     * Turns starting the video over when it ends on or off, for whatever this player plays next
     * too, until it's closed. While it's on, nothing plays after it and there's no Up next card. It
     * starts over from its beginning without a gap, as ExoPlayer repeats it; a sleep timer set to
     * the end of the video comes first, so the video then stops there.
     */
    fun setLoopVideo(enabled: Boolean) {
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
        val loop = _uiState.value.loopVideo && !sleep.stopsAtEnd
        (player as? ExoPlayer)?.pauseAtEndOfMediaItems = !loop
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    /**
     * Turns playing the next video on its own on or off, for this and later videos: for JRWI
     * episodes while one plays, else for the rest.
     */
    fun setAutoplay(enabled: Boolean) {
        appPreferences.setValue(appPreferences.autoplayFor(jrwi = jrwiItem != null), enabled)
        if (enabled) upNextCancelledFor = null else _uiState.update { it.copy(upNext = null) }
    }

    /**
     * Shows whether autoplay is on, as the settings have it for what plays: JRWI episodes have a
     * setting of their own, and another device can change either.
     */
    private suspend fun followAutoplay() {
        combine(
                appPreferences.observe(appPreferences.playerAutoplay),
                appPreferences.observe(appPreferences.playerAutoplayJrwi),
                _uiState.map { it.style is PlayerStyle.Jrwi }.distinctUntilChanged(),
            ) { others, jrwi, isJrwi ->
                if (isJrwi) jrwi else others
            }
            .collect { on -> _uiState.update { it.copy(autoplay = on) } }
    }

    /**
     * Shows the next video during the last seconds of this one, when it's going to play on its own.
     */
    fun updateUpNext() {
        val mediaId = player.currentMediaItem?.mediaId
        val seconds = player.upNextSeconds()
        // A looping playlist's first video comes after its last
        val startOver = loopsAfter(mediaId)
        val upNext =
            if (
                seconds == null ||
                    (!autoplay && queuedNext == null) ||
                    _uiState.value.loopVideo ||
                    sleep.stopsAtEnd ||
                    mediaId == upNextCancelledFor ||
                    // A JRWI episode asks where to next at its end instead
                    followingOf(mediaId) != null
            ) {
                null
            } else if (player.hasNextMediaItem()) {
                val next = player.getMediaItemAt(player.nextMediaItemIndex)
                UpNext(
                    title = next.mediaMetadata.title?.toString().orEmpty(),
                    secondsLeft = seconds,
                    picture = upNextPicture(next.mediaId),
                )
            } else if (startOver) {
                UpNext(title = playlistManager.firstTaTitle.orEmpty(), secondsLeft = seconds)
            } else {
                null
            }
        if (upNext != _uiState.value.upNext) _uiState.update { it.copy(upNext = upNext) }
    }

    /**
     * Offers to delete the download of [mediaId] once it has played: at its end, or when it's left
     * where it counts as watched ([PlayedRule]).
     */
    private fun offerPlayedDownload(
        mediaId: String?,
        position: Long? = null,
        duration: Long? = null,
    ) {
        if (mediaId == null || mediaId == offeredDownloadFor) return
        val jrwi = jrwiItem != null
        if (position != null && !playedRules.watched(position, duration ?: 0L, jrwi)) return
        offeredDownloadFor = mediaId
        val itemId = mediaId.toUuid() ?: return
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
        val itemId = offer.jellyfinItemId?.toUuid() ?: return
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
    private var upNextPictureFor: Pair<String, String?>? = null

    /**
     * The next video's picture: the copy saved with its download, or else the one on the Jellyfin
     * server, which TubeArchivist's plugin sets to the video's thumbnail.
     */
    private fun upNextPicture(itemId: String): String? {
        upNextPictureFor?.let { (id, image) -> if (id == itemId) return image }
        val image =
            try {
                val saved = File(application.filesDir, "images/$itemId/primary")
                if (saved.exists()) {
                    Uri.fromFile(saved).toString()
                } else {
                    repository.getBaseUrl().trimEnd('/') +
                        "/items/$itemId/Images/Primary?fillWidth=$UP_NEXT_PICTURE_WIDTH&quality=90"
                }
            } catch (e: Exception) {
                Timber.w(e, "No picture for the next video")
                null
            }
        upNextPictureFor = itemId to image
        return image
    }

    /** Something else is about to start: saves where this one was left. */
    private fun leaveVideo() {
        offerPlayedDownload(
            player.currentMediaItem?.mediaId,
            player.currentPosition,
            player.duration,
        )
        viewModelScope.launch { progress.leave() }
    }

    /** Plays the next video right away, saving where this one was left first. */
    fun playNextNow() {
        _uiState.update { it.copy(upNext = null) }
        val mediaId = player.currentMediaItem?.mediaId
        val startOver = loopsAfter(mediaId)
        if (!player.hasNextMediaItem() && !startOver) return
        leaveVideo()
        if (startOver) {
            restartTaPlaylist()
        } else {
            player.seekToNextMediaItem()
            player.play()
        }
    }

    /** Lets this video end without the next one playing after it. */
    fun cancelUpNext() {
        upNextCancelledFor = player.currentMediaItem?.mediaId
        _uiState.update { it.copy(upNext = null) }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // Back to something earlier in it: the question comes again at its end
        if (reason == Player.DISCONTINUITY_REASON_SEEK) whereToNext.close()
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
                    playlist?.let { playing ->
                        if (playlistManager.nextTaVideoId == null) {
                            taPlaylistSessions.remove(playing.id)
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
        _uiState.update { it.copy(speed = speed) }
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

    private fun skipButtonLabel(segment: FindroidSegment): Int =
        if (shouldSkipToNextEpisode(segment)) R.string.player_controls_next_episode
        else segment.skipLabel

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
            places.playsOn()
            // Playing again rather than waiting at its end
            whereToNext.close()
            resyncOnce()
        }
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
        fun choice(type: @C.TrackType Int): TrackChoice {
            val groups = tracks.groups.filter { it.type == type && it.isSupported }
            return TrackChoice(
                names = groups.getTrackNames(),
                selected = groups.indexOfFirst { it.isSelected }.takeIf { it >= 0 },
            )
        }
        _uiState.update {
            it.copy(
                audioTracks = choice(C.TRACK_TYPE_AUDIO),
                captions = choice(C.TRACK_TYPE_TEXT),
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

// How long the end of a video waits for its last saves before going on
private const val END_SAVE_WAIT_MS = 2_000L

// How long the end of a video waits for a video just added to the play queue to be looked up
private const val QUEUED_WAIT_MS = 5_000L

// Pixels, about twice the thumbnail's size on screen
private const val UP_NEXT_PICTURE_WIDTH = 320

// How much of a video or audio counts as watched, as Jellyfin counts it
private const val WATCHED_PART = 0.9

private fun String.toUuid(): UUID? = runCatching { UUID.fromString(this) }.getOrNull()
