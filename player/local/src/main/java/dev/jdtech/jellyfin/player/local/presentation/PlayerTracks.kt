package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import dev.jdtech.jellyfin.player.local.domain.getTrackNames

/** The sound and caption tracks of what plays, and picking between them. */
class PlayerTracks(private val player: Player) {
    // The captions turned off last, to turn back on
    private var lastCaptions: String? = null

    private fun groups(type: @C.TrackType Int): List<Tracks.Group> =
        player.currentTracks.groups.filter { it.type == type && it.isSupported }

    fun choice(type: @C.TrackType Int): TrackChoice {
        val groups = groups(type)
        return TrackChoice(
            names = groups.getTrackNames(),
            selected = groups.indexOfFirst { it.isSelected }.takeIf { it >= 0 },
        )
    }

    /** Plays the track at [index] of its kind, or none of them for null. */
    fun pick(type: @C.TrackType Int, index: Int?) {
        val parameters = player.trackSelectionParameters.buildUpon()
        val group = index?.let { groups(type).getOrNull(it) ?: return }
        if (group == null) parameters.clearOverridesOfType(type)
        else parameters.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        player.trackSelectionParameters =
            parameters.setTrackTypeDisabled(type, group == null).build()
    }

    /**
     * Turns captions off, or back on with the ones that were on before, or else the first. Returns
     * whether they're on now.
     */
    fun toggleCaptions(): Boolean {
        val groups = groups(C.TRACK_TYPE_TEXT)
        if (groups.isEmpty()) return false
        val shown = groups.firstOrNull { it.isSelected }
        if (shown != null) {
            lastCaptions = shown.mediaTrackGroup.id
            pick(C.TRACK_TYPE_TEXT, null)
            return false
        }
        val before = groups.indexOfFirst { it.mediaTrackGroup.id == lastCaptions }
        pick(C.TRACK_TYPE_TEXT, before.coerceAtLeast(0))
        return true
    }
}
