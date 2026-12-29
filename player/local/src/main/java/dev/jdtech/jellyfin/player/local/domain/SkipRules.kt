package dev.jdtech.jellyfin.player.local.domain

import androidx.annotation.StringRes
import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlin.math.roundToLong

/** What a player does at a segment that can be skipped. */
enum class SkipAction {
    /** Skips it by itself. */
    SKIP,
    /** Shows a button that skips it. */
    OFFER,
    NOTHING,
}

/**
 * What the settings say about skipping, for both players: SponsorBlock's segments by
 * TubeArchivist's setting, and Jellyfin's media segments by theirs, each kind on its own.
 */
class SkipRules(preferences: AppPreferences) {
    private val sponsorBlock = preferences.getValue(preferences.tubeArchivistSponsorBlock)
    private val skipsSponsorsAsleep = SleepSettings(preferences).skipsSponsors

    private val offeredTypes =
        preferences
            .getValue(preferences.playerMediaSegmentsSkipButtonType)
            .takeIf { preferences.getValue(preferences.playerMediaSegmentsSkipButton) }
            .orEmpty()

    private val skippedTypes =
        preferences
            .getValue(preferences.playerMediaSegmentsAutoSkipType)
            .takeIf { preferences.getValue(preferences.playerMediaSegmentsAutoSkip) }
            .orEmpty()

    private val skipsOnlyInPip =
        preferences.getValue(preferences.playerMediaSegmentsAutoSkipMode) ==
            Constants.PlayerMediaSegmentsAutoSkip.PIP

    /** Whether anything is done with SponsorBlock's segments, so whether to look them up. */
    val usesSponsorBlock: Boolean = sponsorBlock != Constants.SponsorBlock.OFF

    /** The same for Jellyfin's media segments. */
    val usesMediaSegments: Boolean = offeredTypes.isNotEmpty() || skippedTypes.isNotEmpty()

    /**
     * What to do at [segment], [inPip] while the player is the small window, and [asleep] while a
     * sleep timer is on.
     */
    fun actionAt(segment: FindroidSegment, inPip: Boolean, asleep: Boolean): SkipAction {
        if (segment.sponsorBlockCategory != null) {
            return when (sponsorBlock) {
                Constants.SponsorBlock.OFF -> SkipAction.NOTHING
                Constants.SponsorBlock.AUTO -> SkipAction.SKIP
                else -> if (asleep && skipsSponsorsAsleep) SkipAction.SKIP else SkipAction.OFFER
            }
        }
        val type = segment.type.toString()
        return when {
            type in skippedTypes && (inPip || !skipsOnlyInPip) -> SkipAction.SKIP
            type in offeredTypes -> SkipAction.OFFER
            else -> SkipAction.NOTHING
        }
    }
}

/**
 * The segment playing at [positionMs], until a moment before its end, so its button goes in time.
 */
fun List<FindroidSegment>.at(positionMs: Long): FindroidSegment? = firstOrNull {
    positionMs in it.startTicks..<(it.endTicks - SEGMENT_END_MS)
}

/**
 * How long until the next one starts, in milliseconds, for what's at [positionMs] and plays at
 * [speed]. No longer than [atMostMs], also when there's none.
 */
fun List<FindroidSegment>.nextStartInMs(positionMs: Long, speed: Float, atMostMs: Long): Long {
    val next = filter { it.startTicks >= positionMs }.minOfOrNull { it.startTicks }
    if (next == null || speed <= 0f) return atMostMs
    return ((next - positionMs) / speed).toLong().coerceIn(SOONEST_MS, atMostMs)
}

/** What the button that skips the segment says. */
@get:StringRes
val FindroidSegment.skipLabel: Int
    get() =
        when (sponsorBlockCategory) {
            null ->
                when (type) {
                    FindroidSegmentType.INTRO -> R.string.player_controls_skip_intro
                    FindroidSegmentType.OUTRO -> R.string.player_controls_skip_outro
                    FindroidSegmentType.RECAP -> R.string.player_controls_skip_recap
                    FindroidSegmentType.COMMERCIAL -> R.string.player_controls_skip_commercial
                    FindroidSegmentType.PREVIEW -> R.string.player_controls_skip_preview
                    FindroidSegmentType.UNKNOWN -> R.string.player_controls_skip_unknown
                }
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

/** The video's SponsorBlock segments that can be skipped, in the player's milliseconds. */
fun TaVideo.sponsorBlockSegments(): List<FindroidSegment> =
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

/** One that was marked by hand, in the player's milliseconds, which goes by the same rules. */
fun CoordinatorSegment.toSkip(): FindroidSegment =
    FindroidSegment(
        type = FindroidSegmentType.UNKNOWN,
        startTicks = (start * 1000).roundToLong(),
        endTicks = (end * 1000).roundToLong(),
        sponsorBlockCategory = category,
        markedId = id,
    )

private const val SEGMENT_END_MS = 100L

// Looked at a moment too early, it's looked at again this soon
private const val SOONEST_MS = 10L
