package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.Player

/**
 * Whether what plays is at its end, so a seek there means it's over. ExoPlayer only finds that out
 * once it has loaded the last of it.
 */
fun Player.isAtEnd(): Boolean = isEnd(currentPosition, duration)

/** Whether nothing is left after [positionMs] of what's [lengthMs] long, below 0 while unknown. */
internal fun isEnd(positionMs: Long, lengthMs: Long): Boolean =
    lengthMs > 0 && positionMs > 0 && positionMs >= lengthMs - END_MS

/**
 * Where skipping a segment that ends at [endMs] goes to: the end of what's [lengthMs] long when
 * it's as good as there, as SponsorBlock's times go by YouTube's own length of the video.
 */
internal fun skipTarget(endMs: Long, lengthMs: Long): Long =
    if (lengthMs > 0 && endMs >= lengthMs - NEARLY_MS) lengthMs else endMs

// The player gives its place a moment short of the end, also once it's there
private const val END_MS = 100L

private const val NEARLY_MS = 1_000L
