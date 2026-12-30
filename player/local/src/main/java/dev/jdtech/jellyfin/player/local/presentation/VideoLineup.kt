package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.QueuedItem
import dev.jdtech.jellyfin.playqueue.PlayQueue
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * The videos in the player: the one playing, the one before it and the one after it. What comes
 * after is the first of the play queue, or else the next of what the video is from: its playlist or
 * season ([playlistManager]), or its JRWI show. That one is kept as it is while videos of the queue
 * play, as those come in between.
 */
internal class VideoLineup(
    private val scope: CoroutineScope,
    private val player: Player,
    private val playlistManager: PlaylistManager,
    private val toMediaItem: (PlayerItem) -> MediaItem,
    /** Called when what plays next may be another. */
    private val onNextChanged: () -> Unit,
) {
    // As the player has them
    private var items: List<PlayerItem> = emptyList()

    /** The media ID of the video that last started. */
    var started: String? = null
        private set

    private var sourceNext: PlayerItem? = null

    /** The media ID of the video whose JRWI show or channel decided [sourceNext]. */
    private var showDecidedFor: String? = null

    /** The first video of the play queue that Jellyfin has, which plays before [sourceNext]. */
    private var queuedNext: QueuedItem? = null
    private var queuedJob: Job? = null

    /**
     * The media ID of the video a queued one was played after, while a queued one plays: what comes
     * after that video comes after the queue.
     */
    private var queuedAfter: String? = null

    /** The video of the play queue that's playing; null while another is. */
    var queuedPlaying: QueuedItem? = null
        private set

    /** What it is, a Jellyfin `BaseItemKind` name. */
    val queuedKind: String?
        get() = queuedPlaying?.kind?.serialName

    /** Where videos the player goes on to start, in milliseconds, by their media ID. */
    private val startAt = mutableMapOf<String, Long>()

    /** Whether something waits in the play queue that can be played. */
    val queueWaits: Boolean
        get() = queuedNext != null

    /** Whether a video of the play queue plays, rather than one of what they came in between of. */
    val playsQueued: Boolean
        get() = queuedAfter != null

    /** The video playing, or null while there's none. */
    val current: PlayerItem?
        get() = find(player.currentMediaItem?.mediaId)

    /** The video after that, as the player has it. */
    val next: PlayerItem?
        get() = currentIndex()?.let { items.getOrNull(it + 1) }

    fun find(mediaId: String?): PlayerItem? = items.firstOrNull { it.itemId.toString() == mediaId }

    /**
     * The video that what follows [mediaId] is worked out from: itself, or the one before the
     * queue.
     */
    fun sourceOf(mediaId: String): String = queuedAfter ?: mediaId

    /** Another video is about to be opened: what came around the last one is forgotten. */
    fun clear() {
        sourceNext = null
        showDecidedFor = null
        queuedAfter = null
        startAt.clear()
        // The play queue's first video goes on waiting behind the new one
        setQueuedNext(queuedNext)
    }

    /**
     * Has the player play [item] alone, from [positionMs], or wait there when it isn't [playing];
     * what's around it follows.
     */
    fun play(item: PlayerItem, positionMs: Long, playing: Boolean = true) {
        // Not a queued video loaded again, when it happens to be the one that's playing
        queuedAfter = null
        items = listOf(item)
        player.setMediaItems(listOf(toMediaItem(item)), 0, positionMs)
        player.prepare()
        player.playWhenReady = playing
    }

    /**
     * Goes back into [item], which has played, at [positionMs]: [queued] when it was a video of the
     * play queue, with [next] after the queue then rather than what follows the one playing now.
     */
    suspend fun goBackTo(
        item: PlayerItem,
        queued: QueuedItem?,
        positionMs: Long,
        playing: Boolean,
        next: PlayerItem?,
    ) {
        // Watched before, so its mark comes off with the first save here
        val again = reloadedOrSame(item).copy(played = true)
        if (queued == null) {
            play(again, positionMs, playing)
            return
        }
        queuedJob?.cancel()
        queuedNext = QueuedItem(queued.entry, queued.kind, again)
        startAt[again.itemId.toString()] = positionMs
        setFollowing(again)
        player.seekToNextMediaItem()
        player.playWhenReady = playing
        if (next != null) sourceNext = next
        applyNext()
    }

    /** Goes on to [next], picked in place of what would have played, from [startMs] on. */
    fun goOnTo(next: PlayerItem, startMs: Long?) {
        startMs?.let { startAt[next.itemId.toString()] = it }
        setFollowing(next)
        goOn()
    }

    /** Goes on to what plays next. */
    fun goOn() {
        player.seekToNextMediaItem()
        // Only does something when the end of the last one couldn't be loaded, which stops it
        player.prepare()
        player.play()
    }

    /**
     * The JRWI show or the channel that [mediaId] is of has [next] follow it, from [startMs], in
     * place of what Jellyfin would play next.
     */
    fun setShowNext(mediaId: String, next: PlayerItem?, startMs: Long?) {
        sourceNext = next
        showDecidedFor = mediaId
        if (next != null && startMs != null) startAt[next.itemId.toString()] = startMs
        applyNext()
    }

    /** Puts what plays next right after the current video. */
    private fun applyNext() {
        setFollowing(queuedNext?.item ?: sourceNext)
        onNextChanged()
    }

    /** Has [next] and nothing else after the current video. */
    private fun setFollowing(next: PlayerItem?) {
        val index = currentIndex() ?: return
        val following = items.drop(index + 1)
        if (following.map { it.itemId } == listOfNotNull(next?.itemId)) return
        if (following.isNotEmpty()) player.removeMediaItems(index + 1, player.mediaItemCount)
        items = items.take(index + 1) + listOfNotNull(next)
        next?.let { player.addMediaItem(toMediaItem(it)) }
    }

    /** Has [previous] and nothing else before the current video. */
    private fun setPreceding(previous: PlayerItem?) {
        val index = currentIndex() ?: return
        if (items.take(index).map { it.itemId } == listOfNotNull(previous?.itemId)) return
        if (index > 0) player.removeMediaItems(0, index)
        items = listOfNotNull(previous) + items.drop(index)
        previous?.let { player.addMediaItem(0, toMediaItem(it)) }
    }

    /** Where the video playing is in [items], or null while there's none or it's changing. */
    private fun currentIndex(): Int? =
        player.currentMediaItemIndex.takeIf {
            items.getOrNull(it)?.itemId?.toString() == player.currentMediaItem?.mediaId
        }

    /**
     * Gets the first video of the play [queue] ready to play next, as the queue changes. One that
     * Jellyfin doesn't have is passed over, and stays in the queue.
     */
    fun followQueue(queue: PlayQueue) {
        queuedJob?.cancel()
        if (queuedNext?.let { it.entry.key in queue } == false) queuedNext = null
        queuedJob = scope.launch {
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

    /** Waits for a video just added to the play queue to be looked up, for [timeoutMs] at most. */
    suspend fun awaitQueue(timeoutMs: Long) {
        if (queuedNext == null) withTimeoutOrNull(timeoutMs) { queuedJob?.join() }
    }

    /** The video with [key] in the play [queue], or null when Jellyfin doesn't have it. */
    suspend fun queued(key: String, queue: PlayQueue): QueuedItem? {
        val entry = queue.entries.firstOrNull { it.key == key } ?: return null
        return queuedNext?.takeIf { it.entry.key == key } ?: playlistManager.queued(entry)
    }

    /** Goes on to a video of the play queue now, whichever of them it is. */
    fun goOnTo(queued: QueuedItem) {
        queuedJob?.cancel()
        setQueuedNext(queued)
        goOnTo(queued.item, startMs = null)
    }

    private fun setQueuedNext(queued: QueuedItem?) {
        queuedNext = queued
        queued
            ?.item
            ?.takeIf { it.playbackPosition > 0 }
            ?.let { startAt[it.itemId.toString()] = it.playbackPosition }
    }

    /**
     * The video [mediaId] starts, for [reason]: notes whether it's from the play queue, with what
     * came before the queue still to go on with, or one that what follows is worked out from.
     * Returns the video of the queue it is, and carries on from where it was left if that's known.
     */
    fun starts(mediaId: String?, reason: Int): QueuedItem? {
        startAt.remove(mediaId)?.let { player.seekTo(it) }
        val again = mediaId == started
        val before = started
        started = mediaId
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
                if (showDecidedFor != mediaId) sourceNext = null
            }
        }
        if (queued != null) queuedNext = null
        queuedPlaying =
            when {
                queuedAfter == null -> null
                queued != null -> queued
                else -> queuedPlaying
            }
        return queued
    }

    /**
     * Puts the videos before and after the video [mediaId] around it, once it has started, when
     * it's [inOrder]: one of its playlist or season's, which one from the play queue isn't. With
     * [cameFrom] the one before it stays the one that played before it.
     */
    suspend fun prepareAround(mediaId: String, inOrder: Boolean, cameFrom: Boolean) {
        val still = { player.currentMediaItem?.mediaId == mediaId }
        if (inOrder && !lookAround(cameFrom, still)) return
        applyNext()
    }

    /** False when another video started while the ones around this one were looked up. */
    private suspend fun lookAround(cameFrom: Boolean, stillWanted: () -> Boolean): Boolean {
        val previous = playlistManager.getPreviousPlayerItem(items)
        val next = playlistManager.getNextPlayerItem(items)
        if (!stillWanted()) return false
        val keepsPrevious = cameFrom && player.hasPreviousMediaItem()
        if (queuedAfter == null && !keepsPrevious) setPreceding(previous)
        // What a JRWI show or a channel goes on with comes first, when it was found before this
        if (showDecidedFor != started) sourceNext = next
        return true
    }

    /**
     * Loads the videos again in the quality picked now, and carries on from the same spot. False
     * when the one playing [ended] while they loaded: they stay as they are then, as putting it in
     * again would start it over for what follows its end.
     */
    suspend fun reload(ended: () -> Boolean): Boolean {
        // All at once: the server is asked for each video's stream, and the one playing waits for
        // them all
        val reloaded = coroutineScope {
            items.map { item -> async { reloadedOrSame(item) } }.awaitAll()
        }
        // What waits behind the play queue isn't in the player yet
        val byId = reloaded.associateBy { it.itemId }
        val next = sourceNext?.let { byId[it.itemId] ?: reloadedOrSame(it) }
        val queued = queuedNext?.let {
            QueuedItem(it.entry, it.kind, byId[it.item.itemId] ?: reloadedOrSame(it.item))
        }
        if (ended()) return false
        // It played on while the streams were asked for, maybe into the next one, so it carries on
        // from where it got to
        val playing = player.currentMediaItem?.mediaId
        val index = reloaded.indexOfFirst { it.itemId.toString() == playing }
        if (index < 0) return true
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        items = reloaded
        sourceNext = next
        queuedNext = queued
        player.setMediaItems(items.map(toMediaItem), index, position)
        player.prepare()
        player.playWhenReady = playWhenReady
        return true
    }

    /** [item] with its stream in the quality picked, or as it was when that can't be loaded. */
    private suspend fun reloadedOrSame(item: PlayerItem): PlayerItem =
        if (item.isLocal) item else reloadedOrNull(item) ?: item

    private suspend fun reloadedOrNull(item: PlayerItem): PlayerItem? =
        try {
            playlistManager.reloadPlayerItem(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load ${item.itemId} again")
            null
        }

    /**
     * The download of [itemId] was deleted while it's before or after the video playing: played
     * from there, it streams from the server, or else it goes.
     */
    suspend fun downloadDeleted(itemId: UUID) {
        val item = items.firstOrNull { it.itemId == itemId } ?: return
        val streamed = reloadedOrNull(item)?.takeIf { !it.isLocal }
        val index = items.indexOfFirst { it.itemId == itemId }
        if (index < 0 || index == player.currentMediaItemIndex) return
        if (streamed != null) {
            items = items.map { if (it.itemId == itemId) streamed else it }
            player.replaceMediaItem(index, toMediaItem(streamed))
        } else {
            items = items.filter { it.itemId != itemId }
            player.removeMediaItem(index)
        }
    }
}
