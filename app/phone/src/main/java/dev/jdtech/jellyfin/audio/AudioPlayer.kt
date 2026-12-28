package dev.jdtech.jellyfin.audio

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.PHONE_PICTURES
import dev.jdtech.jellyfin.PlaybackService
import dev.jdtech.jellyfin.PlayerActivity
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.JrwiFollowing
import dev.jdtech.jellyfin.player.local.domain.LastPlayed
import dev.jdtech.jellyfin.player.local.domain.NextOption
import dev.jdtech.jellyfin.player.local.domain.NextPick
import dev.jdtech.jellyfin.player.local.domain.Place
import dev.jdtech.jellyfin.player.local.domain.PlaceSync
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.Playing
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.RunningSleep
import dev.jdtech.jellyfin.player.local.domain.SegmentLoader
import dev.jdtech.jellyfin.player.local.domain.SegmentSkipper
import dev.jdtech.jellyfin.player.local.domain.SleepQuiet
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepSettings
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import dev.jdtech.jellyfin.player.local.domain.UpNext
import dev.jdtech.jellyfin.player.local.domain.WayBack
import dev.jdtech.jellyfin.player.local.domain.WhereToNext
import dev.jdtech.jellyfin.player.local.domain.upNextSeconds
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.PlayedRule
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.thumbs.KeptPictures
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlayablePlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

/** For starting the player from code that isn't injected, such as a play button's handler. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AudioPlayerEntryPoint {
    fun audioPlayer(): AudioPlayer

    fun appPreferences(): AppPreferences
}

/**
 * The app's audio player, apart from the video player, as a podcast app has it: a JRWI episode's
 * audio from the archiver or the phone, or the sound of a video from Jellyfin, in the background
 * with its notification.
 *
 * Its progress goes where the other players send it. A JRWI episode's goes to the archive every 15
 * seconds while it plays, and when it's paused or stopped also to the episode's video (decision 8).
 * A video's goes to Jellyfin, to TubeArchivist for one of its videos, and to the archive for a JRWI
 * episode's video, as the video player does. Most of the way through counts as watched.
 *
 * It has a sleep timer, a speed that's remembered, and goes back a few seconds when it's played
 * again after a long pause, as storii does. It skips back and forward as far as the video player
 * does. A video skips or offers to skip its SponsorBlock segments and Jellyfin's media segments as
 * the video player's settings say, and the next video of its playlist or show follows it.
 */
