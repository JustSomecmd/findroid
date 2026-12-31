package dev.jdtech.jellyfin.audio

import androidx.media3.common.Player
import dev.jdtech.jellyfin.PHONE_PICTURES
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.domain.JrwiFollowing
import dev.jdtech.jellyfin.player.local.domain.NextOption
import dev.jdtech.jellyfin.player.local.domain.NextPick
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.SleepSettings
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import dev.jdtech.jellyfin.player.local.domain.UpNext
import dev.jdtech.jellyfin.player.local.domain.WhereToNext
import dev.jdtech.jellyfin.player.local.domain.upNextSeconds
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannelNext
import dev.jdtech.jellyfin.tubearchivist.TaNextVideo
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.utils.orNull
import java.util.UUID
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * What the audio player goes on to: the first of the play queue, or else what follows in its
 * [Source], the videos around the one that was started or a JRWI episode's show. It knows where in
 * those it is, and picks; the player ([Host]) loads and plays what it picked.
 */
internal class AudioLineup(
    private val scope: CoroutineScope,
    private val appPreferences: AppPreferences,
    private val playQueue: PlayQueueStore,
    private val playlistManagers: Provider<PlaylistManager>,
    private val showNext: JrwiShowNext,
    private val jrwiDownloads: JrwiDownloads,
    private val taApi: TaApi,
    private val channelNext: TaChannelNext,
    private val sleep: SleepTimerControl,
    sleepSettings: SleepSettings,
    private val host: Host,
) {
    interface Host {
        val player: Player?

        val state: AudioState

        /** Whether what plays got to its end. */
        val over: Boolean

        /** Has [block] load something, in place of what was being loaded. */
        fun load(block: suspend () -> Unit)

        /** Plays a video's sound, from where it was left. */
        suspend fun play(next: NextVideo)

        /** Plays the show's next episode, in the version it goes on in. */
        suspend fun play(next: JrwiItem)

        /** What follows was found. */
        fun onFound()
    }

    /**
     * What goes on once nothing waits in the play queue. Kept while the queue's videos play in
     * between.
     */
    sealed interface Source {
        /** [playlist] is the TubeArchivist playlist they're from, when they're from one. */
        class Videos(
            val manager: PlaylistManager,
            val kind: BaseItemKind,
            val playlist: TaPlaylist?,
        ) : Source

        class Show(val item: JrwiItem) : Source
    }

    /** A video to play next, from [playlist] when it's from one. */
    class NextVideo(
        val item: PlayerItem,
        val kind: BaseItemKind,
        val videoId: String?,
        val playlist: TaPlaylist?,
        val style: PlayerStyle,
    )

    var source: Source? = null
        private set

    /** The play queue's entry that plays now, rather than something of the source's own. */
    var queued: PlayQueueEntry? = null
        private set

    /** The last video of the source's own that played, for going back to it. */
    var sourceAt: UUID? = null
        private set

    /** That one's ID in TubeArchivist, when it's one of its videos. */
    private var sourceVideoId: String? = null

    /** TubeArchivist's videos that played since it started, which it doesn't go on to again. */
    private val played = mutableSetOf<String>()

    /** Whether the source has something after its own video or episode. */
    private var sourceHasNext = false

    val hasNext: Boolean
        get() = sourceHasNext || !playQueue.queue.value.isEmpty

    /** What follows the JRWI episode loaded, once looked up. */
    private var following: JrwiFollowing? = null
    private var followingJob: Job? = null

    /** The JRWI episode whose Up next was cancelled, so it stops at its end. */
    private var upNextCancelledFor: Long? = null

    /** The question at the end of a JRWI episode a Rolled is about, or of a Rolled. */
    val whereToNext =
        WhereToNext(scope, showNext, video = false) {
            sleep.timer.value != null && sleepSettings.noQuestions
        }

    /** For playing videos as their sound: [source]'s own, or a new one. */
    fun managerOf(source: Source?): PlaylistManager =
        (source as? Source.Videos)?.manager
            ?: playlistManagers.get().apply { quality = StreamQuality.AUDIO_ONLY }

    /** One of [source]'s videos is about to play. */
    fun startIn(source: Source.Videos) {
        this.source = source
        played.clear()
    }

    /** The JRWI episode [item] starts: what follows it is looked up, for Up next and autoplay. */
    fun start(item: JrwiItem) {
        upNextCancelledFor = null
        source = Source.Show(item)
        followingJob?.cancel()
        following = null
        followingJob = scope.launch {
            val found = whereToNext.following(item)
            if (!follows(item)) return@launch
            following = found
            sourceHasNext = found.next?.let(::playable) == true
            host.onFound()
        }
    }

    /** The video [itemId] starts, one of the source's own unless it's the play queue's. */
    fun started(itemId: UUID) {
        host.state.video?.videoId?.let(played::add)
        if (queued != null) return
        sourceAt = itemId
        sourceVideoId = host.state.video?.videoId
        sourceHasNext = (source as? Source.Videos)?.manager?.nextTaVideoId != null
    }

    /** Back to where it was as something played before. */
    fun goBackTo(source: Source?, sourceAt: UUID?, queued: PlayQueueEntry?) {
        this.source = source
        this.sourceAt = sourceAt
        this.queued = queued
    }

    fun clear() {
        goBackTo(null, null, null)
        sourceVideoId = null
        sourceHasNext = false
    }

    // ---- Going on

    /**
     * Goes on once what plays has [ended], as far as autoplay goes, or else now: to the first of
     * the play queue, or the playlist's or show's next.
     */
    fun goOn(ended: Boolean) {
        val playing = host.state.episode ?: return
        val episode = host.state.jrwiItem
        // Its Up next was cancelled, the play queue's too
        if (ended && episode != null && upNextCancelledFor == episode.id) return
        host.load {
            // What was put in the play queue plays with autoplay off too
            if (!playQueued(playing) && host.state.episode == playing) goOnWithSource(ended)
        }
    }

    /** Plays the play queue's [key] now, leaving the others in it. */
    fun playFromQueue(key: String, onMissing: () -> Unit) {
        val playing = host.state.episode
        host.load { if (!playQueued(playing, key)) onMissing() }
    }

    /**
     * Plays the first video of the play queue that Jellyfin has, or the one with [key], as its
     * sound, unless something other than [playing] was started meanwhile. False when there's none.
     */
    private suspend fun playQueued(playing: AudioEpisode?, key: String? = null): Boolean {
        val waiting = playQueue.queue.value.entries.filter { key == null || it.key == key }
        if (waiting.isEmpty()) return false
        val manager = managerOf(source)
        for (entry in waiting) {
            val found = manager.queued(entry) ?: continue
            if (host.state.episode != playing) return true
            playQueue.remove(entry.key)
            // A JRWI episode's show is what goes on after the queue, not its channel
            if (queued == null && host.state.linkedJrwiId != null) sourceVideoId = null
            queued = entry
            host.play(
                NextVideo(found.item, found.kind, entry.videoId, playlist = null, PlayerStyle.App)
            )
            return true
        }
        return false
    }

    /**
     * Goes on with what the play queue came in between of: the next video of the playlist or show,
     * or the JRWI show's next episode. On its own once something [ended], as far as autoplay goes.
     */
    private suspend fun goOnWithSource(ended: Boolean) {
        when (val source = source) {
            is Source.Videos -> playNextVideo(source, ended)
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
                    playNextEpisode(item, now = !ended)
                }
            }
            null -> Unit
        }
    }

    /**
     * The playlist's next video, or the show's, as the video player plays them: on its own when one
     * [ended], unless that's turned off.
     */
    private suspend fun playNextVideo(source: Source.Videos, ended: Boolean) {
        val playing = host.state.episode
        // A JRWI episode played from TubeArchivist follows JRWI's autoplay, as in the video player
        val autoplay = appPreferences.autoplayFor(jrwi = host.state.linkedJrwiId != null)
        if (ended && !appPreferences.getValue(autoplay)) return
        val more = moreOfChannel(source)
        val ofChannel = more?.firstOrNull()
        // The channel has nothing left to go on to
        if (more != null && ofChannel == null) return
        val next =
            orNull({ "load the next video" }) {
                if (ofChannel != null) source.manager.playerItem(ofChannel)
                else source.manager.getNextPlayerItem()
            } ?: return
        if (host.state.episode != playing) return
        source.manager.moveTo(next.itemId)
        queued = null
        host.play(
            NextVideo(
                next,
                source.kind,
                ofChannel?.video?.youtubeId ?: source.manager.currentTaVideoId,
                source.playlist,
                host.state.style,
            )
        )
    }

    /**
     * What follows a TubeArchivist video from no playlist: more of its channel, as in the video
     * player. Null for anything else, with that turned off, or when it can't be told, and what
     * Jellyfin has next follows.
     */
    private suspend fun moreOfChannel(source: Source.Videos): List<TaNextVideo>? {
        if (!appPreferences.getValue(appPreferences.playerMoreOfChannel)) return null
        if (source.playlist != null || source.kind != BaseItemKind.EPISODE) return null
        if (queued == null && host.state.linkedJrwiId != null) return null
        return sourceVideoId?.let { channelNext.after(it, without = played.toSet()) }
    }

    /**
     * Plays the audio of the episode after [item] in its show, once [item] has ended, or [now],
     * from Up next or the next button, unless something else was started meanwhile. It stops at the
     * show's end, and before an episode without audio.
     */
    private suspend fun playNextEpisode(item: JrwiItem, now: Boolean) {
        val known = followingOf(item)
        val next = if (known != null) known.next else showNext.after(item, video = false)
        if (next == null || !playable(next)) return
        // Asked of the player itself: at the end of an episode this runs before the state says it
        // ended (on the main thread at once, when the next one is already known)
        if (!follows(item) || (!now && !host.over)) return
        host.play(next)
    }

    /**
     * Whether what plays goes on to [item]'s show: it's the episode, or the queue came after it.
     */
    private fun follows(item: JrwiItem): Boolean = (source as? Source.Show)?.item?.id == item.id

    /** An episode this player can go on to: its audio, or else its video's sound. */
    private fun playable(item: JrwiItem): Boolean = item.audio != null || item.video != null

    private fun followingOf(item: JrwiItem): JrwiFollowing? = following?.takeIf {
        it.itemId == item.id
    }

    // ---- Where to next

    /** Asks whether to go on to the Rolled or the next episode, whatever versions they have. */
    private fun askWhereToNext(following: JrwiFollowing, timed: Boolean) =
        whereToNext.ask(
            rolled = following.after?.rolled?.takeIf(::playable)?.let(::optionOf),
            episode = following.next?.takeIf(::playable)?.let(::optionOf),
            nextRolled = following.after?.nextRolled == true,
            timed = timed,
            goOn = ::goOnTo,
        )

    private fun optionOf(item: JrwiItem): NextOption =
        NextOption(
            title = item.title,
            picture = jrwiDownloads.thumbnailUri(item.id) ?: item.thumbnail,
            watched = item.progress?.finished == true,
        )

    /** Goes on to what was [pick]ed at the end of a JRWI episode. */
    fun goOnTo(pick: NextPick) {
        val item = (source as? Source.Show)?.item ?: return
        val following = followingOf(item) ?: return
        val after = following.after
        val next =
            (if (pick == NextPick.ROLLED) after?.rolled else following.next)?.takeIf(::playable)
                ?: return
        whereToNext.close()
        if (pick == NextPick.ROLLED) after?.let(whereToNext::rolledPicked)
        host.load { if (follows(item)) host.play(next) }
    }

    // ---- Up next

    /** What's next isn't played on its own at the end of this one. */
    fun cancelUpNext() {
        upNextCancelledFor = host.state.jrwiItem?.id ?: return
    }

    /**
     * Up next's card on the JRWI episode [item]: the first of the play queue, or else the show's
     * next episode, in this one's last seconds at the speed it plays.
     */
    fun upNext(item: JrwiItem): UpNext? {
        if (upNextCancelledFor == item.id || sleep.stopsAtEnd) return null
        val seconds = host.player?.upNextSeconds() ?: return null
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
}
