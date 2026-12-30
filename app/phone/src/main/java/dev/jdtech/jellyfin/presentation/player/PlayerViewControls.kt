package dev.jdtech.jellyfin.presentation.player

import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.DateUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.settings.domain.AppPreferences

/**
 * Fades the player's controls in and out, which Media3 shows and hides at once. To fade out, they
 * are made visible again right after Media3 hides them, and hidden for real once they are fully
 * transparent. Showing them again in the middle of a fade picks up from there.
 */
internal class ControlsFade(private val playerView: PlayerView) {
    private var fadingOut = false

    /** Media3 made the controls [visibility]. Without [fades] they come and go as it does it. */
    fun follow(visibility: Int, fades: Boolean) {
        val controller = playerView.findViewById<View>(R.id.exo_controller) ?: return
        controller.animate().cancel()
        if (!fades) {
            fadingOut = false
            controller.alpha = 1f
            return
        }
        if (visibility == View.VISIBLE) {
            if (!fadingOut) controller.alpha = 0f
            fadingOut = false
            controller.animate().alpha(1f).setDuration(FADE_IN_MS)
        } else {
            fadingOut = true
            controller.visibility = View.VISIBLE
            controller.animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction {
                fadingOut = false
                controller.visibility = View.GONE
                controller.alpha = 1f
            }
        }
    }

    private companion object {
        const val FADE_IN_MS = 150L
        const val FADE_OUT_MS = 250L
    }
}

/**
 * Pops the play/pause button when it's pressed, and only then: the player also stops for a moment
 * while it loads after a skip. The press itself is left to the player's own controls, which is why
 * this watches the touch instead of taking the button's click.
 */
@Suppress("ClickableViewAccessibility")
internal fun PlayerView.popPlayPauseWhenPressed() {
    findViewById<ImageButton>(R.id.exo_play_pause)?.setOnTouchListener { button, event ->
        // Not when the finger has slid off it before letting go
        val onButton =
            event.x in 0f..button.width.toFloat() && event.y in 0f..button.height.toFloat()
        if (event.actionMasked == MotionEvent.ACTION_UP && onButton) button.pop()
        false
    }
}

/**
 * A short pop of a button: it dips and springs back. Android's animation scale applies, so it
 * doesn't move with animations turned off.
 */
private fun View.pop() {
    animate().cancel()
    scaleX = 0.82f
    scaleY = 0.82f
    animate()
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(260)
        .setInterpolator(OvershootInterpolator(2.2f))
        .start()
}

/**
 * A tap on the time switches between how far the video is, with its length, and how long until it
 * ends, on its own in the middle of the same room, which is remembered. That takes the playback
 * speed into account, as the audio player's does.
 */
internal fun PlayerView.switchTimeWhenTapped(preferences: AppPreferences) {
    val pill = findViewById<View>(R.id.time_pill) ?: return
    val position = pill.findViewById<TextView>(R.id.exo_position) ?: return
    val duration = pill.findViewById<TextView>(R.id.exo_duration) ?: return
    val left = pill.findViewById<TextView>(R.id.time_left) ?: return
    val divider = pill.findViewById<View>(R.id.time_divider) ?: return
    fun show() {
        // Read from the times shown, so it goes along while the bar is dragged
        val total = secondsOf(duration.text)
        val speed = player?.playbackParameters?.speed ?: 1f
        val seconds = ((total - secondsOf(position.text)).coerceAtLeast(0) / speed).toLong()
        // A live video has no end
        val showLeft = total > 0 && preferences.getValue(preferences.playerTimeLeft)
        if (showLeft) {
            left.text =
                context.getString(
                    PlayerR.string.player_time_left,
                    DateUtils.formatElapsedTime(seconds),
                )
        }
        left.isVisible = showLeft
        // They keep their room, so the time pill is as wide either way
        listOf(position, divider, duration).forEach { it.isInvisible = showLeft }
    }
    position.doAfterTextChanged { show() }
    duration.doAfterTextChanged { show() }
    pill.setOnClickListener {
        preferences.setValue(
            preferences.playerTimeLeft,
            !preferences.getValue(preferences.playerTimeLeft),
        )
        show()
    }
    ViewCompat.replaceAccessibilityAction(
        pill,
        AccessibilityActionCompat.ACTION_CLICK,
        context.getString(PlayerR.string.player_time_switch),
        null,
    )
    show()
}

