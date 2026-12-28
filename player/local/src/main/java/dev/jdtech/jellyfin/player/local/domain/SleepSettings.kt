package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants

/** How far to go back once the sleep timer has stopped what played. */
sealed interface SleepRewindLength {
    data class Minutes(val minutes: Int) : SleepRewindLength

    /** To where it was when this much of the time the timer was on was still to come. */
    data class Share(val percent: Int) : SleepRewindLength
}

/**
 * What the settings have the sleep timer do besides stopping, for both players. Read as it's
 * needed, so a change counts from the next time on.
 */
class SleepSettings(private val preferences: AppPreferences) {
    /** How long the sound takes to go quiet before it stops. */
    val fadeMs: Long
        get() = number(preferences.getValue(preferences.sleepFade)) * MILLIS_PER_SECOND

    /** Whether it goes back once it has stopped, one of [Constants.SleepRewind]. */
    val rewinds: String?
        get() = preferences.getValue(preferences.sleepRewind)

    val rewindLength: SleepRewindLength
        get() {
            val length = preferences.getValue(preferences.sleepRewindLength).orEmpty()
            val much = number(length.removeSuffix("%")).toInt()
            return if (length.endsWith("%")) SleepRewindLength.Share(much.coerceIn(1, 100))
            else SleepRewindLength.Minutes(much.coerceAtLeast(1))
        }

    /** Whether a SponsorBlock segment is skipped where there'd be a button for it. */
    val skipsSponsors: Boolean
        get() = preferences.getValue(preferences.sleepSkipSponsors)

    val noQuestions: Boolean
        get() = preferences.getValue(preferences.sleepNoQuestions)

    private fun number(value: String?): Long = value?.toLongOrNull()?.coerceAtLeast(0) ?: 0

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}
