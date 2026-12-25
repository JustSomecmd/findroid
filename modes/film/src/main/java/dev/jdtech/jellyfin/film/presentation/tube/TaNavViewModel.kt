package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiHandOvers
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiJellyfinLookup
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * What the whole app needs of TubeArchivist: its address, which page a Jellyfin item opens on, and
 * the catching up done whenever the app is opened.
 */
@HiltViewModel
class TaNavViewModel
@Inject
constructor(
    private val appPreferences: AppPreferences,
    taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val jrwiDownloads: JrwiDownloads,
    private val jrwiLookup: JrwiJellyfinLookup,
    private val jrwiHandOvers: JrwiHandOvers,
) : ViewModel() {
    /** The server address, for the images it serves. */
    val baseUrl =
        appPreferences
            .observe(appPreferences.tubeArchivistUrl)
            .map { url -> url?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, taApi.baseUrl)

    init {
        // Progress made offline, and details of earlier downloads
        if (!appPreferences.getValue(appPreferences.offlineMode)) {
            viewModelScope.launch { taOfflineStore.sync() }
            // Downloaded JRWI videos the archive handed over to TubeArchivist, swapped for its own
            viewModelScope.launch { jrwiHandOvers.check() }
        }
    }

    /** The TubeArchivist video of a downloaded Jellyfin item, so it opens on that page. */
    fun downloadedVideoId(itemId: UUID): String? = taOfflineStore.videoIdForItem(itemId)

    /**
     * The JRWI episode of a Jellyfin item, so it opens on the episode's page: kept with the video's
     * download from the moment it starts, or known from looking it up before. TubeArchivist's
     * copies of YouTube videos open on their TubeArchivist page, though they're kept with their
     * episode too.
     */
    fun jrwiItemId(itemId: UUID): Long? =
        jrwiDownloads
            .savedVideoForEpisode(itemId.toString())
            ?.takeIf { it.youtubeId == null }
            ?.item
            ?.id ?: jrwiLookup.knownPostId(itemId)
}
