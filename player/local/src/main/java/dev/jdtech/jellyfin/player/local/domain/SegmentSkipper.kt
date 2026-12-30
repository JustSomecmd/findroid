package dev.jdtech.jellyfin.player.local.domain

import androidx.annotation.StringRes
import androidx.media3.common.Player
import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import timber.log.Timber

/**
 * The parts of a video to skip or offer to skip, the same in both players: Jellyfin's media
 * segments, and a TubeArchivist video's SponsorBlock ones and those marked by hand, as far as the
 * settings ask for them ([rules]).
 */
class SegmentSkipper(
    private val preferences: AppPreferences,
    /** Whether a sleep timer is on. */
    private val asleep: () -> Boolean,
    /** Null while there's none. */
    private val player: () -> Player?,
) {
    /** Read as each video starts. */
    var rules = SkipRules(preferences)
        private set

    var ofJellyfin: List<FindroidSegment> = emptyList()
    var ofTubeArchivist: List<FindroidSegment> = emptyList()

    /** Those marked by hand. */
    var marked: List<CoordinatorSegment> = emptyList()

    /** Which of [marked] is being changed, so it plays meanwhile. */
    var edited: () -> String? = { null }

    /** The one last skipped by itself: once, as the seek takes a moment. */
    private var skipped: FindroidSegment? = null

    val isEmpty: Boolean
        get() = ofJellyfin.isEmpty() && ofTubeArchivist.isEmpty() && marked.isEmpty()

    /** Another video starts: the last one's aren't applied to it. */
    fun start() {
        rules = SkipRules(preferences)
        ofJellyfin = emptyList()
        ofTubeArchivist = emptyList()
        marked = emptyList()
        skipped = null
    }

    /**
     * Skips the segment playing now when the settings say so, or gives it to show a button for,
     * which stays while the segment plays. [inPip] while the player is the small window.
     */
    fun skipOrOffer(inPip: Boolean): FindroidSegment? {
        val positionMs = player()?.currentPosition ?: return null
        val segment = segments().at(positionMs)
        if (segment != skipped) skipped = null
        if (segment == null) return null
        return when (rules.actionAt(segment, inPip, asleep())) {
            SkipAction.SKIP -> {
                if (skipped == null) skip(segment)
                skipped = segment
                null
            }
            SkipAction.OFFER -> segment
            SkipAction.NOTHING -> null
        }
    }

    /** All of them, without the one being changed. */
    private fun segments(): List<FindroidSegment> {
        val edited = edited()
        return marked.filter { it.id != edited }.map { it.toSkip() } + ofJellyfin + ofTubeArchivist
    }

    /**
     * How long to wait with the next [skipOrOffer], in milliseconds: until the next segment starts,
     * so it's skipped right there and none of it is heard, and at most [atMostMs].
     */
    fun nextLookInMs(atMostMs: Long): Long {
        if (isEmpty) return atMostMs
        val player = player()?.takeIf { it.isPlaying } ?: return atMostMs
        return segments()
            .nextStartInMs(player.currentPosition, player.playbackParameters.speed, atMostMs)
    }

    fun skip(segment: FindroidSegment) {
        val player = player() ?: return
        Timber.d("Skips ${segment.startTicks}..${segment.endTicks} at ${player.currentPosition}")
        if (leadsToNext(segment)) player.seekToNextMediaItem()
        else player.seekTo(skipTarget(segment.endTicks, player.duration))
    }

    /** What the button that skips [segment] says. */
    @StringRes
    fun labelOf(segment: FindroidSegment): Int =
        if (leadsToNext(segment)) R.string.player_controls_next_episode else segment.skipLabel

    /** An outro that ends close enough to the video's end to go on to the next one instead. */
    private fun leadsToNext(segment: FindroidSegment): Boolean {
        val player = player() ?: return false
        if (segment.type != FindroidSegmentType.OUTRO || !player.hasNextMediaItem()) return false
        val close = preferences.getValue(preferences.playerMediaSegmentsNextEpisodeThreshold)
        return segment.endTicks > player.duration - close
    }
}
