package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.ceil

/** What plays next on its own, shown while what plays is about to end. */
data class UpNext(
    val title: String,
    val secondsLeft: Int,
    /** Loaded as the player's other pictures are. */
    val picture: String? = null,
)

/**
 * The seconds until what plays ends, at the speed it plays, in its last ten: while Up next shows.
 * Null before that.
 */
fun Player.upNextSeconds(): Int? {
    val length = duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
    val speed = playbackParameters.speed.takeIf { it > 0f } ?: 1f
    val left = (length - currentPosition) / speed / 1000.0
    return if (left in 0.0..UP_NEXT_SECONDS) ceil(left).toInt() else null
}

private const val UP_NEXT_SECONDS = 10.0

/** How long there is to answer what plays next, before the first of what's offered does. */
const val ANSWER_SECONDS = 8
