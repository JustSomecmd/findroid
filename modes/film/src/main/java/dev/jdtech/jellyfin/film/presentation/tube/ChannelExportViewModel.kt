package dev.jdtech.jellyfin.film.presentation.tube

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.export.ChannelExports
import dev.jdtech.jellyfin.export.ExportDestination
import dev.jdtech.jellyfin.export.ExportJob
import dev.jdtech.jellyfin.export.ExportStorageException
import dev.jdtech.jellyfin.export.StorageProblem
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaChannelTotals
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

data class ChannelExportPageState(
    val channels: List<TaChannel> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val query: String = "",
    val selected: Set<String> = emptySet(),
    /** How much each selected channel has, once TubeArchivist has said. */
    val totals: Map<String, TaChannelTotals> = emptyMap(),
    val destination: ExportDestination? = null,
    val destinationProblem: StorageProblem? = null,
) {
    val shown: List<TaChannel> =
        if (query.isBlank()) channels
        else channels.filter { it.name.contains(query.trim(), ignoreCase = true) }

    private val selectedTotals = selected.mapNotNull { totals[it] }

    /** The selected channels' size and videos, or null while some aren't known. */
    val bytes: Long? = selectedTotals.takeIf { it.size == selected.size }?.sumOf { it.mediaSize }
    val videos: Long? = selectedTotals.takeIf { it.size == selected.size }?.sumOf { it.count }
}

/** Picks the channels to export and where to, and starts and stops the export. */
@HiltViewModel
class ChannelExportViewModel
@Inject
constructor(private val taApi: TaApi, private val exports: ChannelExports) : ViewModel() {
    private val _state = MutableStateFlow(ChannelExportPageState())
    val state = _state.asStateFlow()

    val export = exports.state

    private val totalsReads = Semaphore(TOTALS_AT_ONCE)

    init {
        exports.lastTree?.let { use(it, quietly = true) }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val channels = mutableListOf<TaChannel>()
                var page = 1
                do {
                    val result = taApi.getChannels(page = page++)
                    channels += result.data
                } while (result.hasMore)
                _state.update {
                    it.copy(
                        loading = false,
                        channels =
                            channels.distinctBy { c -> c.id }.sortedBy { c -> c.name.lowercase() },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.errorText()) }
            }
        }
    }

    fun search(query: String) = _state.update { it.copy(query = query) }

    fun toggle(channelId: String) {
        _state.update {
            it.copy(
                selected =
                    if (channelId in it.selected) it.selected - channelId
                    else it.selected + channelId
            )
        }
        loadTotals()
    }

    /** Selects every channel shown, or none of them when they all are. */
    fun toggleAll() {
        _state.update { state ->
            val shown = state.shown.map { it.id }.toSet()
            state.copy(
                selected =
                    if (state.selected.containsAll(shown)) state.selected - shown
                    else state.selected + shown
            )
        }
        loadTotals()
    }

    private val asked = HashSet<String>()

    private fun loadTotals() {
        val missing = _state.value.selected.filter(asked::add)
        for (id in missing) {
            viewModelScope.launch {
                try {
                    val totals = totalsReads.withPermit { taApi.getChannelTotals(id) }
                    _state.update { it.copy(totals = it.totals + (id to totals)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not read how much channel $id has")
                    asked -= id
                }
            }
        }
    }

    /** Exports go to [tree], a folder from Android's picker, from now on. */
    fun use(tree: Uri) = use(tree, quietly = false)

    private fun use(tree: Uri, quietly: Boolean) {
        viewModelScope.launch {
            try {
                val destination = exports.use(tree)
                _state.update { it.copy(destination = destination, destinationProblem = null) }
            } catch (e: ExportStorageException) {
                Timber.w(e, "Can't export to $tree")
                // The last one may be a drive that isn't plugged in now
                if (!quietly) _state.update { it.copy(destinationProblem = e.problem) }
            }
        }
    }

    fun start() {
        val state = _state.value
        val tree = state.destination?.tree ?: return
        if (state.selected.isEmpty()) return
        exports.start(ExportJob(tree, state.channels.map { it.id }.filter { it in state.selected }))
    }

    fun resume() = exports.resume()

    fun stop() = exports.stop()

    private companion object {
        const val TOTALS_AT_ONCE = 4
    }
}
