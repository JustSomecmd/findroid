package dev.jdtech.jellyfin.player.local.domain

/** Whose look a player has, which goes by what it plays. */
sealed interface PlayerStyle {
    /** The app's own, with the accent picked in its settings. */
    data object App : PlayerStyle

    /** The JRWI archive's, with the accent of [show], or its purple while that isn't known. */
    data class Jrwi(val show: String?) : PlayerStyle
}
