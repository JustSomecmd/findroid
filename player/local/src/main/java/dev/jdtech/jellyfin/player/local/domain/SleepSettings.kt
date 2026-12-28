package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.settings.domain.AppPreferences

/**
 * What the settings have the sleep timer do besides stopping, for both players. Read as it's
 * needed, so a change counts from the next time on.
 */
class SleepSettings(private val preferences: AppPreferences) {
    /** How long the sound takes to go quiet before it stops. */
    val fadeMs: Long
        get() = number(preferences.getValue(preferences.sleepFade)) * MILLIS_PER_SECOND

    /** How far it goes back once it has stopped; 0 for not at all. */
    val rewindMs: Long
        get() = number(preferences.getValue(preferences.sleepRewind)) * MILLIS_PER_MINUTE

    /** Whether a SponsorBlock segment is skipped where there'd be a button for it. */
    val skipsSponsors: Boolean
        get() = preferences.getValue(preferences.sleepSkipSponsors)

    val noQuestions: Boolean
        get() = preferences.getValue(preferences.sleepNoQuestions)

    private fun number(value: String?): Long = value?.toLongOrNull()?.coerceAtLeast(0) ?: 0

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
