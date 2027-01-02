package dev.jdtech.jellyfin.player.local.presentation

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.CatchUp
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.EndScreen
import dev.jdtech.jellyfin.player.local.domain.EndScreens
import dev.jdtech.jellyfin.player.local.domain.LastPlayed
import dev.jdtech.jellyfin.player.local.domain.NextOption
import dev.jdtech.jellyfin.player.local.domain.NextPick
import dev.jdtech.jellyfin.player.local.domain.Place
import dev.jdtech.jellyfin.player.local.domain.PlaceSync
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloadOffer
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.Playing
import dev.jdtech.jellyfin.player.local.domain.PlayingDownload
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.QueuedItem
import dev.jdtech.jellyfin.player.local.domain.SegmentLoader
import dev.jdtech.jellyfin.player.local.domain.SegmentMarker
import dev.jdtech.jellyfin.player.local.domain.SegmentSkipper
import dev.jdtech.jellyfin.player.local.domain.SleepQuiet
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepSettings
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import dev.jdtech.jellyfin.player.local.domain.StillWatching
import dev.jdtech.jellyfin.player.local.domain.UpNext
import dev.jdtech.jellyfin.player.local.domain.WayBack
import dev.jdtech.jellyfin.player.local.domain.WhereToNext
import dev.jdtech.jellyfin.player.local.domain.isAtEnd
import dev.jdtech.jellyfin.player.local.domain.upNextSeconds
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.PlayedRule
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannelNext
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaMarkedSegments
import dev.jdtech.jellyfin.tubearchivist.TaNextVideo
import dev.jdtech.jellyfin.tubearchivist.TaNowPlaying
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    private val segmentLoader: SegmentLoader,
    private val markedSegments: TaMarkedSegments,
    private val lastPlayed: LastPlayed,
    taChannelNext: TaChannelNext,
    sleepQuiet: SleepQuiet,
) : ViewModel(), Player.Listener {
    /** What decodes the video, with its picture and sound in step. */
    val engine = VideoEngine(application, viewModelScope, appPreferences)
    val player: Player = engine.player

    val chapters = PlayerChapters(player) { uiState.value.currentChapters }
    val tracks = PlayerTracks(player)

    /** Saves how far the video is. */
    private val progress = VideoProgress(player, ::nowPlaying, places)

    /** Asks whether to delete what played, once for each video in a row. */
    private val playedOffer =
        PlayedDownloadOffer(viewModelScope, playedDownloads) {
            PlayedRule.read(progressSync, jrwiApi)
        }

    private val _uiState =
        MutableStateFlow(
            PlayerUiState(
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

    // Each is kept until the screen answers to it
    private val eventsChannel = Channel<PlayerEvents>(Channel.UNLIMITED)
    val events = eventsChannel.receiveAsFlow()

    /** The videos in the player: the one playing, and those before and after it. */
    private val lineup =
        VideoLineup(
            scope = viewModelScope,
            player = player,
            playlistManager = playlistManager,
            toMediaItem = PlayerMediaItems(application, repository, appPreferences)::of,
            onNextChanged = ::updateUpNext,
        )

    /** The TubeArchivist playlist it plays from, which [PlayerUiState.playlist] follows. */
    private val playlist =
        VideoPlaylist(viewModelScope, playlistManager, taPlaylists, taPlaylistSessions)

    private val segments =
        SegmentSkipper(appPreferences, asleep = { sleep.timer.value != null }) { player }

    /** Which video plays, as TubeArchivist and the JRWI archive know it. */
    private val lookup =
        VideoLookup(
            scope = viewModelScope,
            taApi = taApi,
            taJellyfinLookup = taJellyfinLookup,
            taOfflineStore = taOfflineStore,
            jrwiApi = jrwiApi,
            jrwiProgress = jrwiProgress,
            jrwiDownloads = jrwiDownloads,
            segments = segments,
            segmentLoader = segmentLoader,
            onLookedUp = ::onLookedUp,
            onMarked = { marked ->
                segments.marked = marked
                _uiState.update { it.copy(marked = marked) }
            },
            onEpisode = ::lookUpFollowing,
        )
    private val video: VideoIdentity
        get() = lookup.video.value

    /** Marks more parts of the video to skip, which [PlayerUiState.marking] follows. */
    val marker = SegmentMarker(viewModelScope, MarkerHost())

    private inner class MarkerHost : SegmentMarker.Host {
        override val positionMs: Long
            get() = player.currentPosition

        override val durationMs: Long?
            get() = player.duration.takeIf { it > 0 }

        override val plays: Boolean
            get() = player.playWhenReady

        override val marked: List<CoordinatorSegment>
            get() = segments.marked

        override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

        override fun play() = if (player.isAtEnd()) endHere() else player.play()

        override fun pause() = player.pause()

        override fun keepUp(held: Boolean) {
            (player as? ExoPlayer)?.isScrubbingModeEnabled = held
        }

        override fun save(segment: CoordinatorSegment) {
            video.videoId?.let { markedSegments.save(it, segment) }
        }

        override fun delete(segmentId: String) {
            video.videoId?.let { markedSegments.delete(it, segmentId) }
        }
    }

    private val scrubPictures =
        ScrubPictures(viewModelScope, repository) { pictures ->
            _uiState.update { it.copy(currentTrickplay = pictures) }
        }

    private val sleepSettings = SleepSettings(appPreferences)

    /** The sleep timer, which [PlayerUiState.sleepTimer] follows. */
    val sleep =
        SleepTimerControl(
            scope = viewModelScope,
            player = ::currentPlayer,
            fadeMs = { sleepSettings.fadeMs },
            pausedByHand = ::pausedByHand,
            onPaused = ::stoppedAsleep,
        )

    private fun currentPlayer(): Player = player

    /** The way back from a time tapped in the comments, or from going back after sleep. */
    val wayBack =
        WayBack(viewModelScope, { player.currentPosition }, ::playFrom) { player.isPlaying }

    /** Goes back in what played, for who fell asleep to it. */
    val rewind: SleepRewind<*> =
        SleepRewind(viewModelScope, sleepSettings, sleep, places, wayBack, RewindHost())

    private fun pausedByHand(): Boolean = rewind.pausedByHand

    /** The sleep timer stopped the video. */
    private fun stoppedAsleep() {
        val minutes = rewind.minutes
        if (minutes > 0) rewind.back(playOn = false) else updatePlaybackProgress()
        eventsChannel.trySend(PlayerEvents.SleepTimerPaused(minutes))
    }

    /** A video that played, to go back into. */
    private class PlayedVideo(
        val item: PlayerItem,
        val queued: QueuedItem?,
        /** The JRWI episode it's the YouTube upload of. */
        val uploadOf: Long?,
    )

    private inner class RewindHost : SleepRewind.Host<PlayedVideo> {
        override val player: Player
            get() = this@PlayerViewModel.player

        override fun current(): PlayedVideo? {
            val item = lineup.current ?: return null
            val uploadOf = video.takeIf { it.mediaId == item.itemId.toString() }?.uploadOf
            return PlayedVideo(item, lineup.queuedPlaying, uploadOf)
        }

        override fun nowPlaying(): Playing? = this@PlayerViewModel.nowPlaying()

        override fun savePlace() {
            // Also where it had ended, after which nothing more was to be saved
            progress.start()
            updatePlaybackProgress()
        }

        override suspend fun play(
            what: PlayedVideo,
            positionMs: Long,
            playing: Boolean,
            later: List<PlayedVideo>,
        ) {
            closeQuestions()
            _uiState.update { it.copy(upNext = null) }
            val next = later.lastOrNull()?.takeIf { it.queued == null }?.item
            lineup.goBackTo(what.item, what.queued, positionMs, playing, next)
            // Those of the play queue wait in it again, in the order they played in
            later.forEach { played -> played.queued?.let { playQueue.playNext(listOf(it.entry)) } }
        }

        override fun wentBack(what: PlayedVideo, playing: Playing?, place: Place) {
            val jrwi = playing?.episode != null || what.uploadOf != null
            if (playedOffer.watched(place.positionMs, place.durationMs ?: 0L, jrwi)) return
            val itemId = what.item.itemId
            playedOffer.takeBack(itemId.toString(), what.item.asDownload())
            if (lineup.current?.itemId == itemId) rememberLastPlayed(video)
            what.uploadOf?.let { if (uploadsMarked.remove(it)) markUpload(it, watched = false) }
        }

        override fun finished(what: PlayedVideo, playing: Playing?) {
            what.queued?.let { playQueue.remove(it.entry.key) }
            what.uploadOf?.let { if (uploadsMarked.add(it)) markUpload(it, watched = true) }
            if (what.item.isLocal) playedOffer.ask(what.item.asDownload(), playing?.episode?.id)
        }
    }

    /** Plays on from [positionMs], as a tap on a line of the transcript does. */
    fun playFrom(positionMs: Long) {
        player.seekTo(positionMs)
        player.play()
    }

    // Whether the next video plays when one ends: JRWI episodes have a setting of their own
    private val autoplay: Boolean
        get() = appPreferences.getValue(appPreferences.autoplayFor(jrwi = video.episode != null))

    private val catchUp =
        CatchUp(
            scope = viewModelScope,
            places = places,
            player = ::currentPlayer,
            nowPlaying = ::nowPlaying,
            onFinished = ::closeFinishedElsewhere,
            onMoved = { eventsChannel.trySend(PlayerEvents.CaughtUp(it)) },
        )
    private var upNextCancelledFor: String? = null

    /** What follows the JRWI episode playing, which its show decides. */
    private var jrwiFollowing: VideoFollowing? = null
    private var jrwiNextJob: Job? = null
    private val followingLookup = VideoFollowingLookup(showNext, jrwiProgress, playlistManager)

    /** The question at the end of a JRWI episode. */
    val whereToNext = WhereToNext(viewModelScope, showNext, video = true, unasked = ::nobodyIsAsked)

    /** What shows once a video is over: more of its channel, or whether anybody is watching. */
    val endScreens = EndScreens(viewModelScope)

    private val stillWatching = StillWatching()

    /** More of a TubeArchivist video's channel, which follows it. */
    private val channel =
        ChannelFollowing(viewModelScope, taChannelNext, playlistManager) { mediaId, first ->
            lineup.setShowNext(mediaId, first, first?.playbackPosition?.takeIf { it > 0 })
        }

    /** The video of [channel] that's being loaded to go on to. */
    private var picking: Job? = null

    // Whether the player went on to this video as more of the channel of the one before it
    private var fromChannel = false

    // Whether more of the channel was put away at the end, where play starts the video over
    private var putAway = false

    /** Whether the player is on screen, if only as a small window. */
    var isShown = false

    private val isFullScreen: Boolean
        get() = isShown && !isInPictureInPictureMode

    /** Whether questions wait, as whoever set the sleep timer may be asleep. */
    private fun nobodyIsAsked(): Boolean = sleep.timer.value != null && sleepSettings.noQuestions

    /** Somebody is there: a touch, a key, or a press in the phone's media controls. */
    fun touched() = stillWatching.touched()

    // Switching to sound only while the player is in the background
    private var backgroundAudioOnlyJob: Job? = null
    private var qualityBeforeBackground: StreamQuality? = null

    private val _pictureReturns = MutableStateFlow(false)

    /** Whether the player is back on screen and the picture it dropped meanwhile is loading. */
    val pictureReturns = _pictureReturns.asStateFlow()

    var playWhenReady = true
    private var playbackPosition: Long = savedStateHandle["position"] ?: 0

    /** The kind of item the player was opened with, a Jellyfin `BaseItemKind` name. */
    private var startKind = "Episode"

    /** Whether [initializePlayer] has run in this view model, which then starts other videos. */
    private var started = false

    private var isPlayingNow = false

    // Whether what follows the end of the video was seen to, until it plays again. ExoPlayer tells
    // the end of the last video in the player twice: as its end, and as that of all it has
    private val endSeenTo = MutableStateFlow(false)

    /** Whether the video is over, though the player may still be loading the last of it. */
    val isOver: StateFlow<Boolean> = endSeenTo.asStateFlow()

    /** Whether the player needs to check for skippable segments while playing. */
    val checksSegments: Boolean
        get() =
            segments.rules.usesMediaSegments ||
                (taApi.isConfigured && segments.rules.usesSponsorBlock)

    /** How long the button that skips a segment stays once the controls are gone. */
    val skipButtonSeconds: Long =
        appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonDuration)

    var isInPictureInPictureMode: Boolean = false

    init {
        viewModelScope.launch {
            playedDownloads.deleted.collect { offer ->
                offer.jellyfinItemId?.toUuid()?.let { launch { lineup.downloadDeleted(it) } }
            }
        }
        viewModelScope.launch { sleepQuiet.follow(sleep) }
        segments.edited = marker::editedId
        viewModelScope.launch {
            marker.marking.collect { marking ->
                _uiState.update { it.copy(marking = marking?.step) }
            }
        }
        viewModelScope.launch {
            combine(lookup.video, markedSegments.canMark) { video, can ->
                    can && video.videoId != null && segments.rules.usesSponsorBlock
                }
                .collect { can -> _uiState.update { it.copy(canMark = can) } }
        }
        // Who writes progress, asked afresh as the player opens (phase 3)
        viewModelScope.launch { progressSync.appWrites(fresh = true) }
        viewModelScope.launch { followAutoplay() }
        viewModelScope.launch {
            places.follow(
                current = { nowPlaying().takeIf { !player.isPlaying } },
                onFinished = ::closeFinishedElsewhere,
            )
        }
        viewModelScope.launch {
            playQueue.queue.collect { queue ->
                _uiState.update { it.copy(queue = queue.entries) }
                lineup.followQueue(queue)
            }
        }
        viewModelScope.launch { lookup.video.collect(::show) }
        viewModelScope.launch {
            playlist.playing.collect { playing -> _uiState.update { it.copy(playlist = playing) } }
        }
        viewModelScope.launch {
            sleep.timer.collect { timer ->
                _uiState.update {
                    it.copy(sleepTimer = timer, upNext = if (timer == null) it.upNext else null)
                }
                applyLoop()
            }
        }
    }

    /**
     * Plays the video [itemId]: from [startPositionMs] when given, or else where it was left. With
     * [leftAtMs] above 0 that's a moment that was picked, and the way back to there is offered.
     */
    fun initializePlayer(
        itemId: UUID,
        itemKind: String,
        startFromBeginning: Boolean,
        startPositionMs: Long? = null,
        leftAtMs: Long = 0L,
        taPlaylistId: String? = null,
    ) {
        // First, as this one can start something else at the end of a video
        player.addListener(rewind)
        player.addListener(this)
        startKind = itemKind.ifBlank { "Episode" }
        stillWatching.touched()
        closeQuestions()
        channel.clear()
        jrwiFollowing = null
        lineup.clear()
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
            playlist.load(taPlaylistId)

            val startItem =
                try {
                    playlistManager.getInitialItem(
                        itemId = itemId,
                        itemKind = BaseItemKind.fromName(itemKind),
                        mediaSourceIndex = null,
                        startFromBeginning = startFromBeginning,
                    )
                } catch (e: CancellationException) {
                    // The player closed meanwhile
                    throw e
                } catch (e: Exception) {
                    Timber.e(e)
                    Toast.makeText(application, e.localizedMessage, Toast.LENGTH_LONG).show()
                    null
                }

            if (startItem == null) {
                Timber.e("No start item, stopping player initialization")
                return@launch
            }

            playlist.show()
            lineup.play(startItem, playbackPosition.takeIf { it > 0 } ?: startItem.playbackPosition)
            // Once it's in, as a video that starts turns down what was offered in the last one
            if (leftAtMs > 0) wayBack.offer(leftAtMs) { playFrom(leftAtMs) }
        }
    }

    /**
     * The page of what's playing: its JRWI post, its TubeArchivist video, or else its Jellyfin
     * episode or movie.
     */
    fun currentItemPage(): ItemPage? {
        // A JRWI video that's only on YouTube plays as a TubeArchivist video, so that page it is
        val jrwi = video.episode
        val videoId = video.videoId
        if (jrwi != null && videoId == null) return ItemPage.Jrwi(jrwi.id)
        videoId?.let {
            // One from the play queue isn't in the playlist it came in between of
            val playlistId = playlist.playing.value?.id.takeIf { !lineup.playsQueued }
            return ItemPage.TubeArchivist(it, playlistId, jrwi?.id)
        }
        val item = lineup.current ?: return null
        return ItemPage.Jellyfin(item.itemId, isEpisode = item.indexNumber != null)
    }

    /**
     * The page that tapping the title opens: [currentItemPage], or for a JRWI episode that plays
     * through TubeArchivist its JRWI page, unless that's turned off in the settings. It goes by the
     * same as the player's colors do ([PlayerUiState.style]).
     */
    fun titlePage(): ItemPage? {
        val page = currentItemPage()
        val jrwiItemId = (page as? ItemPage.TubeArchivist)?.jrwiItemId ?: return page
        return if (appPreferences.getValue(appPreferences.playerJrwiTitles)) {
            ItemPage.Jrwi(jrwiItemId)
        } else page
    }

    /**
     * Shows [video] in the look of what it is, with its transcript and comments: those of the page
     * that its title opens ([titlePage]). The app's pages mark it while it's open here.
     */
    private fun show(video: VideoIdentity) {
        TaNowPlaying.set(video.videoId, isPlayingNow)
        val episode = video.episode
        val withJrwiPage =
            video.videoId == null || appPreferences.getValue(appPreferences.playerJrwiTitles)
        _uiState.update {
            it.copy(
                style = episode?.let { PlayerStyle.Jrwi(episode.show) } ?: PlayerStyle.App,
                transcriptPostId = video.transcriptPostId,
                commentSource =
                    if (episode != null && withJrwiPage) {
                        CommentSource.Jrwi.of(episode, audio = false)
                    } else video.videoId?.let(CommentSource::TubeArchivist),
            )
        }
    }

    private fun onLookedUp(video: VideoIdentity) {
        // Opened from its page while it waited in the play queue
        video.videoId?.let { playQueue.started(videoId = it) }
        rememberLastPlayed(video)
        lookUpMore(video)
    }

    /**
     * Has more of its channel follow [video], when it's one of TubeArchivist's: unless it's from a
     * playlist, was started with its whole season, or is a JRWI episode, whose show decides. One
     * from the play queue is followed by what the queue came in between of. With that turned off in
     * the settings, what Jellyfin has next stays.
     */
    private fun lookUpMore(video: VideoIdentity) {
        val mediaId = video.mediaId ?: return
        val videoId = video.videoId ?: return
        channel.played(videoId)
        if (!appPreferences.getValue(appPreferences.playerMoreOfChannel)) return
        if (playlist.playing.value != null || playlistManager.currentTaVideoId != null) return
        if (startKind != BaseItemKind.EPISODE.serialName) return
        if (!lineup.playsQueued && video.episode == null) channel.start(mediaId, videoId)
    }

    /**
     * Looks up what follows [item], playing as [mediaId], and queues the JRWI show's next episode
     * in place of what Jellyfin would play next, when that goes on in this player: as its show's
     * page lists them, from where it was left. A TubeArchivist playlist's own order comes first,
     * and an episode from the play queue is followed by what the queue came in between of.
     */
    private fun lookUpFollowing(item: JrwiItem, mediaId: String) {
        if (playlist.playing.value != null || playlistManager.currentTaVideoId != null) return
        if (lineup.playsQueued) return
        channel.stop()
        jrwiNextJob?.cancel()
        jrwiNextJob = viewModelScope.launch {
            val following = followingLookup.of(whereToNext.following(item), mediaId)
            if (player.currentMediaItem?.mediaId != mediaId) return@launch
            jrwiFollowing = following
            val next = following.next as? NextEpisode.Here
            lineup.setShowNext(mediaId, next?.playerItem, next?.startMs)
        }
    }

    /**
     * What follows the JRWI episode [mediaId], or for one from the play queue the episode that was
     * played before the queue. Null when nothing does, or something waits in the play queue, which
     * comes first.
     */
    private fun followingOf(mediaId: String?): VideoFollowing? = jrwiFollowing?.takeIf {
        mediaId != null &&
            !lineup.queueWaits &&
            it.mediaId == lineup.sourceOf(mediaId) &&
            (it.next != null || it.rolled != null)
    }

    /**
     * More of the channel of the video [mediaId], or of the one the play queue came after, to offer
     * at the end. Null when something else follows.
     */
    private fun moreAfter(mediaId: String?): ChannelFollowing.Found? =
        if (mediaId == null || lineup.queueWaits) null else channel.of(lineup.sourceOf(mediaId))

    /**
     * Offers [more] of the channel. The first plays by itself after a few seconds with autoplay on,
     * or at once while nobody is asked.
     */
    private fun offerMore(more: ChannelFollowing.Found) {
        if (autoplay && nobodyIsAsked()) return lineup.goOn()
        endScreens.offer(more.channel, more.videos, timed = autoplay) {
            playMore(more.videos.first())
        }
    }

    /** Goes on to [next], one of the videos offered at the end, from where it was left. */
    fun playMore(next: TaNextVideo) {
        endScreens.stopTimer()
        picking?.cancel()
        if (lineup.next?.itemId == next.itemId) return goOnToMore { lineup.goOn() }
        // Not on to what Jellyfin would play next, while this one is looked up
        player.pause()
        picking = viewModelScope.launch {
            val item = channel.load(next)
            when {
                // Something else plays by now
                endScreens.shown.value !is EndScreen.MoreVideos -> Unit
                item == null -> showVideoMissing()
                else -> goOnToMore { lineup.goOnTo(item, item.playbackPosition.takeIf { it > 0 }) }
            }
        }
    }

    private fun goOnToMore(play: () -> Unit) {
        endScreens.close()
        play()
    }

    /** None of those: the video stays at its end, where play starts it over. */
    fun putMoreAway() {
        picking?.cancel()
        endScreens.close()
        putAway = true
    }

    private fun closeQuestions() {
        whereToNext.close()
        endScreens.close()
    }

    /**
     * Nothing plays by itself while the player is out of sight and stopped: what's offered waits.
     */
    fun stopTimers() {
        whereToNext.stopTimer()
        endScreens.stopTimer()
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
            is NextEpisode.Here -> lineup.goOnTo(next.playerItem, next.startMs)
            is NextEpisode.InAudio -> {
                player.pause()
                eventsChannel.trySend(PlayerEvents.ContinueInAudio(next.postId))
            }
        }
    }

    /** Neither: the player closes, as it does at the end without autoplay. */
    fun stopHere() {
        closeQuestions()
        eventsChannel.trySend(PlayerEvents.NavigateBack)
    }

    /** Plays one of the videos in the play queue now, leaving the others in it. */
    fun playQueued(key: String) {
        viewModelScope.launch {
            val queued = lineup.queued(key, playQueue.queue.value)
            if (queued == null) {
                showVideoMissing()
                return@launch
            }
            _uiState.update { it.copy(upNext = null) }
            closeQuestions()
            leaveVideo()
            lineup.goOnTo(queued)
        }
    }

    fun removeQueued(key: String) = playQueue.remove(key)

    fun reorderQueue(keys: List<String>) = playQueue.reorder(keys)

    fun clearQueue() = playQueue.clear()

    private fun showVideoMissing() {
        Toast.makeText(application, R.string.player_playlist_video_missing, Toast.LENGTH_LONG)
            .show()
    }

    private val uploadsMarked = mutableSetOf<Long>()

    /**
     * Played most of the way through a JRWI episode's YouTube upload, the episode is marked
     * watched: both versions on the archive, and its archived video. Once, and finished even when
     * the player closes meanwhile.
     */
    private fun markUploadWatched() {
        val itemId = video.uploadOf ?: return
        if (uploadsMarked.add(itemId)) markUpload(itemId, watched = true)
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun markUpload(itemId: Long, watched: Boolean) {
        GlobalScope.launch { jrwiProgress.setWatchedById(itemId, watched) }
    }

    private fun releasePlayer() {
        val mediaId = player.currentMediaItem?.mediaId
        val position = player.currentPosition
        val duration = player.duration
        progress.close()
        // Before the JRWI episode is forgotten, which tells its download's colour. Finished on
        // another device counts as played, wherever it was left here
        if (finishedElsewhere) offerPlayedDownload(mediaId)
        else offerDownloadLeftAt(mediaId, position, duration)
        // Closed where it counts as watched: nothing left to carry on with from the media controls.
        // A YouTube upload of a JRWI episode goes by the archive's rule, as the episode does
        val jrwi = video.episode != null || video.uploadOf != null
        if (playedOffer.watched(position, duration, jrwi)) {
            markUploadWatched()
            mediaId?.toUuid()?.let { lastPlayed.finished(itemId = it) }
        }
        TaNowPlaying.set(null, playing = false)
        scrubPictures.keepOnly(null)
        playWhenReady = false
        playbackPosition = 0L
        player.removeListener(this)
        player.release()
    }

    /** What plays, as the servers that keep its place know it; null while there's nothing. */
    private fun nowPlaying(): Playing? {
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        // Between two videos, the last one's isn't this one's
        val video = video.takeIf { it.mediaId == mediaId } ?: VideoIdentity(mediaId)
        return Playing(
            key = mediaId,
            itemId = mediaId.toUuid() ?: return null,
            videoId = video.videoId,
            episode = video.episode,
            known = video.known,
        )
    }

    /** Saves how far the video is; asked every few seconds, and as the player is left. */
    fun updatePlaybackProgress() {
        viewModelScope.launch(Dispatchers.Main) {
            // The video it's leaving to go back into one before is put back itself
            if (rewind.going) return@launch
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

    /**
     * Kept for carrying on with its sound from the phone's media controls once the app's closed.
     */
    private fun rememberLastPlayed(video: VideoIdentity) {
        val item = lineup.find(video.mediaId) ?: return
        lastPlayed.set(
            LastPlayed.Video(
                title = item.name,
                subtitle = item.subtitle,
                itemId = item.itemId,
                kind = lineup.queuedKind ?: startKind,
                videoId = video.videoId,
            )
        )
    }

    /** How long to wait before the next [updateCurrentSegment], in milliseconds. */
    fun nextSegmentLookInMs(): Long =
        segments.nextLookInMs(atMostMs = if (segments.isEmpty) 1_000L else 250L)

    /** Skips the segment playing now, or shows the button for it, as the settings say. */
    fun updateCurrentSegment() {
        if (marker.placing) return
        viewModelScope.launch(Dispatchers.Main) {
            val offered = segments.skipOrOffer(inPip = isInPictureInPictureMode)
            _uiState.update {
                it.copy(
                    currentSegment = offered,
                    currentSkipButtonStringRes =
                        offered?.let(segments::labelOf) ?: it.currentSkipButtonStringRes,
                )
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        Timber.d("Playing MediaItem: ${mediaItem?.mediaId}")
        // A looping video starting over: the same video, with nothing to look up again
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        playedOffer.refreshRules()
        awayFromEnd()
        wayBack.close()
        progress.start()
        val item = lineup.current
        item?.let { places.start(it.itemId.toString(), it.itemId, watched = it.played) }
        val again = mediaItem?.mediaId == lineup.started
        stillWatching.started(again)
        if (!again) fromChannel = channel.leadsTo(mediaItem?.mediaId)
        val queued = lineup.starts(mediaItem?.mediaId, reason)
        // What follows a video of the play queue is still what follows the one before it
        if (!again && !lineup.playsQueued) channel.stop()
        playlist.playsQueued = lineup.playsQueued
        mediaItem?.mediaId?.toUuid()?.let {
            playQueue.started(itemId = it, videoId = queued?.entry?.videoId)
        }
        // The same video loaded again, as in another quality, has the same thumbnails
        scrubPictures.keepOnly(mediaItem?.mediaId)
        item?.let {
            if (video.mediaId != it.itemId.toString()) {
                marker.close()
                _uiState.update { state -> state.copy(marked = emptyList()) }
            }
            lookup.start(it.itemId)
            load(it)
        }
    }

    /** Shows [item], which just started, and loads what goes with it from Jellyfin. */
    private fun load(item: PlayerItem) {
        _uiState.update {
            it.copy(
                currentItemTitle = titleOf(item),
                currentItemSubtitle = item.subtitle,
                currentSegment = null,
                currentChapters = item.chapters,
                fileLoaded = false,
                currentQuality = playlistManager.quality,
                canChangeQuality = !item.isLocal,
                isAudioOnly = item.isAudioOnly,
            )
        }
        if (segments.rules.usesMediaSegments) {
            viewModelScope.launch {
                val found = segmentLoader.ofJellyfin(item.itemId)
                if (lineup.current?.itemId == item.itemId) segments.ofJellyfin = found
            }
        }
        viewModelScope.launch {
            try {
                repository.postPlaybackStart(item.itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not tell Jellyfin playback started")
            }
            // Once the video itself has had a moment to load, unless another one started meanwhile
            if (player.currentMediaItem?.mediaId != item.itemId.toString()) return@launch
            if (appPreferences.getValue(appPreferences.playerTrickplay)) scrubPictures.show(item)
            prepareAround(item)
        }
    }

    /** With its season and episode numbers, unless those are hidden in the settings. */
    private fun titleOf(item: PlayerItem): String {
        val season = item.parentIndexNumber
        val episode = item.indexNumber
        if (season == null || episode == null) return item.name
        if (appPreferences.getValue(appPreferences.hideEpisodeNumbers)) return item.name
        val last = item.indexNumberEnd?.let { "-$it" }.orEmpty()
        return "S$season:E$episode$last - ${item.name}"
    }

    /** Puts the videos before and after [item] around it, once it has started. */
    private suspend fun prepareAround(item: PlayerItem) {
        // One from the play queue has no place of its own in the playlist or season
        val inOrder = !lineup.playsQueued && playlistManager.moveTo(item.itemId)
        playlist.show()
        if (!lineup.playsQueued) playlist.rememberPlace()
        lineup.prepareAround(item.itemId.toString(), inOrder, cameFrom = fromChannel)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        // ExoPlayer pauses at the end of each video
        val atEnd = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
        if (!playWhenReady && atEnd) onVideoEnded()
        if (playWhenReady) marker.leavesEnd()
        if (playWhenReady && player.isAtEnd()) playsAtEnd()
    }

    /**
     * Play was pressed where a video is over, as in the small window or on a headset: goes on to
     * what would play by itself there, without waiting for the seconds to run out.
     */
    private fun playsAtEnd() {
        val question = whereToNext.question.value
        val offered = endScreens.shown.value as? EndScreen.MoreVideos
        when {
            question != null -> goOn(question.first)
            offered != null -> playMore(offered.videos.first())
            putAway -> player.seekTo(0)
        }
    }

    /** The video played to its end: saves that, and goes on to what follows it. */
    private fun onVideoEnded() {
        if (endSeenTo.value || marker.holdsEnd()) return
        endSeenTo.value = true
        stillWatching.ended()
        if (sleep.stopsAtEnd && rewind.minutes > 0) {
            // It goes back from here, so it doesn't count as finished. Once ExoPlayer is done
            // telling about the end
            sleep.endReached()
            viewModelScope.launch(Dispatchers.Main) { stoppedAsleep() }
            return
        }
        val mediaId = player.currentMediaItem?.mediaId
        markUploadWatched()
        mediaId?.toUuid()?.let { lastPlayed.finished(itemId = it) }
        val saving = viewModelScope.launch { progress.end() }
        viewModelScope.launch {
            // Before the next one starts, though servers that are slow don't hold it up
            withTimeoutOrNull(END_SAVE_WAIT_MS) { saving.join() }
            offerPlayedDownload(mediaId)
            // A video just added to the play queue may still be looked up
            lineup.awaitQueue(QUEUED_WAIT_MS)
            channel.await(QUEUED_WAIT_MS)
            // Something else was picked meanwhile, or it plays again from earlier on
            if (player.currentMediaItem?.mediaId != mediaId || !endSeenTo.value) return@launch
            goOnAfter(mediaId)
        }
    }

    /**
     * A seek took the video to its end, such as by skipping what it ends with: it's over at once,
     * rather than when ExoPlayer has loaded the last of it to find that out.
     */
    private fun endAtOnce() {
        // Moved on meanwhile, or it waits for a segment that's being marked
        if (endSeenTo.value || !player.isAtEnd() || marker.holdsEnd(takenThere = true)) return
        Timber.d("Over at once at ${player.currentPosition} of ${player.duration}")
        // Looped it starts over, as it does by itself
        if (player.repeatMode == Player.REPEAT_MODE_ONE) player.seekTo(0) else endHere()
    }

    /** Ends the video where it stands, without the player playing a last moment of it. */
    private fun endHere() {
        player.pause()
        rewind.takenToEnd()
        onVideoEnded()
    }

    /** The video [mediaId] is over. Whether anybody is still watching may have been [asked]. */
    private fun goOnAfter(mediaId: String?, asked: Boolean = false) {
        // The sleep timer was set to stop here, or what's next was cancelled
        val stops = sleep.stopsAtEnd || upNextCancelledFor == mediaId
        val startOver = loopsAfter(mediaId)
        val following = followingOf(mediaId)
        val more = moreAfter(mediaId)
        val byItself = autoplay || lineup.queueWaits
        val goesOn =
            startOver || !stops && byItself && (following != null || player.hasNextMediaItem())
        _uiState.update { it.copy(upNext = null) }
        if (goesOn && !asked && asksStillWatching()) {
            // For who closes the player rather than answer
            playlist.rememberNext()
            endScreens.askStillWatching(lineup.current?.name.orEmpty()) {
                goOnAfter(mediaId, asked = true)
            }
            return
        }
        if (goesOn) stillWatching.goesOnByItself()
        if (sleep.stopsAtEnd) sleep.endReached()
        when {
            // A JRWI episode asks where to next: its Rolled, the next episode, or that in its
            // other version; with autoplay off too, only without the seconds running out
            !stops && following != null -> askWhereToNext(following)
            // A video of TubeArchivist's offers more of its channel, where that can be seen. The
            // small window has room for the first alone, while the seconds until it plays run
            !stops && more != null && (isFullScreen || isShown && autoplay) -> offerMore(more)
            // What was put in the play queue plays with autoplay off too
            !stops && byItself && player.hasNextMediaItem() -> lineup.goOn()
            startOver -> restartTaPlaylist()
            else -> {
                // The playlist carries on from the next video next time
                playlist.rememberNext()
                eventsChannel.trySend(PlayerEvents.NavigateBack)
            }
        }
    }

    /**
     * Whether to ask if anybody is still watching: not while only the sound plays on, or in the
     * small window beside whatever else is being done.
     */
    private fun asksStillWatching(): Boolean =
        stillWatching.asks &&
            isFullScreen &&
            !nobodyIsAsked() &&
            appPreferences.getValue(appPreferences.playerStillWatching)

    /**
     * Whether the playlist starts over once [mediaId], its last video, ends: it loops, and the next
     * video would have played on its own.
     */
    private fun loopsAfter(mediaId: String?): Boolean =
        playlist.playing.value?.loop == true &&
            autoplay &&
            playlistManager.firstTaTitle != null &&
            !player.hasNextMediaItem() &&
            mediaId != upNextCancelledFor &&
            !sleep.stopsAtEnd

    /** Turns starting the playlist over after its last video on or off. */
    fun setLoopPlaylist(enabled: Boolean) {
        playlist.setLoop(enabled)
        updateUpNext()
    }

    /** Starts the playlist over from its first video, once its last one has ended. */
    private fun restartTaPlaylist() {
        startInTaPlaylist(onFailure = { eventsChannel.trySend(PlayerEvents.NavigateBack) }) {
            playlistManager.restart()
        }
    }

    /** Plays one of the playlist's videos, picked from the playlist in the player. */
    fun playTaPlaylistVideo(videoId: String) {
        if (!lineup.playsQueued && videoId == playlistManager.currentTaVideoId) return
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
            if (first == null) onFailure() else lineup.play(first, first.playbackPosition)
        }
    }

    /** Loads the playlist's videos again, with how far each was watched, as the playlist opens. */
    fun refreshPlaylistVideos() = playlist.refresh()

    /** The address of TubeArchivist, for the thumbnails in the player's playlist. */
    val taBaseUrl: String?
        get() = taApi.baseUrl

    /** The address of the JRWI archiver, for the pictures of its comments. */
    val jrwiBaseUrl: String?
        get() = jrwiApi.baseUrl

    /**
     * Back from the background: goes to where another device left the video meanwhile, if it did.
     * With [resume], playback starts again once that's settled, as it was before the app was left;
     * null leaves it as it is.
     */
    fun catchUpWithServer(resume: Boolean?) {
        catchUp.start {
            // Closing as it was finished elsewhere: not started again on the way out
            if (!finishedElsewhere) resume?.let { player.playWhenReady = it }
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
        appPreferences.setValue(appPreferences.autoplayFor(jrwi = video.episode != null), enabled)
        if (enabled) {
            upNextCancelledFor = null
            endScreens.startTimer()
        } else {
            _uiState.update { it.copy(upNext = null) }
            endScreens.stopTimer()
        }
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
        if (mediaId != null && player.duration > 0) {
            channel.keepUp(lineup.sourceOf(mediaId), player.duration - player.currentPosition)
        }
        val seconds = player.upNextSeconds()
        // A looping playlist's first video comes after its last
        val startOver = loopsAfter(mediaId)
        val upNext =
            if (
                seconds == null ||
                    (!autoplay && !lineup.queueWaits) ||
                    _uiState.value.loopVideo ||
                    sleep.stopsAtEnd ||
                    mediaId == upNextCancelledFor ||
                    // A JRWI episode asks where to next at its end instead, and a video of
                    // TubeArchivist's offers more of its channel
                    followingOf(mediaId) != null ||
                    moreAfter(mediaId) != null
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

    private fun PlayerItem.asDownload() = PlayingDownload(name, videoItemId = itemId)

    /** The video [mediaId] has played. */
    private fun offerPlayedDownload(mediaId: String?) {
        if (mediaId == null) return
        playedOffer.played(mediaId, video.episode?.id) {
            lineup.find(mediaId)?.takeIf { it.isLocal }?.asDownload()
        }
    }

    /** The video [mediaId] is left at [position], which may count as played. */
    private fun offerDownloadLeftAt(mediaId: String?, position: Long, duration: Long) {
        val jrwi = video.episode != null
        if (playedOffer.watched(position, duration, jrwi)) offerPlayedDownload(mediaId)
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
        offerDownloadLeftAt(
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
        if (startOver) restartTaPlaylist() else lineup.goOn()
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
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        // Back to something earlier in it: the question comes again at its end
        awayFromEnd()
        marker.leavesEnd()
        // Once ExoPlayer is done telling about the seek
        if (player.isAtEnd()) viewModelScope.launch(Dispatchers.Main) { endAtOnce() }
    }

    /** It plays again, or something else does, rather than waiting at the end. */
    private fun awayFromEnd() {
        endSeenTo.value = false
        putAway = false
        picking?.cancel()
        closeQuestions()
    }

    override fun onPlaybackStateChanged(state: Int) {
        when (state) {
            Player.STATE_READY -> _uiState.update { it.copy(fileLoaded = true) }
            // The end of the last video in the player, also when it was dragged there while paused
            Player.STATE_ENDED -> onVideoEnded()
            else -> Unit
        }
        Timber.d("Changed player state to $state")
    }

    override fun onCleared() {
        super.onCleared()
        Timber.d("Clearing Player ViewModel")
        releasePlayer()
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
            // At its end what follows is being seen to, so it waits for what plays next
            do {
                endSeenTo.first { ended -> !ended }
            } while (!lineup.reload { endSeenTo.value })
            val converted = lineup.current?.isTranscoded == true
            if (showErrors && quality != StreamQuality.ORIGINAL && !converted) {
                Toast.makeText(application, R.string.quality_failed, Toast.LENGTH_LONG).show()
            }
            // The server didn't give the picture, so the sound goes on by itself
            if (lineup.current?.isAudioOnly == true) _pictureReturns.value = false
        }
    }

    /**
     * Called when the player screen goes away while playback carries on. If the setting is on, it
     * switches to streaming only the sound after a short wait, so quickly checking another app
     * doesn't interrupt playback.
     */
    fun onPlayerHidden() {
        _pictureReturns.value = false
        backgroundAudioOnlyJob?.cancel()
        if (!appPreferences.getValue(appPreferences.playerBackgroundAudioOnly)) return
        backgroundAudioOnlyJob = viewModelScope.launch {
            delay(BACKGROUND_AUDIO_ONLY_DELAY_MS)
            val current = lineup.current ?: return@launch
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
        _pictureReturns.value = true
        selectQuality(previous)
    }

    override fun onRenderedFirstFrame() {
        _pictureReturns.value = false
    }

    fun selectSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _uiState.update { it.copy(speed = speed) }
    }

    fun skipSegment(segment: FindroidSegment) {
        segments.skip(segment)
        _uiState.update { it.copy(currentSegment = null) }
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
            awayFromEnd()
            sleep.wake()
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        _uiState.update {
            it.copy(
                audioTracks = this.tracks.choice(C.TRACK_TYPE_AUDIO),
                captions = this.tracks.choice(C.TRACK_TYPE_TEXT),
            )
        }
    }
}

// How long the player waits in the background before dropping the picture
private const val BACKGROUND_AUDIO_ONLY_DELAY_MS = 10_000L

// How long the end of a video waits for its last saves before going on
private const val END_SAVE_WAIT_MS = 2_000L

// How long the end of a video waits for a video just added to the play queue to be looked up
private const val QUEUED_WAIT_MS = 5_000L

// Pixels, about twice the thumbnail's size on screen
private const val UP_NEXT_PICTURE_WIDTH = 320

private fun String.toUuid(): UUID? = runCatching { UUID.fromString(this) }.getOrNull()