@Singleton
class AudioPlayer
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val appPreferences: AppPreferences,
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val taPlaylists: TaPlaylistRepository,
    private val playQueue: PlayQueueStore,
    private val taPlaylistSessions: TaPlaylistSessions,
    private val showNext: JrwiShowNext,
    private val progressSync: CoordinatorProgressSync,
    private val places: PlaceSync,
    private val segmentLoader: SegmentLoader,
    // Online or offline as it is at the time, so asked for each time
    private val repositories: Provider<JellyfinRepository>,
    private val playlistManagers: Provider<PlaylistManager>,
    private val lastPlayed: LastPlayed,
    private val playedDownloads: PlayedDownloads,
    private val keptPictures: KeptPictures,
    sleepQuiet: SleepQuiet,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(AudioState(speed = savedSpeed()))
    val state: StateFlow<AudioState> = _state.asStateFlow()

    private val jrwiAudio = JrwiAudioLoader(scope, jrwiApi, jrwiProgress, jrwiDownloads)

    private var exo: ExoPlayer? = null

    private val sleepSettings = SleepSettings(appPreferences)

    /** The sleep timer, which [AudioState.sleep] follows. */
    val sleep =
        SleepTimerControl(
            scope = scope,
            player = { exo },
            fadeMs = { sleepSettings.fadeMs },
            pausedByHand = ::pausedByHand,
            onPaused = ::stoppedAsleep,
        )

    /** The way back from a time tapped in the comments, or from going back after sleep. */
    val wayBack = WayBack(scope, { exo?.currentPosition }, ::playFrom) { exo?.isPlaying == true }

    /** Goes back in what played, for who fell asleep to it. */
    val rewind: SleepRewind<*> =
        SleepRewind(scope, sleepSettings, sleep, places, wayBack, RewindHost())

    private fun pausedByHand(): Boolean = rewind.pausedByHand

    /** The sleep timer stopped the player. */
    private fun stoppedAsleep() {
        rewind.back(playOn = false)
    }

    /** Something that played, to go back into, with what it came from. */
    private class PlayedAudio(
        val episode: AudioEpisode,
        val style: PlayerStyle,
        val fromPhone: Boolean,
        val source: Source?,
        val sourceAt: UUID?,
        val queued: PlayQueueEntry?,
        /** A video's own, to load it again. */
        val item: PlayerItem?,
        val playlist: TaPlaylist?,
    )

    private inner class RewindHost : SleepRewind.Host<PlayedAudio> {
        override val player: Player?
            get() = exo

        override fun current(): PlayedAudio? {
            val state = _state.value
            return PlayedAudio(
                episode = state.episode ?: return null,
                style = state.style,
                fromPhone = state.fromPhone,
                source = source,
                sourceAt = sourceAt,
                queued = queuedEntry,
                item = loadedItem,
                playlist = loadedPlaylist,
            )
        }

        override fun nowPlaying(): Playing? = this@AudioPlayer.nowPlaying()

        override fun savePlace() {
            save(Save.PAUSE)
        }

        override suspend fun play(
            what: PlayedAudio,
            positionMs: Long,
            playing: Boolean,
            later: List<PlayedAudio>,
        ) {
            loadJob?.cancel()
            when (val episode = what.episode) {
                is AudioEpisode.Jrwi ->
                    episode.item.audio?.let { audio ->
                        loadJrwi(
                            audio.postId,
                            fromStart = false,
                            startAt = positionMs,
                            play = playing,
                        )
                    }
                is AudioEpisode.Video -> playVideoAgain(what, episode, positionMs, playing)
            }
            // Those of the play queue wait in it again, in the order they played in
            later.forEach { played -> played.queued?.let { playQueue.playNext(listOf(it)) } }
        }

        override fun wentBack(what: PlayedAudio, playing: Playing?, place: Place) {
            val jrwi = playing?.episode != null
            if (playedRules.watched(place.positionMs, place.durationMs ?: 0L, jrwi)) return
            val videoItemId = (what.episode as? AudioEpisode.Video)?.itemId
            val jrwiItemId = (what.episode as? AudioEpisode.Jrwi)?.item?.id
            loadedDownload
                ?.takeIf { it.videoItemId == videoItemId && it.jrwiItemId == jrwiItemId }
                ?.offered = false
            playedDownloads.notPlayed(videoItemId, jrwiItemId)
            rememberLastPlayed()
        }

        override fun finished(what: PlayedAudio, playing: Playing?) {
            what.queued?.let { playQueue.remove(it.key) }
            if (!what.fromPhone) return
            when (val episode = what.episode) {
                is AudioEpisode.Jrwi ->
                    playedDownloads.playedJrwiAudio(episode.item.id, episode.title)
                is AudioEpisode.Video ->
                    playedDownloads.playedVideo(
                        episode.itemId,
                        episode.title,
                        jrwiItemId = playing?.episode?.id,
                    )
            }
        }
    }

    /** Plays the sound of a video that played before, going on from there as it did then. */
    private suspend fun playVideoAgain(
        what: PlayedAudio,
        episode: AudioEpisode.Video,
        positionMs: Long,
        play: Boolean,
    ) {
        val before = what.item ?: return
        val manager =
            (what.source as? Source.Videos)?.manager
                ?: playlistManagers.get().apply { quality = StreamQuality.AUDIO_ONLY }
        val item =
            if (before.isLocal) before
            else
                try {
                    manager.reloadPlayerItem(before)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not load ${before.itemId} again")
                    before
                }
        source = what.source
        queuedEntry = what.queued
        what.sourceAt?.let(manager::moveTo)
        startVideo(
            item = item,
            kind = episode.kind,
            knownVideoId = episode.videoId,
            startMs = positionMs,
            playlist = what.playlist,
            style = what.style,
            play = play,
            watched = true,
        )
    }

    private val mediaSession =
        AudioSession(
            context = context,
            scope = scope,
            lastPlayed = lastPlayed,
            pictures = ArchiverBitmapLoader(context, jrwiApi, keptPictures),
            owner = SessionOwner(),
        )

    /** The session for the notification and Bluetooth controls, while something is loaded. */
    val session: MediaLibraryService.MediaLibrarySession?
        get() = mediaSession.session

    /** The session to give headphones or the car when they ask for one, or none. */
    fun sessionToOffer(): MediaLibraryService.MediaLibrarySession? = mediaSession.toOffer()

    /** The video player let go of its media card, to hand the video to this player. */
    fun takeOverMediaCard() = mediaSession.takeOverCard()

    /** The video player closed: what this player holds gets its media card back. */
    fun reclaimMediaCard() = mediaSession.reclaimCard()

    private inner class SessionOwner : AudioSessionOwner {
        override val speed: Float
            get() = _state.value.speed

        override val backMs: Long
            get() = this@AudioPlayer.backMs

        override val forwardMs: Long
            get() = this@AudioPlayer.forwardMs

        override val holdsSomething: Boolean
            get() =
                _state.value.active || exo?.currentMediaItem != null || loadJob?.isActive == true

        override fun setSpeed(speed: Float) = this@AudioPlayer.setSpeed(speed)

        override fun makePlayer() {
            ensurePlayer()
        }

        override fun releasePlayer() = this@AudioPlayer.releasePlayer()

        override fun play(last: LastPlayed.Entry) =
            when (last) {
                is LastPlayed.Jrwi -> playJrwi(last.postId)
                is LastPlayed.Video ->
                    playVideoSound(
                        itemId = last.itemId,
                        kind =
                            runCatching { BaseItemKind.fromName(last.kind) }
                                .getOrDefault(BaseItemKind.EPISODE),
                        videoId = last.videoId,
                        positionMs = null,
                        playlistId = null,
                    )
            }
    }

    private val _openRequested = MutableStateFlow(false)

    /** Set when the notification was tapped or audio was started elsewhere, to open the player. */
    val openRequested: StateFlow<Boolean> = _openRequested.asStateFlow()

    fun requestOpen() {
        if (_state.value.active) _openRequested.value = true
    }

    fun openHandled() {
        _openRequested.value = false
    }

    /** How far the back button goes: as far as the video player's, in Settings. */
    val backMs: Long
        get() = appPreferences.getValue(appPreferences.playerSeekBackInc)

    /** How far the forward button goes: as far as the video player's, in Settings. */
    val forwardMs: Long
        get() = appPreferences.getValue(appPreferences.playerSeekForwardInc)

    private var loadJob: Job? = null
    private var tickJob: Job? = null

    /** What follows the JRWI episode loaded, once looked up. */
    private var following: JrwiFollowing? = null
    private var nextJob: Job? = null

    /** The question at the end of a JRWI episode a Rolled is about, or of a Rolled. */
    val whereToNext =
        WhereToNext(scope, showNext, video = false) {
            sleep.timer.value != null && sleepSettings.noQuestions
        }

    /** The JRWI episode whose Up next was cancelled, so it stops at its end. */
    private var upNextCancelledFor: Long? = null

    private var catchUpJob: Job? = null
    private var followJob: Job? = null
    private var wentToBackground = false

    init {
        scope.launch { sleep.timer.collect { timer -> _state.update { it.copy(sleep = timer) } } }
        scope.launch { sleepQuiet.follow(sleep) }
        scope.launch {
            playQueue.queue.collect {
                updateHasNext()
                publish()
            }
        }
        // Back in the app: another device may have saved a newer place meanwhile, and while it's
        // open they're told as they're saved. Watched from the main thread, which the app's
        // lifecycle needs, wherever this is first made
        scope.launch {
            ProcessLifecycleOwner.get()
                .lifecycle
                .addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) {
                            sleep.wake()
                            followJob = scope.launch {
                                places.follow(
                                    current = { nowPlaying().takeIf { exo?.isPlaying == false } },
                                    onFinished = ::closeFinishedElsewhere,
                                )
                            }
                            if (!wentToBackground) return
                            wentToBackground = false
                            catchUpWithServer()
                        }

                        override fun onStop(owner: LifecycleOwner) {
                            followJob?.cancel()
                            wentToBackground = true
                        }
                    }
                )
        }
    }

    /** What's loaded, as the servers that keep its place know it; null while nothing is. */
    private fun nowPlaying(): Playing? =
        when (val episode = _state.value.episode) {
            is AudioEpisode.Jrwi ->
                Playing(
                    key = "jrwi:${episode.item.id}",
                    itemId = null,
                    videoId = null,
                    episode = episode.item,
                    audio = true,
                )
            is AudioEpisode.Video ->
                Playing(
                    key = "video:${episode.itemId}",
                    itemId = episode.itemId,
                    videoId = episode.videoId,
                    episode = linkedJrwi,
                )
            null -> null
        }

    /** Finished on another device: nothing left to listen to here, unless it's playing. */
    private fun closeFinishedElsewhere() {
        if (exo?.isPlaying != false) return
        // Its older place isn't saved over the finished one
        stop()
        Toast.makeText(context, PlayerR.string.player_finished_elsewhere, Toast.LENGTH_LONG).show()
    }

    /**
     * Back in the app: when another device saved a newer place for the episode since this player
     * last saved its own, goes there, and says so, as the video player does. Nothing changes while
     * it plays, as this player is then the one saving.
     */
    fun catchUpWithServer() {
        val player = exo ?: return
        val playing = nowPlaying() ?: return
        if (player.isPlaying || _state.value.loading) return
        catchUpJob?.cancel()
        catchUpJob = scope.launch {
            val left = places.lookElsewhere(playing, player.currentPosition) ?: return@launch
            if (exo !== player || player.isPlaying || nowPlaying()?.key != playing.key)
                return@launch
            if (left.finished) {
                closeFinishedElsewhere()
                return@launch
            }
            player.seekTo(left.positionMs)
            Toast.makeText(
                    context,
                    context.getString(
                        PlayerR.string.player_caught_up,
                        DateUtils.formatElapsedTime(left.positionMs / 1000),
                    ),
                    Toast.LENGTH_LONG,
                )
                .show()
        }
    }

    // Whether what plays is a file on the phone, and when a save last went out
    private var fromPhone = false
    private var lastSentMs = 0L
    private var lastSaveMs = 0L
    private var pausedAtMs: Long? = null

    /**
     * What goes on once nothing waits in the play queue: the videos around the one that was
     * started, or a JRWI episode's show. Kept while the queue's videos play in between.
     */
    private sealed interface Source {
        /** [playlist] is the TubeArchivist playlist they're from, when they're from one. */
        class Videos(
            val manager: PlaylistManager,
            val kind: BaseItemKind,
            val playlist: TaPlaylist?,
        ) : Source

        class Show(val item: JrwiItem) : Source
    }

    private var source: Source? = null

    /** The play queue's entry that plays now, rather than a video of the source's own. */
    private var queuedEntry: PlayQueueEntry? = null

    private val fromQueue: Boolean
        get() = queuedEntry != null

    /** The last video of the source's own that played, and what's loaded, for going back to it. */
    private var sourceAt: UUID? = null
    private var loadedItem: PlayerItem? = null
    private var loadedPlaylist: TaPlaylist? = null

    /** Whether the source has something after its own video or episode. */
    private var sourceHasNext = false
        set(value) {
            field = value
            updateHasNext()
        }

    // A video's own: whether Jellyfin was told it started, the archiver's item when it's a JRWI
    // episode's video, and its segments
    private var jellyfinStarted = false
    private var linkedJrwi: JrwiItem? = null

    private val segments =
        SegmentSkipper(appPreferences, asleep = { sleep.timer.value != null }) { exo }

    private val listener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val player = exo ?: return
                if (isPlaying) {
                    pausedAtMs = null
                    sleep.wake()
                    places.playsOn()
                    // Played again rather than waiting at its end
                    whereToNext.close()
                    startTicking()
                    tellJellyfinStarted()
                    // Each time it plays, the service holds the session again: after a long pause
                    // Android can end the service while the player is kept, and playing again
                    // from the app or a button didn't bring it back, so the media controls showed
                    // it paused and, without the service in the foreground, Android cut the sound
                    // off a little later
                    mediaSession.startService()
                } else if (player.playbackState != Player.STATE_ENDED) {
                    // Paused: saved, and handed to the video at the same moment
                    pausedAtMs = SystemClock.elapsedRealtime()
                    save(Save.PAUSE)
                }
                publish()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val ended = playbackState == Player.STATE_ENDED
                if (ended && sleep.stopsAtEnd && rewind.minutes > 0) {
                    // It goes back from here, so it doesn't count as finished. Once ExoPlayer is
                    // done telling about the end
                    sleep.endReached()
                    scope.launch(Dispatchers.Main) { stoppedAsleep() }
                } else if (ended) {
                    save(Save.END)
                    offerPlayedDownload(ended = true)
                    // Played to its end: Android's media controls stop offering to carry on with it
                    _state.value.video?.let { lastPlayed.finished(itemId = it.itemId) }
                    _state.value.jrwiItem?.audio?.postId?.let { lastPlayed.finished(postId = it) }
                    goOnAfterEnd()
                }
                publish()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Played again after a long pause, such as a call: a few seconds back
                val player = exo ?: return
                val pausedAt = pausedAtMs
                if (playWhenReady && pausedAt != null) {
                    val paused = SystemClock.elapsedRealtime() - pausedAt
                    if (paused >= REWIND_AFTER_PAUSE_MS) {
                        player.seekTo(max(0L, player.currentPosition - REWIND_MS))
                    }
                }
                publish()
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(error = error.localizedMessage) }
            }
        }

    /** What follows once something has played to its end. */
    private fun goOnAfterEnd() {
        if (sleep.stopsAtEnd) {
            sleep.endReached()
            return
        }
        val playing = _state.value.episode ?: return
        val jrwi = (playing as? AudioEpisode.Jrwi)?.item
        // Its Up next was cancelled, the play queue's too
        if (jrwi != null && upNextCancelledFor == jrwi.id) return
        loadJob?.cancel()
        loadJob = scope.launch {
            // What was put in the play queue plays with autoplay off too
            if (playQueued(playing)) return@launch
            if (_state.value.episode == playing) goOnWithSource(ended = true)
        }
    }

    /**
     * Plays the first video of the play queue that Jellyfin has, or the one with [key], as its
     * sound, unless something other than [playing] was started meanwhile. False when there's none.
     */
    private suspend fun playQueued(playing: AudioEpisode?, key: String? = null): Boolean {
        val waiting = playQueue.queue.value.entries.filter { key == null || it.key == key }
        if (waiting.isEmpty()) return false
        val manager =
            (source as? Source.Videos)?.manager
                ?: playlistManagers.get().apply { quality = StreamQuality.AUDIO_ONLY }
        for (entry in waiting) {
            val queued = manager.queued(entry) ?: continue
            if (_state.value.episode != playing) return true
            playQueue.remove(entry.key)
            queuedEntry = entry
            startVideo(
                item = queued.item,
                kind = queued.kind,
                knownVideoId = entry.videoId,
                startMs = queued.item.playbackPosition,
                playlist = null,
                style = PlayerStyle.App,
            )
            return true
        }
        return false
    }

    /** Plays one of the videos in the play queue now, leaving the others in it. */
    fun playFromQueue(key: String) {
        val playing = _state.value.episode
        save(Save.LEAVE)
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!playQueued(playing, key)) {
                Toast.makeText(
                        context,
                        PlayerR.string.player_playlist_video_missing,
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        }
    }

    /**
     * Goes on with what the play queue came in between of: the next video of the playlist or show,
     * or the JRWI show's next episode. On its own once something [ended], as far as autoplay goes.
     */
    private fun goOnWithSource(ended: Boolean) {
        when (val source = source) {
            is Source.Videos -> playNext(source, ended)
            is Source.Show -> {
                val item = source.item
                val autoplay = appPreferences.getValue(appPreferences.autoplayFor(jrwi = true))
                val following = followingOf(item)
                if (ended && following?.after != null) {
                    // Asked first when a Rolled about it is meant to be watched now; with
                    // autoplay off too, only without the seconds running out
                    askWhereToNext(following, timed = autoplay)
                } else if (!ended || autoplay) {
                    // The show's next episode follows, as a video's next one does
                    playNextJrwi(item, now = !ended)
                }
            }
            null -> Unit
        }
    }

    /**
     * The JRWI episode whose page the title of the video that plays opens: the one it is, unless
     * the settings have TubeArchivist's page come first for one that's there too.
     */
    fun titleJrwiId(): Long? {
        val video = _state.value.episode as? AudioEpisode.Video ?: return null
        return _state.value.linkedJrwiId?.takeIf {
            video.videoId == null || appPreferences.getValue(appPreferences.playerJrwiTitles)
        }
    }

    private fun updateHasNext() {
        val hasNext =
            _state.value.episode != null && (sourceHasNext || !playQueue.queue.value.isEmpty)
        if (hasNext != _state.value.hasNext) _state.update { it.copy(hasNext = hasNext) }
    }

    /**
     * Whether what plays goes on to [item]'s show: it's the episode, or the queue came after it.
     */
    private fun follows(item: JrwiItem): Boolean = (source as? Source.Show)?.item?.id == item.id

    /**
     * Plays the JRWI audio whose post is [postId]: from [startMs] when given, or else where it was
     * left unless [fromStart]. The same episode only plays on, from the start or [startMs] when
     * asked, or from where it was played elsewhere meanwhile.
     */
    fun playJrwi(postId: Long, fromStart: Boolean = false, startMs: Long? = null) {
        val player = exo
        val current = _state.value.jrwiItem
        if (player != null && current != null && current.audio?.postId == postId) {
            when {
                fromStart -> player.seekTo(0)
                startMs != null -> player.seekTo(startMs)
            }
            if (fromStart || startMs != null || player.isPlaying) {
                player.play()
                return
            }
            loadJob?.cancel()
            loadJob = scope.launch {
                // Played on elsewhere meanwhile, such as in the video, it goes on from there
                val saved =
                    try {
                        jrwiProgress.progress(current, audio = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (saved != null && !saved.finished) {
                    val savedMs = (saved.position * 1000).toLong()
                    if (abs(savedMs - player.currentPosition) > RESYNC_MS) player.seekTo(savedMs)
                }
                player.play()
            }
            return
        }
        loadJob?.cancel()
        // At once, so it can be opened while it loads
        if (!_state.value.active) startLoading(PlayerStyle.Jrwi(show = null))
        loadJob = scope.launch { loadJrwi(postId, fromStart, startMs) }
    }

    private suspend fun loadJrwi(
        postId: Long,
        fromStart: Boolean,
        startAt: Long?,
        play: Boolean = true,
    ) {
        startLoading(PlayerStyle.Jrwi(show = null))
        val loaded =
            try {
                jrwiAudio.load(postId, fromStart, startAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.localizedMessage ?: "") }
                return
            }
        if (loaded == null) {
            _state.update { it.copy(loading = false, error = "") }
            return
        }
        val item = loaded.item
        upNextCancelledFor = null
        source = Source.Show(item)
        _state.update {
            it.copy(
                episode = AudioEpisode.Jrwi(item),
                style = PlayerStyle.Jrwi(item.show),
                // The archive has no chapters
                chapters = emptyList(),
                subtitle = loaded.showName,
                picture = loaded.picture,
                loading = false,
                fromPhone = loaded.fromPhone,
                error = null,
                ended = false,
                transcriptPostId = item.transcriptPost(audio = true),
                commentSource = CommentSource.Jrwi.of(item, audio = true),
            )
        }
        lookUpNextJrwi(item)
        start(loaded.mediaItem, loaded.startMs, play = play)
    }

    /**
     * Plays the audio of the episode after [item] in its show, once [item] has ended, or [now],
     * from Up next or the next button, unless something else was started meanwhile. It stops at the
     * show's end, and before an episode without audio.
     */
    private fun playNextJrwi(item: JrwiItem, now: Boolean = false) {
        loadJob?.cancel()
        loadJob = scope.launch {
            val known = followingOf(item)
            val next = if (known != null) known.next else showNext.after(item, video = false)
            if (next == null || !playable(next)) return@launch
            // Asked of the player itself: at the end of an episode this runs before the state
            // says it ended (on the main thread at once, when the next one is already known)
            val ended = exo?.playbackState == Player.STATE_ENDED
            if (!follows(item) || (!now && !ended)) return@launch
            playNextEpisode(next)
        }
    }

    /**
     * Looks up the episode after [item] as it starts, for Up next, the next button and autoplay.
     */
    private fun lookUpNextJrwi(item: JrwiItem) {
        nextJob?.cancel()
        following = null
        nextJob = scope.launch {
            val found = whereToNext.following(item)
            if (!follows(item)) return@launch
            following = found
            sourceHasNext = found.next?.let(::playable) == true
            publish()
        }
    }

    private fun followingOf(item: JrwiItem): JrwiFollowing? = following?.takeIf {
        it.itemId == item.id
    }

    /** Asks whether to go on to the Rolled or the next episode, whatever versions they have. */
    private fun askWhereToNext(following: JrwiFollowing, timed: Boolean) =
        whereToNext.ask(
            rolled = following.after?.rolled?.takeIf(::playable)?.let(::optionOf),
            episode = following.next?.takeIf(::playable)?.let(::optionOf),
            nextRolled = following.after?.nextRolled == true,
            timed = timed,
            goOn = ::goOn,
        )

    private fun optionOf(item: JrwiItem): NextOption =
        NextOption(
            title = item.title,
            picture = jrwiDownloads.thumbnailUri(item.id) ?: item.thumbnail,
            watched = item.progress?.finished == true,
        )

    /** Goes on to what was [pick]ed at the end of a JRWI episode. */
    fun goOn(pick: NextPick) {
        val item = (source as? Source.Show)?.item ?: return
        val following = followingOf(item) ?: return
        val after = following.after
        val next =
            (if (pick == NextPick.ROLLED) after?.rolled else following.next)?.takeIf(::playable)
                ?: return
        whereToNext.close()
        if (pick == NextPick.ROLLED) after?.let(whereToNext::rolledPicked)
        loadJob?.cancel()
        loadJob = scope.launch { if (follows(item)) playNextEpisode(next) }
    }

    /** Whether the app is on screen, so the video player may open. */
    private fun inFront(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** An episode this player can go on to: its audio, or else its video's sound. */
    private fun playable(item: JrwiItem): Boolean = item.audio != null || item.video != null

    /**
     * Plays [next], a show's next episode, from where it was left, in the version it goes on in: a
     * downloaded one first, else the one picked in the settings (video unless changed). Its audio
     * plays here. Its video opens in the video player, which takes over, while the app is in front;
     * in the background, where Android doesn't let an app open a screen, its video's sound plays
     * here instead. A version Jellyfin or the archive doesn't have falls back to the other.
     */
    private suspend fun playNextEpisode(next: JrwiItem) {
        val version = showNext.versionFor(next) ?: return
        val audio = next.audio
        val video = next.video
        val episodeId = video?.let { showNext.videoEpisodeId(next) }
        if (audio != null && (version == JrwiNextVersion.AUDIO || episodeId == null)) {
            loadJrwi(audio.postId, fromStart = false, startAt = null)
            return
        }
        if (video == null || episodeId == null) return
        if (inFront()) {
            // The video player takes over, from the episode's own place
            stop()
            val intent =
                Intent(context, PlayerActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("itemId", episodeId.toString())
                    .putExtra("itemKind", BaseItemKind.EPISODE.serialName)
                    .putExtra("startFromBeginning", false)
            try {
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Timber.w(e, "Could not open the video player for the next episode")
            }
        }
        loadVideo(
            itemId = episodeId,
            kind = BaseItemKind.EPISODE,
            knownVideoId = video.youtubeId?.takeIf { video.isYoutube },
            positionMs = null,
            playlistId = null,
            fromStart = false,
            style = PlayerStyle.Jrwi(next.show),
        )
    }

    /** What's next isn't played on its own at the end of this one. */
    fun cancelUpNext() {
        upNextCancelledFor = _state.value.jrwiItem?.id ?: return
        publish()
    }

    /**
     * Up next's card on a JRWI episode: the first of the play queue, or else the show's next
     * episode, in this one's last seconds at the speed it plays.
     */
    private fun upNextCard(player: ExoPlayer, state: AudioState): UpNext? {
        val item = state.jrwiItem ?: return null
        if (upNextCancelledFor == item.id || sleep.stopsAtEnd) return null
        val seconds = player.upNextSeconds() ?: return null
        playQueue.queue.value.entries.firstOrNull()?.let { queued ->
            return UpNext(queued.title, seconds, queued.thumbUrl?.let(::queuePicture))
        }
        // Asks where to next at its end instead
        val following = followingOf(item)?.takeIf { it.after == null }
        val next = following?.next?.takeIf(::playable) ?: return null
        if (!appPreferences.getValue(appPreferences.autoplayFor(jrwi = true))) return null
        return UpNext(next.title, seconds, jrwiDownloads.thumbnailUri(next.id) ?: next.thumbnail)
    }

    /** The full address of a queued video's picture, which TubeArchivist gives as a path. */
    private fun queuePicture(path: String): String =
        if (path.startsWith("/") && !path.startsWith(PHONE_PICTURES)) taApi.baseUrl.orEmpty() + path
        else path

    /**
     * Goes on from a JRWI episode's video, the archiver's item [itemId], at [videoPositionMs]: in
     * the episode's audio at the same moment, from the phone when it's downloaded. When it isn't,
     * and the video is on the phone, the downloaded video's own sound plays rather than the audio
     * being streamed, as it does for an episode without audio: from its Jellyfin episode
     * [episodeId], whose TubeArchivist ID is [videoId] when it plays through TubeArchivist. The
     * video's sound is in the archiver's look too.
     */
    fun playJrwiFromVideo(
        itemId: Long,
        episodeId: UUID,
        videoPositionMs: Long,
        videoId: String? = null,
    ) {
        loadJob?.cancel()
        if (!_state.value.active) startLoading(PlayerStyle.Jrwi(show = null))
        loadJob = scope.launch { loadJrwiFromVideo(itemId, episodeId, videoPositionMs, videoId) }
    }

    /**
     * Goes on from a TubeArchivist video, [videoId] or the Jellyfin item [itemId], at [positionMs].
     * A JRWI episode that's only on YouTube, or handed over, goes on in its audio, as an archived
     * episode's video does, unless it plays from the playlist [playlistId], whose next videos then
     * follow its sound. [jrwiItemId] is its archiver item when the video player has it; otherwise
     * it's looked up.
     */
    fun playTaVideoSound(
        itemId: UUID,
        videoId: String,
        positionMs: Long,
        playlistId: String?,
        jrwiItemId: Long?,
    ) {
        if (playlistId != null) {
            playVideoSound(itemId, BaseItemKind.EPISODE, videoId, positionMs, playlistId)
            return
        }
        loadJob?.cancel()
        if (!_state.value.active) {
            startLoading(if (jrwiItemId != null) PlayerStyle.Jrwi(show = null) else PlayerStyle.App)
        }
        loadJob = scope.launch {
            val jrwiId = jrwiItemId ?: jrwiProgress.itemForYoutube(videoId)?.id
            if (jrwiId != null) {
                loadJrwiFromVideo(jrwiId, itemId, positionMs, videoId)
            } else {
                loadVideo(
                    itemId = itemId,
                    kind = BaseItemKind.EPISODE,
                    knownVideoId = videoId,
                    positionMs = positionMs,
                    playlistId = null,
                    fromStart = false,
                )
            }
        }
    }

    private suspend fun loadJrwiFromVideo(
        itemId: Long,
        episodeId: UUID,
        videoPositionMs: Long,
        videoId: String?,
    ) {
        val item =
            try {
                jrwiApi.getItem(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Without a connection, what was kept with a download of either version
                Timber.w(e, "Could not load JRWI item $itemId, trying the phone's copy")
                jrwiDownloads.savedItem(itemId)
                    ?: jrwiDownloads.savedVideoForEpisode(episodeId.toString())?.item
            }
        val audio = item?.audio
        val audioOnPhone = audio != null && jrwiDownloads.forAudio(audio.postId) != null
        if (item == null || audio == null || (!audioOnPhone && videoOnPhone(episodeId))) {
            loadVideo(
                itemId = episodeId,
                kind = BaseItemKind.EPISODE,
                knownVideoId = videoId,
                positionMs = videoPositionMs,
                playlistId = null,
                fromStart = false,
                style = PlayerStyle.Jrwi(item?.show),
            )
            return
        }
        val audioMs = (item.audioSeconds(videoPositionMs / 1000.0) * 1000).toLong()
        val player = exo
        if (player != null && _state.value.jrwiItem?.audio?.postId == audio.postId) {
            player.seekTo(audioMs)
            player.play()
        } else {
            loadJrwi(audio.postId, fromStart = false, startAt = audioMs)
        }
    }

    /**
     * Whether the Jellyfin episode [episodeId] is downloaded to the phone, its file still there.
     */
    private suspend fun videoOnPhone(episodeId: UUID): Boolean =
        try {
            repositories.get().getEpisode(episodeId).sources.any {
                it.type == FindroidSourceType.LOCAL &&
                    !it.path.endsWith(".download") &&
                    File(it.path).isFile
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not look up the episode $episodeId")
            false
        }

    /**
     * Plays the sound of the Jellyfin video [itemId], a movie or an episode ([kind]): from
     * [positionMs], or else where Jellyfin has it unless [fromStart]. A TubeArchivist video played
     * from the playlist [playlistId] has the playlist's next videos follow it. [videoId], its
     * TubeArchivist ID, is looked up when it's null.
     */
    fun playVideoSound(
        itemId: UUID,
        kind: BaseItemKind,
        videoId: String?,
        positionMs: Long?,
        playlistId: String?,
        fromStart: Boolean = false,
    ) {
        val player = exo
        val current = _state.value.video
        if (player != null && current != null && current.itemId == itemId) {
            when {
                fromStart -> player.seekTo(0)
                positionMs != null -> player.seekTo(positionMs)
            }
            player.play()
            return
        }
        loadJob?.cancel()
        loadJob = scope.launch {
            loadVideo(
                itemId = itemId,
                kind = kind,
                knownVideoId = videoId,
                positionMs = positionMs,
                playlistId = playlistId,
                fromStart = fromStart,
            )
        }
    }

    private suspend fun loadVideo(
        itemId: UUID,
        kind: BaseItemKind,
        knownVideoId: String?,
        positionMs: Long?,
        playlistId: String?,
        fromStart: Boolean,
        style: PlayerStyle = PlayerStyle.App,
    ) {
        startLoading(style)
        // Only the sound, converted by Jellyfin; a download plays from the phone
        val manager = playlistManagers.get().apply { quality = StreamQuality.AUDIO_ONLY }
        val loaded = playlistId?.let { loadPlaylist(it) }
        manager.setTubeArchivistPlaylist(loaded)
        val item =
            try {
                manager.getInitialItem(
                    itemId = itemId,
                    itemKind = kind,
                    startFromBeginning = fromStart,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the video $itemId")
                _state.update { it.copy(loading = false, error = e.localizedMessage ?: "") }
                return
            }
        if (item == null) {
            _state.update { it.copy(loading = false, error = "") }
            return
        }
        // A video that isn't in the playlist plays with its show's others instead
        val playlist = loaded?.playlist?.takeIf { manager.currentTaVideoId != null }
        source = Source.Videos(manager, kind, playlist)
        val startMs = if (fromStart) 0L else positionMs ?: item.playbackPosition
        startVideo(
            item,
            kind,
            knownVideoId ?: manager.currentTaVideoId,
            startMs,
            playlist,
            style = style,
        )
    }

    /** The playlist to play from, or null when neither TubeArchivist nor the phone has it. */
    private suspend fun loadPlaylist(playlistId: String): TaPlayablePlaylist? =
        try {
            taPlaylists.playable(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load playlist $playlistId, playing the video alone")
            null
        }

    /**
     * Starts one of the videos: the first, one after it in the playlist or show, or one from the
     * play queue. [playlist] is the TubeArchivist playlist it plays from, if it does. A JRWI
     * episode's sound has the archive's [style], as the video player has it; [findEpisode] corrects
     * it once the archive has said whether it is one.
     */
    private suspend fun startVideo(
        item: PlayerItem,
        kind: BaseItemKind,
        knownVideoId: String?,
        startMs: Long,
        playlist: TaPlaylist?,
        style: PlayerStyle,
        play: Boolean = true,
        watched: Boolean = false,
    ) {
        val details =
            try {
                val repository = repositories.get()
                if (kind == BaseItemKind.MOVIE) repository.getMovie(item.itemId)
                else repository.getEpisode(item.itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load ${item.itemId}")
                null
            }
        val videoId = knownVideoId ?: findVideoId(item.itemId)
        // Opened from its page while it waited in the play queue
        playQueue.started(itemId = item.itemId, videoId = videoId)
        val picture = details?.images?.let { it.primary ?: it.backdrop }?.toString()
        val subtitle = item.subtitle ?: (details as? FindroidEpisode)?.seriesName
        jellyfinStarted = false
        linkedJrwi = null
        loadedItem = item
        loadedPlaylist = playlist
        if (!fromQueue) sourceAt = item.itemId
        segments.start()
        val mediaItem =
            MediaItem.Builder()
                .setMediaId("video-audio-${item.itemId}")
                .setUri(item.mediaSourceUri)
                // Converted streams are HLS playlists
                .setMimeType(if (item.isTranscoded) MimeTypes.APPLICATION_M3U8 else null)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.name)
                        .setArtist(subtitle)
                        .setArtworkUri(picture?.toUri())
                        .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                        .build()
                )
                .build()
        _state.update {
            it.copy(
                episode = AudioEpisode.Video(item.itemId, kind, videoId, item.name, playlist?.id),
                subtitle = subtitle,
                picture = picture,
                style = style,
                loading = false,
                fromPhone = item.isLocal,
                error = null,
                ended = false,
                segment = null,
                linkedJrwiId = null,
                transcriptPostId = null,
                commentSource = videoId?.let { CommentSource.TubeArchivist(it) },
                chapters = item.chapters,
            )
        }
        if (!fromQueue) {
            sourceHasNext = (source as? Source.Videos)?.manager?.nextTaVideoId != null
        }
        start(mediaItem, startMs, watched = watched || details?.played == true, play = play)
        // Where the playlist is, for carrying on with it from Home
        if (playlist != null && videoId != null) {
            taPlaylistSessions.update(playlist.id, playlist.name, videoId)
        }
        val itemId = item.itemId
        scope.launch { findEpisode(itemId, videoId) }
        scope.launch { loadSegments(itemId, videoId) }
    }

    /** The video's TubeArchivist ID: kept with its download, or looked up in Jellyfin. */
    private suspend fun findVideoId(itemId: UUID): String? =
        taOfflineStore.videoIdForItem(itemId)
            ?: try {
                taJellyfinLookup.videoIdForItem(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not find the TubeArchivist video of $itemId")
                null
            }

    private fun isCurrent(itemId: UUID): Boolean = _state.value.video?.itemId == itemId

    /** The segments of a video to skip, as far as the video player's settings ask for them. */
    private suspend fun loadSegments(itemId: UUID, videoId: String?) {
        if (segments.rules.usesMediaSegments) {
            val found = segmentLoader.ofJellyfin(itemId)
            if (!isCurrent(itemId)) return
            segments.ofJellyfin = found
            if (!segments.isEmpty) restartTicking()
        }
        if (videoId == null || !segments.rules.usesSponsorBlock) return
        segmentLoader.ofTubeArchivist(videoId).collect {
            if (!isCurrent(itemId)) return@collect
            segments.ofTubeArchivist = it
            if (!segments.isEmpty) restartTicking()
        }
    }

    /** The archiver's item when the video is a JRWI episode's, as the video player looks it up. */
    private suspend fun findEpisode(itemId: UUID, videoId: String?) {
        try {
            val item =
                jrwiProgress.itemForEpisode(itemId)
                    // Before the copy kept with a download, which can be from before the episode
                    // had a transcript; that copy is for when the archive can't be reached
                    ?: videoId?.let { jrwiProgress.itemForYoutube(it) }
                    ?: jrwiDownloads.savedVideoForEpisode(itemId.toString())?.item?.takeIf {
                        jrwiApi.isConfigured
                    }
            // The YouTube upload of an episode whose members-only video is archived too: only its
            // lines, as its progress stays with that video
            val transcriptPost =
                item?.transcriptPost(audio = false)
                    ?: if (item == null) videoId?.let { jrwiProgress.transcriptPostForYoutube(it) }
                    else null
            if (isCurrent(itemId)) {
                linkedJrwi = item
                _state.update {
                    it.copy(
                        linkedJrwiId = item?.id,
                        style =
                            item?.let { jrwi -> PlayerStyle.Jrwi(jrwi.show) } ?: PlayerStyle.App,
                        // The video's own sound, so the lines timed for the video
                        transcriptPostId = transcriptPost,
                        commentSource =
                            item?.let { jrwi -> CommentSource.Jrwi.of(jrwi, audio = false) }
                                ?: it.commentSource,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look $itemId up in the JRWI archive")
        }
    }

    /** Skips the segment that's playing. */
    fun skipSegment() {
        val segment = _state.value.segment ?: return
        segments.skip(segment)
        _state.update { it.copy(segment = null) }
    }

    /**
     * Goes on to the first video of the play queue now, or else to the playlist's next video or the
     * JRWI show's next episode.
     */
    fun skipToNext() {
        val playing = _state.value.episode ?: return
        save(Save.LEAVE)
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!playQueued(playing) && _state.value.episode == playing) {
                goOnWithSource(ended = false)
            }
        }
    }

    /**
     * The playlist's next video, or the show's, as the video player plays them: on its own when one
     * [ended], unless that's turned off.
     */
    private fun playNext(source: Source.Videos, ended: Boolean) {
        val playing = _state.value.episode
        // A JRWI episode played from TubeArchivist follows JRWI's autoplay, as in the video player
        val autoplay = appPreferences.autoplayFor(jrwi = _state.value.linkedJrwiId != null)
        if (ended && !appPreferences.getValue(autoplay)) return
        loadJob?.cancel()
        loadJob = scope.launch {
            val next =
                try {
                    source.manager.getNextPlayerItem()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not load the next video")
                    null
                } ?: return@launch
            if (_state.value.episode != playing) return@launch
            source.manager.moveTo(next.itemId)
            queuedEntry = null
            startVideo(
                next,
                source.kind,
                source.manager.currentTaVideoId,
                next.playbackPosition,
                source.playlist,
                style = _state.value.style,
            )
        }
    }

    private fun forgetVideo() {
        source = null
        queuedEntry = null
        sourceAt = null
        loadedItem = null
        loadedPlaylist = null
        sourceHasNext = false
        linkedJrwi = null
        segments.start()
        jellyfinStarted = false
    }

    /**
     * What's loaded, when it plays from the phone, for the popup that offers to delete its download
     * once it has played; [offered] once it has been.
     */
    private class LoadedDownload(
        val jrwiItemId: Long?,
        val videoItemId: UUID?,
        val title: String,
        var offered: Boolean = false,
    )

    private var loadedDownload: LoadedDownload? = null

    // The watched rules, read as each episode or video loads: for the download question, and for
    // a TubeArchivist video's sound, while the app writes its marks itself
    @Volatile private var playedRules = PlayedRule.OWN

    /**
     * Offers to delete the download of what's loaded once it has played: [ended], or left where it
     * counts as watched ([PlayedRule]). Once for each time it's loaded.
     */
    private fun offerPlayedDownload(ended: Boolean) {
        val loaded = loadedDownload ?: return
        if (loaded.offered) return
        if (!ended) {
            val player = exo ?: return
            val jrwi = loaded.jrwiItemId != null
            if (!playedRules.watched(player.currentPosition, player.duration, jrwi)) return
        }
        loaded.offered = true
        loaded.jrwiItemId?.let { playedDownloads.playedJrwiAudio(it, loaded.title) }
        loaded.videoItemId?.let {
            playedDownloads.playedVideo(it, loaded.title, _state.value.linkedJrwiId)
        }
    }

    /**
     * Plays what's been set as the state's episode, [watched] before or not, or without [play] has
     * it wait where it starts.
     */
    private fun start(
        mediaItem: MediaItem,
        startMs: Long,
        watched: Boolean = false,
        play: Boolean = true,
    ) {
        val player = ensurePlayer()
        whereToNext.close()
        wayBack.close()
        nowPlaying()?.let { places.start(it.key, it.itemId, watched) }
        // What played before, left most of the way through
        offerPlayedDownload(ended = false)
        scope.launch { playedRules = PlayedRule.read(progressSync, jrwiApi) }
        loadedDownload =
            _state.value
                .takeIf { it.fromPhone }
                ?.let { state ->
                    LoadedDownload(
                        jrwiItemId = state.jrwiItem?.id,
                        videoItemId = state.video?.itemId,
                        title = state.episode?.title.orEmpty(),
                    )
                }
        // Wi-Fi kept awake only while a stream plays; a file on the phone needs just the processor
        val uri = mediaItem.localConfiguration?.uri
        val onPhone =
            uri != null && uri.scheme.let { it == null || it == "file" || it == "content" }
        player.setWakeMode(if (onPhone) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
        fromPhone = onPhone
        lastSaveMs = SystemClock.elapsedRealtime()
        pausedAtMs = null
        rememberLastPlayed()
        player.setPlaybackSpeed(_state.value.speed)
        if (!mediaSession.resumeWith(mediaItem, startMs)) {
            player.setMediaItem(mediaItem, startMs)
            player.prepare()
            player.playWhenReady = play
            if (play) mediaSession.startService()
        }
        updateHasNext()
        publish()
    }

    /** Kept for carrying on with it from Android's media controls once the app's closed. */
    private fun rememberLastPlayed() {
        val state = _state.value
        when (val episode = state.episode) {
            is AudioEpisode.Jrwi ->
                episode.item.audio?.postId?.let {
                    lastPlayed.set(LastPlayed.Jrwi(episode.title, state.subtitle, it))
                }
            is AudioEpisode.Video ->
                lastPlayed.set(
                    LastPlayed.Video(
                        title = episode.title,
                        subtitle = state.subtitle,
                        itemId = episode.itemId,
                        kind = episode.kind.serialName,
                        videoId = episode.videoId,
                    )
                )
            null -> Unit
        }
    }

    fun toggle() {
        val player = exo ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = exo ?: return
        player.seekTo(positionMs.coerceIn(0L, max(0L, player.duration)))
        publish()
    }

    /** Plays on from [positionMs], as a tap on a line of the transcript does. */
    fun playFrom(positionMs: Long) {
        val player = exo ?: return
        val duration = player.duration
        player.seekTo(if (duration > 0) positionMs.coerceIn(0L, duration) else max(0L, positionMs))
        player.play()
        publish()
    }

    /** Where it plays now, for following the transcript closer than the state's updates. */
    val positionNowMs: Long
        get() = exo?.currentPosition ?: _state.value.positionMs

    /** Back as far as the video player goes back. */
    fun skipBack() = skipBy(-backMs)

    /** Forward as far as the video player goes forward. */
    fun skipForward() = skipBy(forwardMs)

    private fun skipBy(ms: Long) {
        val player = exo ?: return
        seekTo(player.currentPosition + ms)
    }

    /** The speed, kept for the next episode too. */
    fun setSpeed(speed: Float) {
        val value = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        prefs.edit().putFloat(SPEED, value).apply()
        exo?.setPlaybackSpeed(value)
        _state.update { it.copy(speed = value) }
        mediaSession.updateButtons()
    }

    /**
     * Has what was playing keep its place and stop, and shows the player as loading, in [style],
     * from this moment on, so it can be opened while what it plays is still being looked up.
     */
    private fun startLoading(style: PlayerStyle) {
        if (_state.value.episode != null) save(Save.LEAVE)
        forgetVideo()
        whereToNext.close()
        _state.update { loadingState(style) }
        exo?.pause()
    }

    /** What it shows while something loads, with the speed and the sleep timer as they are. */
    private fun loadingState(style: PlayerStyle) =
        AudioState(
            loading = true,
            style = style,
            speed = savedSpeed(),
            sleep = sleep.timer.value,
        )

    // The sleep timer of what was closed for the video
    private var sleepForVideo: RunningSleep? = null

    /** The sleep timer that was on as the video took over a moment ago, to go on in it. */
    fun takeSleepForVideo(): RunningSleep? {
        val running = sleepForVideo
        sleepForVideo = null
        // Not if the video never opened, and this is another one
        return running?.takeIf { SystemClock.elapsedRealtime() - it.leftAtMs < FOR_VIDEO_MS }
    }

    /**
     * Pauses and closes the player once its place is saved, also on the video, so the video can go
     * on from here, with the sleep timer ([takeSleepForVideo]). Gives where it was, in
     * milliseconds.
     */
    suspend fun closeForVideo(): Long? {
        val player = exo ?: return null
        val position = player.currentPosition
        // Saved once, as left, rather than as paused first
        player.removeListener(listener)
        player.pause()
        save(Save.LEAVE)?.join()
        sleepForVideo = rewind.handOver()
        stop(keepPlace = false)
        return position
    }

    /**
     * Stops and closes the player, keeping the episode's place unless [keepPlace] is false. With
     * nothing left to carry on with, the card Android keeps of it is taken down too.
     */
    fun stop(keepPlace: Boolean = true) {
        offerPlayedDownload(ended = false)
        loadedDownload = null
        loadJob?.cancel()
        whereToNext.close()
        if (keepPlace) save(Save.LEAVE)
        sleep.cancel()
        tickJob?.cancel()
        mediaSession.close()
        releasePlayer()
        forgetVideo()
        mediaSession.stopService()
        _state.update { AudioState(speed = it.speed) }
    }

    /**
     * What the app can do itself about leftover cards in Android's media controls, for Settings:
     * closes this player, forgets what played last so nothing offers to carry on with it, and
     * cancels what's left of the app's media notifications when no video player is open either. A
     * card Android keeps for carrying on goes only when the app is force stopped, which Settings
     * leaves to the user.
     */
    fun clearMediaControls() {
        lastPlayed.forget()
        stop()
        if (PlaybackService.currentSession == null) MediaLeftovers.cancel(context)
    }

    private fun ensurePlayer(): ExoPlayer =
        exo
            ?: audioExoPlayer(context, appPreferences).also {
                // First, as this one can start something else at the end of a video
                it.addListener(rewind)
                it.addListener(listener)
                exo = it
                places.renew()
                mediaSession.open(it)
            }

    private fun releasePlayer() {
        exo?.removeListener(rewind)
        exo?.removeListener(listener)
        exo?.release()
        exo = null
    }

    /** Jellyfin hears that a video started, once it plays. */
    private fun tellJellyfinStarted() {
        val itemId = _state.value.video?.itemId ?: return
        if (jellyfinStarted) return
        jellyfinStarted = true
        scope.launch {
            try {
                repositories.get().postPlaybackStart(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not tell Jellyfin playback started")
            }
        }
    }

    /**
     * Reads the player's position often while it plays, saves it every 15 seconds, and skips or
     * offers to skip segments. With no page showing the player and no segments to skip, such as
     * with the screen off, it only wakes to save, so the phone can sleep in between, and goes back
     * to reading often as soon as a page shows it again.
     */
    private fun startTicking() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                publish()
                val player = exo ?: break
                if (!player.isPlaying) break
                checkSegment()
                val now = SystemClock.elapsedRealtime()
                if (now - lastSaveMs >= SAVE_EVERY_MS) save(Save.TICK)
                if (!segments.isEmpty || _state.subscriptionCount.value > 0) {
                    delay(TICK_MS)
                } else {
                    withTimeoutOrNull(SAVE_EVERY_MS) { _state.subscriptionCount.first { it > 0 } }
                }
            }
        }
    }

    /** Reads often again from now, such as once a video's segments are known. */
    private fun restartTicking() {
        if (tickJob?.isActive != true) return
        tickJob?.cancel()
        tickJob = null
        startTicking()
    }

    /**
     * Skips the segment playing now, or shows the button for it, as the video player's settings
     * say. This player has no small window.
     */
    private fun checkSegment() {
        val offered = segments.skipOrOffer(inPip = false)
        if (_state.value.segment != offered) _state.update { it.copy(segment = offered) }
    }

    private fun publish() {
        val player = exo
        _state.update {
            if (player == null) it
            else
                it.copy(
                    playing = player.isPlaying,
                    buffering = player.playbackState == Player.STATE_BUFFERING,
                    ended = player.playbackState == Player.STATE_ENDED,
                    positionMs = player.currentPosition,
                    durationMs = max(0L, player.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0L),
                    upNext = upNextCard(player, it),
                )
        }
    }

    /** Why the place is saved: a regular save, a pause, the episode left, or its end. */
    private enum class Save {
        TICK,
        PAUSE,
        LEAVE,
        END,
    }

    /**
     * Saves where it is, as the other players do. A JRWI episode's goes to the archiver every time,
     * and when it's paused or left also to its video. A video's goes to Jellyfin, to TubeArchivist
     * for one of its videos, and to the archive for a JRWI episode's video. Where it counts as
     * watched is the coordinator's rule for TubeArchivist videos while there is one ([PlayedRule]).
     */
    private fun save(kind: Save): Job? {
        // What it's leaving to go back into something before is put back itself
        if (rewind.going) return null
        val player = exo ?: return null
        val playing = nowPlaying() ?: return null
        val place =
            Place(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 },
                standing = !player.isPlaying,
                leaving = kind == Save.LEAVE || kind == Save.END,
                // Before its end the servers decide from the place whether it's watched
                finished = kind == Save.END,
            )
        val now = SystemClock.elapsedRealtime()
        lastSaveMs = now
        // A JRWI episode on the phone with nothing showing it: the regular saves are kept on the
        // phone, and one goes to the archiver every couple of minutes, so the radio can rest
        val item = playing.episode
        if (
            item != null &&
                playing.audio &&
                kind == Save.TICK &&
                fromPhone &&
                _state.subscriptionCount.value == 0 &&
                now - lastSentMs < SEND_EVERY_MS &&
                !playedRules.watched(place.positionMs, place.durationMs ?: 0L, jrwi = false)
        ) {
            jrwiProgress.audioKept(
                item,
                place.positionMs / 1000.0,
                place.durationMs?.div(1000.0),
                places.playerId,
            )
            return null
        }
        lastSentMs = now
        return scope.launch {
            // Saved even when the player is closed meanwhile
            withContext(NonCancellable) { places.save(playing, place) }
        }
    }

    private fun savedSpeed(): Float = prefs.getFloat(SPEED, 1f)

    companion object {
        /** Set on the app's activity by the notification, to open the player. */
        const val EXTRA_OPEN_AUDIO_PLAYER = "openAudioPlayer"

        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 3f

        // Kept from when it only played JRWI audio, so the speed set then stays
        private const val PREFS = "jrwi_audio"
        private const val SPEED = "speed"

        private const val SAVE_EVERY_MS = 15_000L
        // How often a save goes to the archiver while an episode on the phone plays unseen
        private const val SEND_EVERY_MS = 120_000L
        private const val TICK_MS = 250L
        private const val REWIND_AFTER_PAUSE_MS = 60_000L
        private const val REWIND_MS = 5_000L
        // A saved place further than this from the player's is taken over
        private const val RESYNC_MS = 3_000L
        // How long the video may take to open after this closed for it
        private const val FOR_VIDEO_MS = 30_000L
    }
}
