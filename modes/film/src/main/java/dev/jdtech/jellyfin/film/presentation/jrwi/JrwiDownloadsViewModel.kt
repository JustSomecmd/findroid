package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDetailsKeeper
import dev.jdtech.jellyfin.jrwi.JrwiDownload
import dev.jdtech.jellyfin.jrwi.JrwiDownloader
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiKeptShow
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.repository.MediaChanges
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

/** An episode's audio or a post on the phone or on its way, with how far its download has got. */
data class JrwiDownloadEntry(
    val download: JrwiDownload,
    /** From 0 to 1 while it downloads, or null while it waits. */
    val progress: Float?,
    /** Its picture on the phone, or on the archiver until its turn in the queue. */
    val picture: String? = null,
    /** Its season and episode number, as its show's Episodes number it; null for the rest. */
    val number: JrwiEpisodeNumber? = null,
    /** How far it was played, as the archive has it, in the audio's timeline; null when unknown. */
    val watch: JrwiProgress? = null,
    /** The item kept with it, for its versions and their lengths; null until it's on the phone. */
    val item: JrwiItem? = null,
)

/**
 * The episodes whose audio is on the phone and the posts kept there, for the Downloads page, and
 * how far each downloaded episode was played, as the archive has it: the one record the item page
 * shows too (decisions 8 and 9), which the position kept with a Jellyfin download can fall behind
 * or run ahead of.
 */
