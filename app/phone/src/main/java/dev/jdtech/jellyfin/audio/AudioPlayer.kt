package dev.jdtech.jellyfin.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.MainActivity
import dev.jdtech.jellyfin.MediaButtons
import dev.jdtech.jellyfin.PlaybackService
import dev.jdtech.jellyfin.PlayerActivity
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.jrwi.JrwiAfterEpisode
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.jrwi.openImage
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.LastPlayed
import dev.jdtech.jellyfin.player.local.domain.OpusHeaderRenderersFactory
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.offlineAwareMediaSources
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.progress.PlayedRule
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.repository.WatchedAgain
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.thumbs.KeptPictures
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlayablePlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

/** What the audio player has loaded. */
sealed interface AudioEpisode {
    val title: String

    /** A JRWI episode's audio, from the archiver or its download. */
    data class Jrwi(val item: JrwiItem) : AudioEpisode {
        override val title: String
            get() = item.title
    }

    /**
     * The sound of a video in Jellyfin, a movie or an episode ([kind]). [videoId] is its
     * TubeArchivist video when it's one, which keeps its place too. [playlistId] is the
     * TubeArchivist playlist it was played from, whose other videos follow it.
     */
    data class Video(
        val itemId: UUID,
        val kind: BaseItemKind,
        val videoId: String?,
        override val title: String,
        val playlistId: String?,
    ) : AudioEpisode
}

/**
 * A segment of a video to skip, in the player's milliseconds: a SponsorBlock one with its
 * [category], such as sponsor, or one of Jellyfin's media segments with its [type], such as INTRO.
 */
data class AudioSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String? = null,
    val type: String? = null,
)

/** What the audio player is playing, and how. */
data class AudioState(
    val episode: AudioEpisode? = null,
    /** Under the title: the JRWI show, or the video's channel or show. */
    val subtitle: String? = null,
    /** The episode's picture: an archiver path, a Jellyfin image, or the phone's copy. */
    val picture: String? = null,
    /** A video's sound, shown in the app's own colours rather than the archiver's. */
    val appLook: Boolean = false,
    val loading: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val sleep: AudioSleep? = null,
    /** Played from the copy on the phone. */
    val fromPhone: Boolean = false,
    val error: String? = null,
    /** A segment playing now, which a button skips. */
    val segment: AudioSegment? = null,
    /**
     * Something waits in the play queue, the playlist has a video after this one, or the JRWI show
     * an episode with audio.
     */
    val hasNext: Boolean = false,
    /** The show's next episode, in the last seconds of this one when it's going to play on. */
    val upNext: AudioUpNext? = null,
    /**
     * Once an episode with a Just Rolled With It about it has ended: where to go next, asked for a
     * few seconds before the setting's choice plays.
     */
    val afterChoice: AudioAfterChoice? = null,
    /** The archiver's item of a JRWI episode whose video's sound this is, whose page it has. */
    val linkedJrwiId: Long? = null,
    /**
     * The post whose transcript follows what plays, timed in its timeline: a JRWI episode's audio,
     * or the video of the JRWI episode whose sound this is. Null without a transcript (v0.23).
     */
    val transcriptPostId: Long? = null,
    /** The chapters of the video whose sound this is, to name while the bar is dragged. */
    val chapters: List<PlayerChapter> = emptyList(),
) {
    /** Something is loaded, playing or not, which the mini player shows. */
    val active: Boolean
        get() = episode != null || loading

    val jrwiItem: JrwiItem?
        get() = (episode as? AudioEpisode.Jrwi)?.item

    val video: AudioEpisode.Video?
        get() = episode as? AudioEpisode.Video
}

/** The episode that plays next, as the video player's Up next card shows it. */
data class AudioUpNext(val title: String, val picture: String?, val secondsLeft: Int)

/**
 * Where to go once an episode a Just Rolled With It is about has ended: the Rolled ([rolledTitle],
 * already watched when [rolledWatched]), or the next episode ([nextTitle], null after the show's
 * last). [rolledFirst] is what plays when [secondsLeft] runs out.
 */
data class AudioAfterChoice(
    /** Null after the last Rolled in its tab, when only the next episode is offered. */
    val rolledTitle: String?,
    val rolledPicture: String?,
    val rolledWatched: Boolean,
    val nextTitle: String?,
    val nextPicture: String?,
    val rolledFirst: Boolean,
    /** Null with autoplay off: nothing plays until one is picked. */
    val secondsLeft: Int?,
    /** What ended was a Rolled itself, and the one offered is the next in its tab. */
    val nextRolled: Boolean = false,
)

