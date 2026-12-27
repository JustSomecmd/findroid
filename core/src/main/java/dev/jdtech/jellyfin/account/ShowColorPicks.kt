package dev.jdtech.jellyfin.account

/**
 * Where the colours picked for the JRWI shows are kept: preferences with each show's main colour
 * and accent under its ID. The app's pages set and read them, and [CoordinatorAccount] shares them
 * with the user's other devices.
 */
object ShowColorPicks {
    const val PREFS = "jrwi_show_colors"
    const val MAIN = ".main"
    const val ACCENT = ".accent"
}