@HiltViewModel
class JrwiDownloadsViewModel
@Inject
constructor(
    private val downloads: JrwiDownloads,
    private val downloader: JrwiDownloader,
    private val jrwiProgress: JrwiProgressSync,
    private val handOvers: JrwiHandOvers,
    private val detailsKeeper: JrwiDetailsKeeper,
    private val jrwiApi: JrwiApi,
) : ViewModel() {
    private val _keptShows = MutableStateFlow<Map<String, JrwiKeptShow>>(emptyMap())

    /**
     * The shows of the downloads, as kept on the phone, by show ID: for each show's picture and
     * tabs on JRWI's Downloads, with or without a connection.
     */
    val keptShows: StateFlow<Map<String, JrwiKeptShow>> = _keptShows.asStateFlow()

    /** The shows' IDs in the order Shows lists them. */
    val showOrder: StateFlow<List<String>> = downloads.showOrder

    private var showsJob: Job? = null

    // The item kept with each episode's audio, or the post itself, read once it's on the phone
    private val keptItems = ConcurrentHashMap<Long, JrwiItem>()

    // How far each downloaded episode was played: its audio's by JRWI item ID, in the audio's
    // timeline, and its video's by Jellyfin episode ID, in the video's
    private val audioWatch = MutableStateFlow<Map<Long, JrwiProgress>>(emptyMap())
    private val _videoWatch = MutableStateFlow<Map<String, JrwiProgress>>(emptyMap())

    /** How far each downloaded archived video was played, by its Jellyfin episode ID. */
    val videoWatch: StateFlow<Map<String, JrwiProgress>> = _videoWatch.asStateFlow()

    private var watchJob: Job? = null

    private val _tubeArchivist = MutableStateFlow<Map<String, JrwiTaVideo>>(emptyMap())

    /**
     * TubeArchivist's downloads that are JRWI episodes' YouTube videos, by Jellyfin episode ID, so
     * they're listed under their show and open on the episode's page.
     */
    val tubeArchivist: StateFlow<Map<String, JrwiTaVideo>> = _tubeArchivist.asStateFlow()

    private val _videoItems = MutableStateFlow<Map<String, JrwiItem>>(emptyMap())

    /**
     * The item kept with each video downloaded through Jellyfin, archived or TubeArchivist's copy,
     * by Jellyfin episode ID, for the versions it has and their lengths.
     */
    val videoItems: StateFlow<Map<String, JrwiItem>> = _videoItems.asStateFlow()

    val entries: StateFlow<List<JrwiDownloadEntry>> =
        combine(downloads.downloads, downloads.progress, audioWatch, _keptShows) {
                list,
                progress,
                watch,
                shows ->
                list.map {
                    val item = keptItem(it.itemId)
                    // An audio download made without its show's name (from an episode's page whose
                    // show hadn't loaded yet) goes under its show all the same, not Other posts
                    val showName =
                        it.showName?.takeIf(String::isNotBlank)
                            ?: item?.show?.let { show -> shows[show]?.show?.name }
                    JrwiDownloadEntry(
                        download =
                            if (showName != it.showName) it.copy(showName = showName) else it,
                        progress = progress[it.itemId],
                        picture =
                            downloads.thumbnailUri(it.itemId) ?: jrwiApi.fileUrl(it.thumbnail),
                        number = numberOf(it.itemId),
                        watch = watch[it.itemId],
                        item = item,
                    )
                }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Played since, in the app's players: read again for that episode
        viewModelScope.launch { jrwiProgress.changes.collect { loadWatch(it.itemId) } }
        // TubeArchivist's downloads of JRWI episodes, and hand-overs, as of now
        // The shows again as episodes' audio comes onto the phone or leaves it
        viewModelScope.launch {
            downloads.downloads
                .map { list -> list.filter { it.done }.map { it.itemId }.toSet() }
                .distinctUntilChanged()
                .collect { loadShows() }
        }
        viewModelScope.launch {
            loadTubeArchivist()
            handOvers.check()
            loadTubeArchivist()
        }
        // Again when the downloads change, such as when the check at the app's start links one
        viewModelScope.launch {
            MediaChanges.changes.filterIsInstance<MediaChanges.Downloads>().collect {
                loadTubeArchivist()
                loadShows()
            }
        }
    }

    private suspend fun loadTubeArchivist() {
        val saved = withContext(Dispatchers.IO) { downloads.savedVideos() }
        _videoItems.value = saved.associate { it.episodeId to it.item }
        _tubeArchivist.value =
            withContext(Dispatchers.Default) {
                saved
                    .filter { it.youtubeId != null }
                    .associate { saved ->
                        val item = saved.item
                        val episode = item.episode?.takeIf { "episodes" in item.ownTabs }
                        saved.episodeId to
                            JrwiTaVideo(
                                itemId = item.id,
                                showName = saved.showName,
                                title = item.title,
                                number = episode?.let { JrwiEpisodeNumber(item.season ?: 1, it) },
                                showId = item.show,
                            )
                    }
            }
    }

    /**
     * Reads how far each downloaded episode was played, from the archive, or without a connection
     * from what was last saved on the phone; [itemId] reads only that episode's. One that can't be
     * read at all keeps the position its download has.
     */
    fun loadWatch(itemId: Long? = null) {
        if (itemId == null) watchJob?.cancel()
        val job =
            viewModelScope.launch(Dispatchers.IO) {
                if (itemId == null) loadTubeArchivist()
                val videos =
                    downloads.savedVideos().filter { itemId == null || it.item.id == itemId }
                val audio =
                    downloads.downloads.value
                        .filter { it.isAudio && (itemId == null || it.itemId == itemId) }
                        .mapNotNull { downloads.savedItem(it.itemId) }
                val limit = Semaphore(WATCH_READS)
                coroutineScope {
                    val readVideos = videos.map { saved ->
                        async {
                            limit.withPermit {
                                readWatch(saved.item, audio = false)?.let { saved.episodeId to it }
                            }
                        }
                    }
                    val readAudio = audio.map { item ->
                        async {
                            limit.withPermit {
                                readWatch(item, audio = true)?.let { item.id to it }
                            }
                        }
                    }
                    val videoResults = readVideos.awaitAll().filterNotNull().toMap()
                    val audioResults = readAudio.awaitAll().filterNotNull().toMap()
                    _videoWatch.update { if (itemId == null) videoResults else it + videoResults }
                    audioWatch.update { if (itemId == null) audioResults else it + audioResults }
                }
            }
        if (itemId == null) watchJob = job
    }

    private suspend fun readWatch(item: JrwiItem, audio: Boolean): JrwiProgress? =
        try {
            jrwiProgress.progress(item, audio)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "No progress for downloaded ${item.id}")
            null
        }

    /** The item kept with a download, once it's on the phone; asked again until it is. */
    private fun keptItem(itemId: Long): JrwiItem? =
        keptItems[itemId] ?: downloads.savedItem(itemId)?.also { keptItems[itemId] = it }

    /** The kept item's season and number, once it's on the phone. */
    private fun numberOf(itemId: Long): JrwiEpisodeNumber? {
        val item = keptItem(itemId) ?: return null
        val episode = item.episode?.takeIf { "episodes" in item.ownTabs }
        return episode?.let { JrwiEpisodeNumber(item.season ?: 1, it) }
    }

    fun remove(itemId: Long) = downloader.remove(itemId)

    /** Reads the shows kept with the downloads, and with a connection again once they're fresh. */
    fun loadShows() {
        if (showsJob?.isActive == true) return
        showsJob =
            viewModelScope.launch(Dispatchers.IO) {
                _keptShows.value = downloads.keptShows().associateBy { it.show.id }
                detailsKeeper.update()
                _keptShows.value = downloads.keptShows().associateBy { it.show.id }
            }
    }

    private companion object {
        // Progress read from the archive at once
        const val WATCH_READS = 4
    }
}

/** A TubeArchivist download that's a JRWI episode's YouTube video, as JRWI's Downloads list it. */
data class JrwiTaVideo(
    val itemId: Long,
    val showName: String?,
    val title: String,
    val number: JrwiEpisodeNumber?,
    /** The archiver's ID of its show. */
    val showId: String? = null,
)
