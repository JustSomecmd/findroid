package dev.jdtech.jellyfin.film.presentation.coordinator

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.account.CoordinatorAccount
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * The question asked once, wherever the app is, when this phone meets a coordinator that already
 * holds settings: keep this phone's, or take the coordinator's.
 */
@HiltViewModel
class AccountChoiceViewModel @Inject constructor(private val account: CoordinatorAccount) :
    ViewModel() {
    val needsChoice: StateFlow<Boolean> = account.needsChoice

    fun sendThisPhone() = account.sendThisPhone()

    fun takeCoordinators() = account.takeCoordinators()
}
