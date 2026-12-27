package dev.jdtech.jellyfin.film.presentation.coordinator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.account.ConfigBackup
import dev.jdtech.jellyfin.coordinator.CoordinatorClientConfig
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The backups there are to put back. */
data class KeptConfigsState(
    /** Null while they're asked for. */
    val configs: List<CoordinatorClientConfig>? = null,
    val restoring: Boolean = false,
    val error: String? = null,
)

/** The backup of this phone's settings on the media coordinator, and putting one back. */
@HiltViewModel
class ConfigBackupViewModel @Inject constructor(private val backup: ConfigBackup) : ViewModel() {
    val state = backup.state

    private val _kept = MutableStateFlow<KeptConfigsState?>(null)

    /** What there is to pick from; null while that isn't open. */
    val kept = _kept.asStateFlow()

    private val _restored = Channel<Unit>(Channel.CONFLATED)

    /** A backup was put back, for the app to start over with it. */
    val restored = _restored.receiveAsFlow()

    private var asking: Job? = null

    fun saveNow() {
        viewModelScope.launch { backup.save() }
    }

    fun openKept() {
        asking?.cancel()
        _kept.value = KeptConfigsState()
        asking = viewModelScope.launch {
            try {
                val configs = backup.kept()
                _kept.update { it?.copy(configs = configs) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _kept.update { it?.copy(configs = emptyList(), error = e.errorText()) }
            }
        }
    }

    fun closeKept() {
        if (_kept.value?.restoring == true) return
        asking?.cancel()
        _kept.value = null
    }

    fun restore(config: CoordinatorClientConfig) {
        if (_kept.value?.restoring == true) return
        _kept.update { it?.copy(restoring = true, error = null) }
        viewModelScope.launch {
            try {
                backup.restore(config.id)
                _kept.value = null
                _restored.send(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _kept.update { it?.copy(restoring = false, error = e.errorText()) }
            }
        }
    }
}
