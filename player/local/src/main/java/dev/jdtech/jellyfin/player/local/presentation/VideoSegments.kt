package dev.jdtech.jellyfin.player.local.presentation

import androidx.annotation.StringRes
import androidx.media3.common.Player
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.SkipAction
import dev.jdtech.jellyfin.player.local.domain.SkipRules
import dev.jdtech.jellyfin.player.local.domain.at
import dev.jdtech.jellyfin.player.local.domain.skipLabel
import dev.jdtech.jellyfin.settings.domain.AppPreferences

/**
 * The parts of a video to skip or offer to skip: Jellyfin's media segments, and a TubeArchivist
 * video's SponsorBlock ones, as far as the settings ask for them ([rules]).
 */
internal class VideoSegments(
    private val player: Player,
    private val appPreferences: AppPreferences,
) {
    val rules = SkipRules(appPreferences)

    var ofJellyfin: List<FindroidSegment> = emptyList()
    var ofTubeArchivist: List<FindroidSegment> = emptyList()

    /** Another video starts: the last one's aren't applied to it. */
    fun clear() {
        ofJellyfin = emptyList()
        ofTubeArchivist = emptyList()
    }

    /** Skips the segment playing now when the settings say so, or gives it to show a button for. */
    fun skipOrOffer(inPip: Boolean): FindroidSegment? {
        val segment = (ofJellyfin + ofTubeArchivist).at(player.currentPosition) ?: return null
        return when (rules.actionAt(segment, inPip)) {
            SkipAction.SKIP -> {
                skip(segment)
                null
            }
            SkipAction.OFFER -> segment
            SkipAction.NOTHING -> null
        }
    }

    fun skip(segment: FindroidSegment) {
        if (leadsToNext(segment)) player.seekToNextMediaItem() else player.seekTo(segment.endTicks)
    }

    @StringRes
    fun labelOf(segment: FindroidSegment): Int =
        if (leadsToNext(segment)) R.string.player_controls_next_episode else segment.skipLabel

    /** An outro that ends close enough to the video's end to go on to the next one instead. */
    private fun leadsToNext(segment: FindroidSegment): Boolean {
        if (segment.type != FindroidSegmentType.OUTRO || !player.hasNextMediaItem()) return false
        val close = appPreferences.getValue(appPreferences.playerMediaSegmentsNextEpisodeThreshold)
        return segment.endTicks > player.duration - close
    }
}