/** A sleep timer: pausing at a time, or at the end of the episode. */
data class AudioSleep(val endsAtMs: Long? = null, val atEnd: Boolean = false)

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
    // Online or offline as it is at the time, so asked for each time
    private val repositories: Provider<JellyfinRepository>,
    private val playlistManagers: Provider<PlaylistManager>,
    private val lastPlayed: LastPlayed,
    private val playedDownloads: PlayedDownloads,
    private val keptPictures: KeptPictures,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(AudioState(speed = savedSpeed()))
    val state: StateFlow<AudioState> = _state.asStateFlow()

    private var exo: ExoPlayer? = null

    // This player, as the archive's saves name it (v0.33): new each time the player is built
    private var jrwiPlayerId = UUID.randomUUID().toString()

    /** The session for the notification and Bluetooth controls, while something is loaded. */
    var session: MediaLibraryService.MediaLibrarySession? = null
        private set

    /**
     * Set while Android's media controls, headphones or the car carry on with what played last
     * after the app was closed: the next start hands its item to the session, which plays it.
     */
    private var resuming: CompletableDeferred<Pair<MediaItem, Long>>? = null

    /**
     * The session for carrying on with what played last, when the app was closed and Android asks
     * to play: the player is made without anything in it, and [resumeLast] fills it.
     */
    fun sessionForResumption(): MediaLibraryService.MediaLibrarySession? {
        session?.let {
            return it
        }
        if (lastPlayed.get() == null) return null
        ensurePlayer()
        return session
    }

    /**
     * The session to give Android's media controls, headphones or the car when they ask for one.
     *
     * When Android's media controls make a card, they ask whether the app can carry on with what
     * played; when they can, the card stays once its player closes. A session made only for being
     * asked that, with nothing to carry on with any more, is let go of here and none is given, so
     * the cards made from now on go when their player closes rather than staying with a play that
     * does nothing.
     */
    fun sessionToOffer(): MediaLibraryService.MediaLibrarySession? {
        val current = session ?: return sessionForResumption()
        if (holdsSomething() || lastPlayed.get() != null) return current
        releaseEmptySession()
        return null
    }

    /** Whether the player has, or is getting, something to play, rather than only a session. */
    private fun holdsSomething(): Boolean =
        _state.value.active ||
            exo?.currentMediaItem != null ||
            loadJob?.isActive == true ||
            resuming != null

    private fun releaseEmptySession() {
        session?.release()
        session = null
        exo?.removeListener(listener)
        exo?.release()
        exo = null
    }

    /**
     * Loads what played last, in either player, as its sound: a JRWI episode's audio, or a video's
     * sound from where it was left. Its item and place go to the session, which plays it.
     */
    private fun resumeLast(): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        val last = lastPlayed.get()
        if (last == null) {
            future.setException(IllegalStateException("Nothing played yet"))
            return future
        }
        val waiting = CompletableDeferred<Pair<MediaItem, Long>>()
        resuming = waiting
        scope.launch {
            try {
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
                val (item, startMs) = withTimeout(RESUME_TIMEOUT_MS) { waiting.await() }
                future.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, startMs))
            } catch (e: Exception) {
                Timber.w(e, "Could not carry on with what played last")
                future.setException(e)
            } finally {
                if (resuming === waiting) resuming = null
            }
        }
        return future
    }

    /** What played last, named for Android's media controls after a restart, without loading it. */
    private fun lastPlayedPreview(): MediaSession.MediaItemsWithStartPosition? {
        val last = lastPlayed.get() ?: return null
        val item =
            MediaItem.Builder()
                .setMediaId("last-played")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(last.title)
                        .setArtist(last.subtitle)
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .build()
                )
                .build()
        return MediaSession.MediaItemsWithStartPosition(listOf(item), 0, C.TIME_UNSET)
    }

    /** The media controls' buttons: skipping by the player's steps, and its speed. */
    private fun mediaButtons(): List<CommandButton> =
        listOf(
            MediaButtons.skipBack(backMs),
            MediaButtons.skipForward(forwardMs),
            MediaButtons.speed(_state.value.speed),
        )

    private val sessionCallback =
        object : MediaLibraryService.MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult =
                MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                            .buildUpon()
                            .add(MediaButtons.SPEED)
                            .build()
                    )
                    .build()

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == MediaButtons.SPEED.customAction) {
                    setSpeed(MediaButtons.nextSpeed(_state.value.speed))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }

            // Other apps on the phone (media controls, the car, headphones) can control what
            // plays, but not hand the player addresses of their own to play
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFailedFuture(UnsupportedOperationException())

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                isForPlayback: Boolean,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                if (isForPlayback) return resumeLast()
                return lastPlayedPreview()?.let { Futures.immediateFuture(it) }
                    ?: Futures.immediateFailedFuture(IllegalStateException("Nothing played yet"))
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

    /** The episode after the JRWI episode loaded, by its ID, once looked up; null at the end. */
    private var nextJrwi: Pair<Long, JrwiItem?>? = null
    private var nextJob: Job? = null

    /** The JRWI episode whose Up next was cancelled, so it stops at its end. */
    private var upNextCancelledFor: Long? = null

    /**
     * The Just Rolled With It to offer once the JRWI episode loaded ends, by its ID, once known.
     */
    private var rolledAfter: Pair<Long, JrwiAfterEpisode?>? = null

    /**
     * A Just Rolled With It played after an episode, by its ID, and the episode to go on to after
     * it, which is the one after that episode, not after the Rolled in its own tab.
     */
    private var afterRolled: Pair<Long, JrwiItem?>? = null
    private var choiceJob: Job? = null

    /**
     * Where this player last told the archive, TubeArchivist and Jellyfin the episode [key] was,
     * for each that took it, so a place another device saved since can be told from its own.
     */
    private class SavedPlaces(val key: Any) {
        var jrwiMs: Long? = null
        var taMs: Long? = null
        var jellyfinMs: Long? = null
    }

    private var savedPlaces: SavedPlaces? = null
    private var catchUpJob: Job? = null
    private var wentToBackground = false

    init {
        scope.launch {
            playQueue.queue.collect {
                updateHasNext()
                publish()
            }
        }
        // Back in the app: another device may have saved a newer place meanwhile. Watched from the
        // main thread, which the app's lifecycle needs, wherever this is first made
        scope.launch {
            ProcessLifecycleOwner.get()
                .lifecycle
                .addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) {
                            if (!wentToBackground) return
                            wentToBackground = false
                            catchUpWithServer()
                        }

                        override fun onStop(owner: LifecycleOwner) {
                            wentToBackground = true
                        }
                    }
                )
        }
    }

    // An episode's own key, the same for its saves however often its state changes
    private fun placeKey(episode: AudioEpisode): Any =
        when (episode) {
            is AudioEpisode.Jrwi -> "jrwi:${episode.item.id}"
            is AudioEpisode.Video -> "video:${episode.itemId}"
        }

    private fun savedPlacesFor(episode: AudioEpisode): SavedPlaces {
        val key = placeKey(episode)
        return savedPlaces?.takeIf { it.key == key } ?: SavedPlaces(key).also { savedPlaces = it }
    }

    /**
     * Back in the app: when another device saved a newer place for the episode since this player
     * last saved its own, goes there, and says so, as the video player does. Nothing changes while
     * it plays, as this player is then the one saving.
     */
    fun catchUpWithServer() {
        val player = exo ?: return
        val episode = _state.value.episode ?: return
        if (player.isPlaying || _state.value.loading) return
        catchUpJob?.cancel()
        catchUpJob = scope.launch {
            // Finished on another device meanwhile: nothing left to listen to here
            val finished =
                try {
                    withTimeoutOrNull(CATCH_UP_TIMEOUT_MS) { finishedElsewhere(episode) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not check whether it was finished elsewhere")
                    null
                }
            if (finished == true) {
                val current = exo
                val now = _state.value.episode
                if (current == null || current.isPlaying || now == null) return@launch
                if (placeKey(now) != placeKey(episode)) return@launch
                // Its older place isn't saved over the finished one
                stop(keepPlace = false)
                Toast.makeText(
                        context,
                        context.getString(PlayerR.string.player_finished_elsewhere),
                        Toast.LENGTH_LONG,
                    )
                    .show()
                return@launch
            }
            val newer =
                try {
                    withTimeoutOrNull(CATCH_UP_TIMEOUT_MS) { newerElsewhere(episode) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not check for a newer place")
                    null
                } ?: return@launch
            val current = exo ?: return@launch
            val now = _state.value.episode ?: return@launch
            if (placeKey(now) != placeKey(episode) || current.isPlaying) return@launch
            current.seekTo(newer)
            Toast.makeText(
                    context,
                    context.getString(
                        PlayerR.string.player_caught_up,
                        DateUtils.formatElapsedTime(newer / 1000),
                    ),
                    Toast.LENGTH_LONG,
                )
                .show()
        }
    }

    /**
     * Where another device left the episode, when it's more than a few seconds from where this
     * player last saved it there: the archive's place for JRWI audio and a JRWI episode's video,
     * TubeArchivist's for one of its videos, Jellyfin's for the rest. Null when this player saved
     * nothing there yet, the episode was finished elsewhere, or the server's place is the start.
     */
    private suspend fun newerElsewhere(episode: AudioEpisode): Long? {
        val saved = savedPlaces?.takeIf { it.key == placeKey(episode) } ?: return null
        when (episode) {
            is AudioEpisode.Jrwi -> {
                val mine = saved.jrwiMs ?: return null
                val progress = jrwiProgress.progress(episode.item, audio = true) ?: return null
                if (progress.finished) return null
                return movedFrom(mine, (progress.position * 1000).toLong())
            }
            is AudioEpisode.Video -> {
                val linked = linkedJrwi
                if (linked != null) {
                    val mine = saved.jrwiMs ?: return null
                    val progress = jrwiProgress.progress(linked, audio = false) ?: return null
                    if (progress.finished) return null
                    return movedFrom(mine, (progress.position * 1000).toLong())
                }
                val videoId = episode.videoId
                if (videoId != null && taApi.isConfigured) {
                    val mine = saved.taMs ?: return null
                    val position = taApi.getVideo(videoId).player?.position ?: return null
                    return movedFrom(mine, (position * 1000).toLong())
                }
                val mine = saved.jellyfinMs ?: return null
                val item = repositories.get().getItem(episode.itemId) ?: return null
                return movedFrom(mine, item.playbackPositionTicks / TICKS_PER_MS)
            }
        }
    }

    /**
     * Whether another device or player finished the archive's episode after this player last saved
     * a place in it. Only for the archive's episodes (JRWI audio, and a JRWI episode's video),
     * whose saves say which player made them, and only once this player has saved there.
     */
    private suspend fun finishedElsewhere(episode: AudioEpisode): Boolean {
        val saved = savedPlaces?.takeIf { it.key == placeKey(episode) } ?: return false
        if (saved.jrwiMs == null) return false
        val progress =
            when (episode) {
                is AudioEpisode.Jrwi -> jrwiProgress.progress(episode.item, audio = true)
                is AudioEpisode.Video ->
                    linkedJrwi?.let { jrwiProgress.progress(it, audio = false) }
            } ?: return false
        return progress.finished && progress.player != jrwiPlayerId
    }

    private fun movedFrom(savedMs: Long, serverMs: Long): Long? = serverMs.takeIf {
        it > 0 && abs(it - savedMs) > CATCH_UP_TOLERANCE_MS
    }

    // Whether the player may hand the sound to the phone's audio chip, until that once fails
    private var offloading = false

    // Whether what plays is a file on the phone, and when a save last went out
    private var fromPhone = false
    private var lastSentMs = 0L
    private var sleepJob: Job? = null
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

    /** Whether a video of the play queue plays now, rather than the source's own. */
    private var fromQueue = false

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

    /** Takes the watched mark off a video's sound played again. */
    private val watchedAgain = WatchedAgain(taApi, progressSync)

    private var segments: List<AudioSegment> = emptyList()
    private var segmentRules = SegmentRules()
    private var skippedSegment: AudioSegment? = null

    /** The video player's settings for skipping segments, read when a video starts. */
    private data class SegmentRules(
        val sponsorBlock: String = SPONSORBLOCK_OFF,
        val button: Boolean = false,
        val buttonTypes: Set<String> = emptySet(),
        val auto: Boolean = false,
        val autoTypes: Set<String> = emptySet(),
        val autoMode: String = Constants.PlayerMediaSegmentsAutoSkip.ALWAYS,
    ) {
        /** Jellyfin's media segments are only looked up when something is done with them. */
        val usesMediaSegments: Boolean
            get() = button || auto

        fun skipsOnItsOwn(segment: AudioSegment): Boolean =
            if (segment.category != null) {
                sponsorBlock == SPONSORBLOCK_AUTO
            } else {
                // Set to skip only in the small window, which this player hasn't, it isn't
                auto &&
                    segment.type?.let { it in autoTypes } == true &&
                    autoMode == Constants.PlayerMediaSegmentsAutoSkip.ALWAYS
            }

        fun showsButton(segment: AudioSegment): Boolean =
            if (segment.category != null) sponsorBlock != SPONSORBLOCK_OFF
            else button && segment.type?.let { it in buttonTypes } == true
    }

    private val listener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val player = exo ?: return
                if (isPlaying) {
                    pausedAtMs = null
                    startTicking()
                    tellJellyfinStarted()
                    // Each time it plays, the service holds the session again: after a long pause
                    // Android can end the service while the player is kept, and playing again
                    // from the app or a button didn't bring it back, so the media controls showed
                    // it paused and, without the service in the foreground, Android cut the sound
                    // off a little later
                    startService()
                } else if (player.playbackState != Player.STATE_ENDED) {
                    // Paused: saved, and handed to the video at the same moment
                    pausedAtMs = SystemClock.elapsedRealtime()
                    save(Save.PAUSE)
                }
                publish()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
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
                val player = exo
                // A phone that said its audio chip could play this and then couldn't: once more
                // the usual way, from the same place
                if (player != null && offloading && error.errorCode in AUDIO_TRACK_ERRORS) {
                    Timber.w(error, "Audio offload failed, playing without it")
                    offloading = false
                    player.trackSelectionParameters =
                        player.trackSelectionParameters
                            .buildUpon()
                            .setAudioOffloadPreferences(AudioOffloadPreferences.DEFAULT)
                            .build()
                    player.prepare()
                    return
                }
                _state.update { it.copy(error = error.localizedMessage) }
            }
        }

    /** What follows once something has played to its end. */
    private fun goOnAfterEnd() {
        if (_state.value.sleep?.atEnd == true) {
            cancelSleep()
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
            fromQueue = true
            startVideo(
                item = queued.item,
                kind = queued.kind,
                knownVideoId = entry.videoId,
                startMs = queued.item.playbackPosition,
                playlist = null,
                appLook = true,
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
                val autoplay = appPreferences.getValue(appPreferences.playerAutoplayJrwi)
                val rolled = rolledAfter?.takeIf { it.first == item.id }?.second
                if (ended && rolled != null) {
                    // Asked first when a Rolled about it is meant to be watched now; with
                    // autoplay off too, only without the seconds running out
                    offerAfterChoice(item, rolled, timed = autoplay)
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
        loadJob = scope.launch { loadJrwi(postId, fromStart, startMs) }
    }

    private suspend fun loadJrwi(postId: Long, fromStart: Boolean, startAt: Long?) {
        // What was playing keeps its place, and stops while this loads
        if (_state.value.episode != null) save(Save.LEAVE)
        forgetVideo()
        _state.update { AudioState(loading = true, speed = it.speed, sleep = it.sleep) }
        exo?.pause()
        val download = jrwiDownloads.forAudio(postId)
        val item =
            try {
                jrwiApi.getItem(postId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Without a connection, what was kept with the download
                download?.let { jrwiDownloads.savedItem(it.itemId) }
                    ?: run {
                        Timber.w(e, "Could not load JRWI audio $postId")
                        _state.update { it.copy(loading = false, error = e.localizedMessage ?: "") }
                        return
                    }
            }
        val audio = item.audio
        val file = download?.let { jrwiDownloads.audioFile(it.itemId) }?.takeIf { it.exists() }
        val url = file?.let { Uri.fromFile(it).toString() } ?: jrwiApi.fileUrlWithToken(audio?.url)
        if (audio == null || url == null) {
            _state.update { it.copy(loading = false, error = "") }
            return
        }
        val startMs =
            startAt
                ?: run {
                    val progress =
                        if (fromStart) null else jrwiProgress.progress(item, audio = true)
                    ((progress?.takeIf { !it.finished }?.position ?: 0.0) * 1000).toLong()
                }
        val showName = jrwiProgress.showNameOrNull(item.show) ?: download?.showName
        // The show's picture for audio players where the archive has one (v0.37), as the site's
        // pictures for audio posts are small. A download keeps it on the phone; one made before
        // it was kept, or before the picture changed, keeps it now when the archiver answers
        val audioImage = item.audio?.image
        val keptAudioImage = download?.let { kept ->
            if (audioImage != null) {
                // Waited for briefly, so a slow connection doesn't hold the audio up; it's
                // kept for next time if it comes later
                val keeping =
                    scope.async(Dispatchers.IO) {
                        try {
                            jrwiDownloads.keepAudioImage(kept.itemId, audioImage) {
                                jrwiApi.openImage(it)
                            }
                        } catch (e: IOException) {
                            Timber.w(e, "Could not keep the audio picture of ${kept.itemId}")
                            false
                        }
                    }
                withTimeoutOrNull(AUDIO_IMAGE_WAIT_MS) { keeping.await() }
            }
            jrwiDownloads.audioImageFile(kept.itemId)
        }
        val localPicture =
            keptAudioImage
                ?: download?.let { jrwiDownloads.thumbnailFile(it.itemId) }?.takeIf { it.exists() }
        val online = audioImage ?: item.thumbnail
        val picture = localPicture?.let { Uri.fromFile(it).toString() } ?: online
        // Without the token: the session shares this address with other apps' media controls, and
        // its picture loader adds the token in the app
        val artwork = localPicture?.let { Uri.fromFile(it) } ?: jrwiApi.fileUrl(online)?.toUri()
        val mediaItem =
            MediaItem.Builder()
                .setMediaId("jrwi-audio-${audio.postId}")
                .setUri(url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.title)
                        .setArtist(showName)
                        .setAlbumTitle(JRWI_ALBUM)
                        .setArtworkUri(artwork)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                        .build()
                )
                .build()
        upNextCancelledFor = null
        choiceJob?.cancel()
        source = Source.Show(item)
        _state.update {
            it.copy(
                afterChoice = null,
                episode = AudioEpisode.Jrwi(item),
                // The archive has no chapters
                chapters = emptyList(),
                subtitle = showName,
                picture = picture,
                loading = false,
                fromPhone = file != null,
                error = null,
                ended = false,
                transcriptPostId = item.transcriptPost(audio = true),
            )
        }
        lookUpNextJrwi(item)
        start(mediaItem, startMs)
    }

    /**
     * Plays the audio of the episode after [item] in its show, once [item] has ended, or [now],
     * from Up next or the next button, unless something else was started meanwhile. It stops at the
     * show's end, and before an episode without audio.
     */
    private fun playNextJrwi(item: JrwiItem, now: Boolean = false) {
        loadJob?.cancel()
        loadJob = scope.launch {
            val known = nextJrwi?.takeIf { it.first == item.id }
            val next = if (known != null) known.second else showNext.after(item, video = false)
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
        nextJrwi = null
        rolledAfter = null
        nextJob = scope.launch {
            // A Rolled played after an episode goes on to that episode's next one
            val afterThis = afterRolled?.takeIf { it.first == item.id }
            // At the end of a Rolled: the next Rolled, or the episode after those it's about
            val rolled =
                if (item.covers.isNotEmpty()) {
                    showNext.afterRolled(item, video = false, episodeAfter = afterThis?.second)
                } else if (afterThis != null) null else showNext.rolledAfter(item, video = false)
            val next = afterThis?.second ?: rolled?.next ?: showNext.after(item, video = false)
            if (!follows(item)) return@launch
            rolledAfter = item.id to rolled
            nextJrwi = item.id to next
            sourceHasNext = next != null && playable(next)
            publish()
        }
    }

    /**
     * Asks, for a few seconds, whether to watch the Rolled or go on to the next episode, then plays
     * what the setting picks.
     */
    private fun offerAfterChoice(item: JrwiItem, after: JrwiAfterEpisode, timed: Boolean) {
        choiceJob?.cancel()
        val next = after.next?.takeIf(::playable)
        // Whatever versions it has, as an episode: most are audio, some only a video
        val rolled = after.rolled?.takeIf(::playable)
        if (rolled == null && next == null) return
        val setting =
            if (after.nextRolled) appPreferences.playerAtRolledEnd
            else appPreferences.playerAfterRolled
        val rolledFirst =
            rolled != null && (next == null || appPreferences.getValue(setting) == "rolled")
        choiceJob = scope.launch {
            // Without autoplay it waits for an answer: asked once, with no seconds
            val countdown = if (timed) (AFTER_CHOICE_SECONDS downTo 1).toList() else listOf(null)
            for (left in countdown) {
                _state.update {
                    it.copy(
                        afterChoice =
                            AudioAfterChoice(
                                rolledTitle = rolled?.title,
                                rolledPicture =
                                    rolled?.let { r ->
                                        jrwiDownloads.thumbnailUri(r.id) ?: r.thumbnail
                                    },
                                rolledWatched = rolled?.progress?.finished == true,
                                nextTitle = next?.title,
                                nextPicture =
                                    next?.let { n ->
                                        jrwiDownloads.thumbnailUri(n.id) ?: n.thumbnail
                                    },
                                rolledFirst = rolledFirst,
                                secondsLeft = left,
                                nextRolled = after.nextRolled,
                            )
                    )
                }
                publish()
                if (left == null) return@launch
                delay(1_000)
            }
            if (!follows(item)) return@launch
            if (rolledFirst) playRolledAfter(item, after) else playAfterRolledNext(item, next)
        }
    }

    /**
     * Plays the Rolled offered once [item] ended, and the episode after [item] once it ends: in the
     * version a show's next episode goes on in, its audio here or its video in the video player.
     */
    private fun playRolledAfter(item: JrwiItem, after: JrwiAfterEpisode) {
        clearAfterChoice()
        val rolled = after.rolled?.takeIf(::playable) ?: return
        // A Rolled played after an episode goes on to that episode's next; the next Rolled in the
        // tab goes on to the episode after those it's about, found when it starts
        afterRolled = if (after.nextRolled) null else rolled.id to after.next
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!follows(item)) return@launch
            playNextEpisode(rolled)
        }
    }

    /** Goes on to [next], the episode after [item], passing over its Rolled. */
    private fun playAfterRolledNext(item: JrwiItem, next: JrwiItem?) {
        clearAfterChoice()
        if (next == null || !playable(next)) return
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!follows(item)) return@launch
            playNextEpisode(next)
        }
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
        val preferAudio = appPreferences.getValue(appPreferences.playerJrwiNextVersion) == "audio"
        val version = showNext.versionFor(next, preferAudio) ?: return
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
            jrwiLook = true,
        )
    }

    /** The Rolled, picked on the question after an episode. */
    fun chooseRolled() {
        val item = (source as? Source.Show)?.item ?: return
        val after = rolledAfter?.takeIf { it.first == item.id }?.second ?: return
        choiceJob?.cancel()
        playRolledAfter(item, after)
    }

    /** The next episode, picked on the question after an episode. */
    fun chooseNextEpisode() {
        val item = (source as? Source.Show)?.item ?: return
        val after = rolledAfter?.takeIf { it.first == item.id }?.second ?: return
        choiceJob?.cancel()
        playAfterRolledNext(item, after.next)
    }

    /** Neither: stops here. */
    fun dismissAfterChoice() {
        choiceJob?.cancel()
        clearAfterChoice()
    }

    private fun clearAfterChoice() {
        if (_state.value.afterChoice == null) return
        _state.update { it.copy(afterChoice = null) }
        publish()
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
    private fun upNextCard(player: ExoPlayer, state: AudioState): AudioUpNext? {
        val item = state.jrwiItem ?: return null
        if (upNextCancelledFor == item.id || state.sleep?.atEnd == true) return null
        val queued = playQueue.queue.value.entries.firstOrNull()
        val next =
            if (queued != null) null
            else nextJrwi?.takeIf { it.first == item.id }?.second?.takeIf(::playable)
        if (queued == null) {
            if (
                next == null ||
                    rolledAfter?.takeIf { it.first == item.id }?.second != null ||
                    !appPreferences.getValue(appPreferences.playerAutoplayJrwi)
            ) {
                return null
            }
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
        val speed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f
        val remaining = duration - player.currentPosition
        if (remaining < 0 || remaining > UP_NEXT_MS * speed) return null
        return AudioUpNext(
            title = queued?.title ?: next?.title.orEmpty(),
            picture =
                if (next != null) jrwiDownloads.thumbnailUri(next.id) ?: next.thumbnail
                else queued?.thumbUrl?.let(::queuePicture),
            secondsLeft = ceil(remaining / speed / 1000.0).toInt(),
        )
    }

    /** The full address of a queued video's picture, which TubeArchivist gives as a path. */
    private fun queuePicture(path: String): String =
        if (path.startsWith("/")) taApi.baseUrl.orEmpty() + path else path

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
                jrwiLook = true,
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
     * TubeArchivist ID, is looked up when it's null. With [shuffle] the playlist plays in a random
     * order.
     */
    fun playVideoSound(
        itemId: UUID,
        kind: BaseItemKind,
        videoId: String?,
        positionMs: Long?,
        playlistId: String?,
        fromStart: Boolean = false,
        shuffle: Boolean = false,
    ) {
        val player = exo
        val current = _state.value.video
        if (player != null && current != null && current.itemId == itemId && !shuffle) {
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
                shuffle = shuffle,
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
        jrwiLook: Boolean = false,
        shuffle: Boolean = false,
    ) {
        if (_state.value.episode != null) save(Save.LEAVE)
        forgetVideo()
        _state.update {
            AudioState(loading = true, appLook = !jrwiLook, speed = it.speed, sleep = it.sleep)
        }
        exo?.pause()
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
        if (shuffle) manager.shuffled = true
        source = Source.Videos(manager, kind, playlist)
        val startMs = if (fromStart) 0L else positionMs ?: item.playbackPosition
        startVideo(
            item,
            kind,
            knownVideoId ?: manager.currentTaVideoId,
            startMs,
            playlist,
            appLook = !jrwiLook,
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
     * episode's sound is in the archiver's look rather than the app's ([appLook]), as the video
     * player has it; [loadVideoExtras] corrects it once the archive has said whether it is one.
     */
    private suspend fun startVideo(
        item: PlayerItem,
        kind: BaseItemKind,
        knownVideoId: String?,
        startMs: Long,
        playlist: TaPlaylist?,
        appLook: Boolean,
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
        // Watched before, it's being watched again: the mark comes off at its first save
        watchedAgain.start(item.itemId, details?.played == true)
        videoId?.let { watchedAgain.taVideo(item.itemId, it) }
        val picture = details?.images?.let { it.primary ?: it.backdrop }?.toString()
        val subtitle = item.subtitle ?: (details as? FindroidEpisode)?.seriesName
        choiceJob?.cancel()
        jellyfinStarted = false
        linkedJrwi = null
        segments = emptyList()
        skippedSegment = null
        segmentRules =
            SegmentRules(
                sponsorBlock = appPreferences.getValue(appPreferences.tubeArchivistSponsorBlock),
                button = appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButton),
                buttonTypes =
                    appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonType),
                auto = appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkip),
                autoTypes = appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkipType),
                autoMode = appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkipMode),
            )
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
                appLook = appLook,
                loading = false,
                fromPhone = item.isLocal,
                error = null,
                ended = false,
                segment = null,
                afterChoice = null,
                linkedJrwiId = null,
                transcriptPostId = null,
                chapters = item.chapters,
            )
        }
        if (!fromQueue) {
            sourceHasNext = (source as? Source.Videos)?.manager?.nextTaVideoId != null
        }
        start(mediaItem, startMs)
        // Where the playlist is, for carrying on with it from Home
        if (playlist != null && videoId != null) {
            taPlaylistSessions.update(playlist.id, playlist.name, videoId)
        }
        val itemId = item.itemId
        scope.launch { loadVideoExtras(itemId, videoId) }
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

    /**
     * The archiver's item when the video is a JRWI episode's, as the video player looks it up, and
     * the segments to skip: Jellyfin's media segments, and a TubeArchivist video's SponsorBlock
     * ones, as far as the video player's settings ask for them.
     */
    private suspend fun loadVideoExtras(itemId: UUID, videoId: String?) {
        val isCurrent = { _state.value.video?.itemId == itemId }
        val rules = segmentRules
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
            if (isCurrent()) {
                linkedJrwi = item
                _state.update {
                    it.copy(
                        linkedJrwiId = item?.id,
                        appLook = item == null,
                        // The video's own sound, so the lines timed for the video
                        transcriptPostId = transcriptPost,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look $itemId up in the JRWI archive")
        }
        val media =
            if (!rules.usesMediaSegments) {
                emptyList()
            } else {
                try {
                    repositories.get().getSegments(itemId).map {
                        AudioSegment(it.startTicks, it.endTicks, type = it.type.toString())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not load the media segments of $itemId")
                    emptyList()
                }
            }
        val sponsor =
            if (videoId == null || rules.sponsorBlock == SPONSORBLOCK_OFF) {
                emptyList()
            } else {
                val video =
                    taOfflineStore.savedVideo(videoId)
                        ?: try {
                            taApi.getVideo(videoId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Could not load the segments of $videoId")
                            null
                        }
                video?.sponsorSegments().orEmpty()
            }
        if (isCurrent()) {
            segments = media + sponsor
            if (segments.isNotEmpty()) restartTicking()
        }
    }

    /** Skippable SponsorBlock segments, as the video player has them. */
    private fun TaVideo.sponsorSegments(): List<AudioSegment> =
        sponsorblock?.segments.orEmpty().mapNotNull { segment ->
            val start = segment.segment.getOrNull(0) ?: return@mapNotNull null
            val end = segment.segment.getOrNull(1) ?: return@mapNotNull null
            // Segments that only mark a point (such as highlights) can't be skipped
            if (end - start < 1.0 || segment.actionType == "poi") return@mapNotNull null
            AudioSegment(
                (start * 1000).toLong(),
                (end * 1000).toLong(),
                category = segment.category,
            )
        }

    /** Skips the segment that's playing. */
    fun skipSegment() {
        val segment = _state.value.segment ?: return
        exo?.seekTo(segment.endMs)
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
        val autoplay =
            if (_state.value.linkedJrwiId != null) appPreferences.playerAutoplayJrwi
            else appPreferences.playerAutoplay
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
            fromQueue = false
            startVideo(
                next,
                source.kind,
                source.manager.currentTaVideoId,
                next.playbackPosition,
                source.playlist,
                appLook = _state.value.appLook,
            )
        }
    }

    private fun forgetVideo() {
        source = null
        fromQueue = false
        sourceHasNext = false
        linkedJrwi = null
        segments = emptyList()
        skippedSegment = null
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

    private fun start(mediaItem: MediaItem, startMs: Long) {
        val player = ensurePlayer()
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
        val resume = resuming
        if (resume != null && !resume.isCompleted) {
            // Android's media controls asked for it: the session sets it and plays
            resume.complete(mediaItem to startMs)
        } else {
            player.setMediaItem(mediaItem, startMs)
            player.prepare()
            player.play()
            startService()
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
        session?.setMediaButtonPreferences(mediaButtons())
    }

    /** Pauses after [minutes], fading out over the last few seconds; null turns it off. */
    fun sleepIn(minutes: Int?) {
        if (minutes == null) {
            cancelSleep()
            return
        }
        sleepUntil(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    /** Moves the sleep timer on by [minutes], or back with fewer than none. */
    fun addSleep(minutes: Int) {
        val endsAt = _state.value.sleep?.endsAtMs ?: return
        val now = SystemClock.elapsedRealtime()
        sleepUntil(max(now + MIN_SLEEP_MS, endsAt + minutes * 60_000L))
    }

    private fun sleepUntil(endsAt: Long) {
        sleepJob?.cancel()
        exo?.volume = 1f
        _state.update { it.copy(sleep = AudioSleep(endsAtMs = endsAt)) }
        sleepJob = scope.launch {
            val fadeFrom = endsAt - SLEEP_FADE_MS
            delay(max(0L, fadeFrom - SystemClock.elapsedRealtime()))
            val player = exo
            if (player != null) {
                // Quieter and quieter, then paused
                while (isActive && SystemClock.elapsedRealtime() < endsAt) {
                    val left = (endsAt - SystemClock.elapsedRealtime()).toFloat()
                    player.volume = (left / SLEEP_FADE_MS).coerceIn(0f, 1f)
                    delay(FADE_STEP_MS)
                }
                player.pause()
                player.volume = 1f
            }
            _state.update { it.copy(sleep = null) }
        }
    }

    /** Pauses when the episode ends, rather than going on to the next video. */
    fun sleepAtEnd() {
        sleepJob?.cancel()
        _state.update { it.copy(sleep = AudioSleep(atEnd = true)) }
    }

    private fun cancelSleep() {
        sleepJob?.cancel()
        exo?.volume = 1f
        _state.update { it.copy(sleep = null) }
    }

    /**
     * Pauses and closes the player once its place is saved, also on the video, so the video can go
     * on from here. Gives where it was, in milliseconds.
     */
    suspend fun closeForVideo(): Long? {
        val player = exo ?: return null
        val position = player.currentPosition
        // Saved once, as left, rather than as paused first
        player.removeListener(listener)
        player.pause()
        save(Save.LEAVE)?.join()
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
        choiceJob?.cancel()
        if (keepPlace) save(Save.LEAVE)
        sleepJob?.cancel()
        tickJob?.cancel()
        session?.release()
        session = null
        exo?.removeListener(listener)
        exo?.release()
        exo = null
        forgetVideo()
        context.stopService(Intent(context, AudioService::class.java))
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

    private fun ensurePlayer(): ExoPlayer {
        exo?.let {
            return it
        }
        // The app's FFmpeg decoders too, for videos' sound that the phone can't play itself, and
        // Opus from an MP4 given to the phone's decoder the right way round, so its first 0.3
        // seconds aren't lost
        val renderers =
            OpusHeaderRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val player =
            ExoPlayer.Builder(context, renderers)
                // Offline, only what's on the phone plays
                .setMediaSourceFactory(
                    offlineAwareMediaSources(context) {
                        appPreferences.getValue(appPreferences.offlineMode)
                    }
                )
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                    // Pauses for calls and other players, and the video player pauses it
                    true,
                )
                // Pauses when headphones are unplugged
                .setHandleAudioBecomingNoisy(true)
                // Keeps the phone and Wi-Fi awake while it streams with the screen off; set for
                // each episode, as one on the phone needs no Wi-Fi
                .setWakeMode(C.WAKE_MODE_NETWORK)
                // For the notification and Bluetooth, as far as the buttons
                .setSeekBackIncrementMs(backMs)
                .setSeekForwardIncrementMs(forwardMs)
                .build()
        // Only the sound of a video file on the phone, without decoding its picture
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                // Not handed to the audio chip: on some phones, with the app in the background, the
                // sound stopped after a while as the player went on as if it played
                .setAudioOffloadPreferences(AudioOffloadPreferences.DEFAULT)
                .build()
        offloading = false
        player.addListener(listener)
        exo = player
        jrwiPlayerId = UUID.randomUUID().toString()
        session =
            MediaLibraryService.MediaLibrarySession.Builder(context, player, sessionCallback)
                // The video player has a session of its own
                .setId(SESSION_ID)
                .setSessionActivity(
                    PendingIntent.getActivity(
                        context,
                        SESSION_ACTIVITY_REQUEST,
                        Intent(context, MainActivity::class.java)
                            .putExtra(EXTRA_OPEN_AUDIO_PLAYER, true)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
                // The archiver's pictures with its token, which the session doesn't share
                .setBitmapLoader(ArchiverBitmapLoader(context, jrwiApi, keptPictures))
                .setMediaButtonPreferences(mediaButtons())
                .build()
        return player
    }

    /** Until when the service, and so the media controls' card, waits after a hand-over. */
    private var serviceHeldUntil = 0L
    private var heldStart: Job? = null

    /**
     * The video player just let go of its session to hand the video to this player. Android turns
     * the video's card into one it keeps for carrying on, which takes a moment; a card of this
     * player's that came before that would sit beside it as a second one, while one that comes
     * after takes its place. So the service starts a little later, while the sound plays already.
     */
    fun takeOverMediaCard() {
        serviceHeldUntil = SystemClock.elapsedRealtime() + CARD_HANDOVER_MS
    }

    /**
     * The video player closed. Android keeps its card as one for carrying on, still naming the
     * video, while a play there reaches this player's session and plays what this player holds.
     * When this player holds something and isn't playing it, its own card is put up again once
     * Android has made that card, so it takes that card's place rather than leaving the video's.
     */
    fun reclaimMediaCard() {
        scope.launch {
            delay(CARD_HANDOVER_MS)
            val player = session?.player
            if (player == null || player.currentMediaItem == null) {
                // Nothing here to put up instead: with what the video played finished, a session
                // left only for Android to ask about carrying on goes
                val done = !holdsSomething() && lastPlayed.get() == null
                if (done && PlaybackService.currentSession == null) releaseEmptySession()
                return@launch
            }
            if (player.isPlaying) return@launch
            // The service lets go of the session as it ends, which takes its card down
            context.stopService(Intent(context, AudioService::class.java))
            takeOverMediaCard()
            startService()
        }
    }

    private fun startService() {
        val wait = serviceHeldUntil - SystemClock.elapsedRealtime()
        if (wait > 0) {
            if (heldStart?.isActive != true) {
                heldStart = scope.launch {
                    delay(wait)
                    startService()
                }
            }
            return
        }
        try {
            context.startService(Intent(context, AudioService::class.java))
        } catch (e: IllegalStateException) {
            // From the background while the service isn't running: a media button or the media
            // controls start it themselves
            Timber.w(e, "Could not start the audio service")
        }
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
                checkSegment(player.currentPosition)
                val now = SystemClock.elapsedRealtime()
                if (now - lastSaveMs >= SAVE_EVERY_MS) save(Save.TICK)
                if (segments.isNotEmpty() || _state.subscriptionCount.value > 0) {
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
     * say. The button stays while the segment plays, as it does in the video player while its
     * controls are showing, which they always are here.
     */
    private fun checkSegment(positionMs: Long) {
        // A little before the end, as the video player has it, so the button doesn't stay after
        val segment = segments.firstOrNull {
            positionMs >= it.startMs && positionMs < it.endMs - 100
        }
        val rules = segmentRules
        when {
            segment == null -> {
                skippedSegment = null
                hideSegment()
            }
            rules.skipsOnItsOwn(segment) -> {
                // Once, as the seek takes a moment
                if (skippedSegment != segment) {
                    skippedSegment = segment
                    exo?.seekTo(segment.endMs)
                }
            }
            rules.showsButton(segment) -> {
                if (_state.value.segment != segment) _state.update { it.copy(segment = segment) }
            }
            else -> hideSegment()
        }
    }

    private fun hideSegment() {
        if (_state.value.segment != null) _state.update { it.copy(segment = null) }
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
        val player = exo ?: return null
        val episode = _state.value.episode ?: return null
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val finished =
            kind == Save.END ||
                (duration != null && playedRules.watched(position, duration, jrwi = false))
        // A JRWI episode counts as watched at its end; before that the archive decides from the
        // place, by its own rule (v0.22)
        val jrwiFinished = kind == Save.END
        val linked = linkedJrwi
        val now = SystemClock.elapsedRealtime()
        lastSaveMs = now
        // A JRWI episode on the phone with nothing showing it: the regular saves are kept on the
        // phone, and one goes to the archiver every couple of minutes, so the radio can rest
        if (
            episode is AudioEpisode.Jrwi &&
                kind == Save.TICK &&
                !finished &&
                fromPhone &&
                _state.subscriptionCount.value == 0 &&
                now - lastSentMs < SEND_EVERY_MS
        ) {
            jrwiProgress.audioKept(
                episode.item,
                position / 1000.0,
                duration?.div(1000.0),
                jrwiPlayerId,
            )
            return null
        }
        lastSentMs = now
        return scope.launch {
            // Saved even when the player is closed meanwhile
            withContext(NonCancellable) {
                val places = savedPlacesFor(episode)
                when (episode) {
                    is AudioEpisode.Jrwi ->
                        if (
                            saveJrwi(
                                episode.item,
                                position,
                                duration,
                                jrwiFinished,
                                kind != Save.TICK,
                            )
                        ) {
                            places.jrwiMs = if (jrwiFinished) null else position
                        }
                    is AudioEpisode.Video -> {
                        watchedAgain.beforeSave(
                            repositories.get(),
                            episode.itemId,
                            position,
                            duration,
                        )
                        saveVideo(episode, linked, position, duration, jrwiFinished, kind, places)
                    }
                }
            }
        }
    }

    /** True when the archiver took it, or kept it to send later. */
    private suspend fun saveJrwi(
        item: JrwiItem,
        positionMs: Long,
        durationMs: Long?,
        finished: Boolean,
        handOff: Boolean,
    ): Boolean =
        try {
            jrwiProgress.audioPlayed(
                item,
                positionMs / 1000.0,
                finished,
                handOff,
                durationMs?.div(1000.0),
                jrwiPlayerId,
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not save the JRWI progress of ${item.id}")
            false
        }

    private suspend fun saveVideo(
        episode: AudioEpisode.Video,
        linked: JrwiItem?,
        positionMs: Long,
        durationMs: Long?,
        finished: Boolean,
        kind: Save,
        places: SavedPlaces,
    ) {
        val seconds = positionMs / 1000.0
        val videoId = episode.videoId
        try {
            val repository = repositories.get()
            val ticks = positionMs * TICKS_PER_MS
            val report: suspend () -> Unit = {
                when (kind) {
                    Save.TICK,
                    Save.PAUSE ->
                        repository.postPlaybackProgress(episode.itemId, ticks, kind == Save.PAUSE)
                    Save.LEAVE,
                    Save.END -> {
                        val percent = durationMs?.let { (positionMs * 100 / it).toInt() } ?: 0
                        repository.postPlaybackStop(episode.itemId, ticks, percent)
                    }
                }
            }
            // Noted for the coordinator's comparison when it writes this place too (phase 3)
            val played = videoId ?: linked?.video?.postId?.toString()
            if (played == null) report()
            else
                progressSync.wrote(
                    CoordinatorWriteTarget.JELLYFIN,
                    jellyfinId(episode.itemId),
                    seconds,
                    watched = null,
                    player = jrwiPlayerId,
                    played = played,
                    write = report,
                )
            places.jellyfinMs = positionMs
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not save the progress in Jellyfin")
        }
        // The coordinator's save (phase 3): a TubeArchivist video, or one of Jellyfin's own items;
        // a JRWI episode's place goes to the archiver below, which the coordinator copies from
        if (linked == null) {
            val kept =
                progressSync.save(
                    youtubeId = videoId,
                    jellyfinItem = episode.itemId.takeIf { videoId == null },
                    positionSeconds = seconds,
                    durationSeconds = durationMs?.div(1000.0),
                    player = jrwiPlayerId,
                )
            if (kept != null && videoId != null) places.taMs = positionMs
            if (kept == null && videoId != null && !progressSync.appWrites()) {
                taOfflineStore.addPendingProgress(videoId, seconds)
            }
        }
        if (videoId != null && taApi.isConfigured && progressSync.appWrites()) {
            try {
                progressSync.wrote(
                    CoordinatorWriteTarget.TUBEARCHIVIST,
                    videoId,
                    seconds,
                    watched = null,
                    player = jrwiPlayerId,
                    played = linked?.video?.postId?.toString(),
                ) {
                    taApi.postProgress(videoId, seconds)
                }
                taOfflineStore.clearPendingProgress(videoId)
                places.taMs = positionMs
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Sent when TubeArchivist can be reached again
                Timber.w(e, "Could not save progress in TubeArchivist")
                taOfflineStore.addPendingProgress(videoId, seconds)
            }
            // Pages showing the video update when it's left or paused, not every few seconds; for
            // Jellyfin, saving it tells them
            if (kind != Save.TICK) MediaChanges.watched(videoId = videoId)
        }
        if (linked != null) {
            try {
                jrwiProgress.videoPlayed(
                    linked,
                    seconds,
                    finished,
                    durationMs?.div(1000.0),
                    jrwiPlayerId,
                )
                places.jrwiMs = if (finished) null else positionMs
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not save the JRWI progress of ${linked.id}")
            }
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
        private const val SESSION_ID = "audio"

        // How long the question after an episode with a Rolled waits for an answer
        private const val AFTER_CHOICE_SECONDS = 8

        // Long enough for Android to take the video player's card down after a hand-over
        private const val CARD_HANDOVER_MS = 1_500L

        /** How long a download's audio picture is waited for before playing without it. */
        private const val AUDIO_IMAGE_WAIT_MS = 2_000L

        // Long enough to look an episode up on a slow connection, short enough for a car to wait
        private const val RESUME_TIMEOUT_MS = 20_000L
        private const val SESSION_ACTIVITY_REQUEST = 7311
        private const val JRWI_ALBUM = "JRWI"
        private const val SAVE_EVERY_MS = 15_000L
        // How often a save goes to the archiver while an episode on the phone plays unseen
        private const val SEND_EVERY_MS = 120_000L
        private const val TICK_MS = 250L
        /** Up next shows in the last 10 seconds, as in the video player. */
        private const val UP_NEXT_MS = 10_000L

        private val AUDIO_TRACK_ERRORS =
            setOf(
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
            )
        private const val REWIND_AFTER_PAUSE_MS = 60_000L
        private const val REWIND_MS = 5_000L
        private const val SLEEP_FADE_MS = 10_000L
        private const val MIN_SLEEP_MS = 60_000L
        // A saved place further than this from the player's is taken over
        private const val RESYNC_MS = 3_000L
        // Looking for the next episode: pages of a show's tab, oldest first
        private const val FADE_STEP_MS = 100L
        // Jellyfin counts time in ticks of 100 nanoseconds
        private const val TICKS_PER_MS = 10_000L
        private const val SPONSORBLOCK_OFF = "off"
        private const val SPONSORBLOCK_AUTO = "auto"
    }
}

// How long the check for a place saved elsewhere may take when coming back, and how far that place
// has to be from this player's own to count as another device's
private const val CATCH_UP_TIMEOUT_MS = 4_000L
private const val CATCH_UP_TOLERANCE_MS = 10_000L
