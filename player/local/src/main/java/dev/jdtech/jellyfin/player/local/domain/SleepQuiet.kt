package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update

/**
 * Whether the app keeps its questions to itself, as whoever set a sleep timer in either player may
 * be asleep and the settings have none asked then.
 */
@Singleton
class SleepQuiet @Inject constructor(preferences: AppPreferences) {
    private val asleep = MutableStateFlow<Set<SleepTimerControl>>(emptySet())

    val quiet: Flow<Boolean> =
        combine(asleep, preferences.observe(preferences.sleepNoQuestions)) { players, noQuestions ->
                noQuestions && players.isNotEmpty()
            }
            .distinctUntilChanged()

    /** Follows a player's sleep timer, for as long as this runs. */
    suspend fun follow(sleep: SleepTimerControl) {
        try {
            sleep.asleep.collect { on -> asleep.update { if (on) it + sleep else it - sleep } }
        } finally {
            asleep.update { it - sleep }
        }
    }
}
