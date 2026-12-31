package dev.jdtech.jellyfin

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand

/**
 * The buttons of Android's media controls (the notification, the lock screen and Bluetooth
 * devices). Skipping back and forward take the places of previous and next, as both players are
 * mostly used for long videos and episodes where those are the buttons that get used; next item
 * goes in the overflow while there is one.
 */
object MediaButtons {
    /** The audio player's speed, which goes round the usual speeds. */
    val SPEED = SessionCommand("dev.jdtech.jellyfin.SPEED", Bundle.EMPTY)

    /** The speeds the speed button goes through, in order. */
    val SPEEDS = listOf(1f, 1.25f, 1.5f, 1.75f, 2f, 0.75f)

    fun skipBack(incrementMs: Long): CommandButton =
        CommandButton.Builder(
                when (incrementMs) {
                    5_000L -> CommandButton.ICON_SKIP_BACK_5
                    10_000L -> CommandButton.ICON_SKIP_BACK_10
                    15_000L -> CommandButton.ICON_SKIP_BACK_15
                    30_000L -> CommandButton.ICON_SKIP_BACK_30
                    else -> CommandButton.ICON_SKIP_BACK
                }
            )
            .setDisplayName("Back ${incrementMs / 1000} seconds")
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK)
            .build()

    fun skipForward(incrementMs: Long): CommandButton =
        CommandButton.Builder(
                when (incrementMs) {
                    5_000L -> CommandButton.ICON_SKIP_FORWARD_5
                    10_000L -> CommandButton.ICON_SKIP_FORWARD_10
                    15_000L -> CommandButton.ICON_SKIP_FORWARD_15
                    30_000L -> CommandButton.ICON_SKIP_FORWARD_30
                    else -> CommandButton.ICON_SKIP_FORWARD
                }
            )
            .setDisplayName("Forward ${incrementMs / 1000} seconds")
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()

    /** The next video of the queue, shown only while there is one. */
    fun next(): CommandButton =
        CommandButton.Builder(CommandButton.ICON_NEXT)
            .setDisplayName("Next")
            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    /**
     * Has a press of the next button on a headset or keyboard run [next], and of the previous one
     * [previous]. Android may drop them, as its own next and previous aren't there while skipping
     * back and forward have their places. True when [intent] was one of those, which is all that's
     * to be done with it then; one that's null here is left to the session.
     */
    fun onItemKey(intent: Intent, next: () -> Unit, previous: (() -> Unit)? = null): Boolean {
        val key =
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        val press =
            when (key?.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> next
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> previous
                else -> null
            } ?: return false
        // Once for each press: not again while it's held, or as it's let go
        if (key?.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) press()
        return true
    }

    /** The audio player's speed, its icon showing the speed it plays at. */
    fun speed(speed: Float): CommandButton =
        CommandButton.Builder(
                when (speed) {
                    0.5f -> CommandButton.ICON_PLAYBACK_SPEED_0_5
                    0.8f -> CommandButton.ICON_PLAYBACK_SPEED_0_8
                    1f -> CommandButton.ICON_PLAYBACK_SPEED_1_0
                    1.2f -> CommandButton.ICON_PLAYBACK_SPEED_1_2
                    1.5f -> CommandButton.ICON_PLAYBACK_SPEED_1_5
                    1.8f -> CommandButton.ICON_PLAYBACK_SPEED_1_8
                    2f -> CommandButton.ICON_PLAYBACK_SPEED_2_0
                    else -> CommandButton.ICON_PLAYBACK_SPEED
                }
            )
            .setDisplayName("Speed ${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×")
            .setSessionCommand(SPEED)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    /** The speed after [speed], going round [SPEEDS]. */
    fun nextSpeed(speed: Float): Float {
        val i = SPEEDS.indexOfFirst { kotlin.math.abs(it - speed) < 0.01f }
        return SPEEDS[(i + 1).mod(SPEEDS.size)]
    }
}