/** The seconds in a time as the player writes it, such as 1:02:03. */
private fun secondsOf(time: CharSequence): Long =
    time.split(':').fold(0L) { sum, part ->
        // In the phone's own digits, which may not be 0 to 9
        sum * 60 + part.mapNotNull { it.digitToIntOrNull() }.fold(0L) { n, d -> n * 10 + d }
    }

/**
 * Gives the player's own views the colours of [look]: the main one on the cards, the pills', and
 * the accent on the progress bar, the channel's name and Up next. The shade behind the controls is
 * black, whichever plays (the layout's). With [accentControls], a player setting, the play button
 * and the time played have the accent too, as have the buttons drawn with Compose; the rest is
 * white.
 */
internal fun PlayerView.applyLook(look: PlayerLook, accentControls: Boolean) {
    val main = look.main.toArgb()
    val pill = ColorStateList.valueOf(look.pill.toArgb())
    val accent = look.accent.toArgb()
    val onAccent = look.onAccent.toArgb()
    findViewById<ImageButton>(R.id.exo_play_pause)?.apply {
        backgroundTintList = ColorStateList.valueOf(look.playButton(accentControls).toArgb())
        imageTintList = ColorStateList.valueOf(if (accentControls) onAccent else Color.WHITE)
    }
    listOf(R.id.time_pill, R.id.bottom_buttons_scroll, R.id.btn_skip_segment).forEach { id ->
        findViewById<View>(id)?.backgroundTintList = pill
    }
    // These keep how see-through they are
    listOf(R.id.up_next_card, R.id.where_to_next_card, R.id.chapter_note).forEach { id ->
        findViewById<View>(id)?.backgroundTintList = ColorStateList.valueOf(main)
    }
    listOf(R.id.exo_position, R.id.time_left).forEach { id ->
        findViewById<TextView>(id)?.setTextColor(if (accentControls) accent else Color.WHITE)
    }
    findViewById<TextView>(R.id.video_subtitle)?.setTextColor(accent)
    findViewById<DefaultTimeBar>(R.id.exo_progress)?.apply {
        setPlayedColor(accent)
        setScrubberColor(accent)
    }
    findViewById<Button>(R.id.up_next_play)?.apply {
        backgroundTintList = ColorStateList.valueOf(accent)
        setTextColor(onAccent)
    }
}

/**
 * The controls with only their top bar, which stays: for what shows under it once a video is over.
 * The rest comes back with the controls after that.
 */
internal class TopBarAlone(private val playerView: PlayerView) {
    private val controls = playerView.findViewById<ViewGroup>(R.id.player_controls)
    private val shade = controls.background
    private var hideAfterMs = playerView.controllerShowTimeoutMs

    var isOn = false
        private set

    fun show() {
        if (isOn) return
        isOn = true
        hideAfterMs = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        showRest(false)
        playerView.showController()
    }

    /** The top bar goes away as well. */
    fun leave() {
        if (!isOn) return
        isOn = false
        playerView.controllerShowTimeoutMs = hideAfterMs
        playerView.hideController()
    }

    /** The controls came in, or went away, which the top bar doesn't do by itself. */
    fun follow(visibility: Int) {
        if (!isOn && visibility == View.VISIBLE) showRest(true)
        if (isOn && visibility != View.VISIBLE) {
            playerView.post { if (isOn && playerView.useController) playerView.showController() }
        }
    }

    private fun showRest(shown: Boolean) {
        controls.children.forEach { if (it.id != R.id.top_bar) it.isInvisible = !shown }
        controls.background = if (shown) shade else null
    }
}
