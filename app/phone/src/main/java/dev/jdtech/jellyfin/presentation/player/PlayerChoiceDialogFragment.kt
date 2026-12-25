package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** A dialog over the player, with a title and a list to pick one from. */
abstract class PlayerChoiceDialogFragment : DialogFragment() {
    /** The dialog with [labels], [checked] ticked (-1 for none), which closes on a pick. */
    protected fun choiceDialog(
        title: String,
        labels: List<String>,
        checked: Int,
        onPick: (index: Int) -> Unit,
    ): Dialog =
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                onPick(which)
            }
            .create()

    override fun onDestroy() {
        super.onDestroy()
        activity?.window?.hideSystemBars()
    }
}

/**
 * Has the player fill the screen, with the system's bars back on a swipe from the edge. Android 10
 * and older bring them back with a dialog, so its end hides them again.
 */
fun Window.hideSystemBars() {
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}
