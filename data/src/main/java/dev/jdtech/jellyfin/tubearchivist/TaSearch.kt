package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorFound
import dev.jdtech.jellyfin.search.SearchQuery
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** What a search found, each kind the best first. */
data class TaFound(
    val channels: List<TaChannel> = emptyList(),
    val playlists: List<TaPlaylist> = emptyList(),
    /** The first page of them. */
    val videos: TaPage<TaVideo> = TaPage(),
    /**
     * The channels whose downloads on the phone show along with the rest: those found as typed, or
     * when there are none, those found by forgiving a typo.
     */
    val withDownloads: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = channels.isEmpty() && playlists.isEmpty() && videos.data.isEmpty()
}

/**
 * Searches TubeArchivist's channels, playlists and videos, forgiving typos: with a coordinator that
 * has all their names it answers alone. Without one TubeArchivist is asked, which forgives little,
 * and the names of the channels and playlists are gone through here by the coordinator's rules
 * ([SearchQuery]). In offline mode it's what's on the phone, by the same rules.
 */
class TaSearch(
    private val taApi: TaApi,
    private val coordinatorApi: CoordinatorApi,
    private val phone: TaPhoneLibrary,
    private val playlistCache: TaPlaylistCache,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The last search was the coordinator's, which answers at once, so it can be asked sooner. */
    @Volatile
    var quick = false
        private set

    suspend fun search(query: String): TaFound {
        if (!taApi.isOnline) return phone.search(query)
        val found = coordinators(query)
        quick = found != null
        return found ?: tubeArchivists(query)
    }

    /** The next [page] of the videos of a search that said there are more. */
    suspend fun videos(query: String, page: Int): TaPage<TaVideo> {
        val answer =
            coordinatorApi.search(
                query,
                channels = 0,
                playlists = 0,
                videos = VIDEOS,
                videosPage = page,
            )
        return page(answer.videos.map { it.item }, page, answer.total.videos)
    }

    // The coordinator's answer, or null when it's TubeArchivist's to give
    private suspend fun coordinators(query: String): TaFound? {
        // TubeArchivist's own way of searching for one kind only, such as "channel:"
        if (KEYWORD.containsMatchIn(query) || !coordinatorApi.isConfigured) return null
        return try {
            if (!coordinatorApi.has(CoordinatorFeature.SEARCH)) return null
            val answer = coordinatorApi.search(query, videos = VIDEOS)
            // It doesn't have the titles yet, just after its update
            if (answer.indexed == null) return null
            val channels =
                answer.channels.mapNotNull { found ->
                    found.item.channel?.let { CoordinatorFound(it, found.near) }
                }
            TaFound(
                channels = channels.map { it.item },
                playlists = answer.playlists.map { it.item },
                videos = page(answer.videos.map { it.item }, 1, answer.total.videos),
                withDownloads = withDownloads(channels),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator could not search")
            null
        }
    }

    private suspend fun tubeArchivists(query: String): TaFound = coroutineScope {
        val asked = async { taApi.search(query) }
        if (KEYWORD.containsMatchIn(query)) return@coroutineScope asked.await().found()
        val typed = SearchQuery(query)
        // Read whole the first time, which can take longer than is worth waiting for
        val names = withTimeoutOrNull(NAMES_WAIT_MS) { everyChannel().await() }.orEmpty()
        val channels = typed.search(names) { it.name }
        val playlists = typed.search(playlistCache.loadPlaylists()) { it.name }
        asked
            .await()
            .found(
                channels =
                    channels.map { (channel, match) -> CoordinatorFound(channel, match.near) },
                playlists = playlists.map { it.first },
            )
    }

    // What TubeArchivist found after what was found here, which knows the better ones
    private fun TaSearchResults.found(
        channels: List<CoordinatorFound<TaChannel>> = emptyList(),
        playlists: List<TaPlaylist> = emptyList(),
    ): TaFound {
        val all =
            (channels + this.channels.map { CoordinatorFound(it, near = channels.isNotEmpty()) })
                .distinctBy { it.item.id }
        return TaFound(
            channels = all.map { it.item }.take(NAMES),
            playlists = (playlists + this.playlists).distinctBy { it.id }.take(NAMES),
            videos = TaPage(videos),
            withDownloads = withDownloads(all.take(NAMES)),
        )
    }

    private var channelsRead: Triple<String?, Long, Deferred<List<TaChannel>>>? = null

    // Every channel of the server, read again once a while has gone by
    private fun everyChannel(): Deferred<List<TaChannel>> =
        synchronized(this) {
            val now = System.currentTimeMillis()
            channelsRead
                ?.takeIf { (from, at, _) -> from == taApi.baseUrl && now - at < CHANNELS_KEPT_MS }
                ?.let {
                    return it.third
                }
            val reading = scope.async {
                try {
                    readChannels()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not read the channels to search in")
                    synchronized(this@TaSearch) { channelsRead = null }
                    emptyList()
                }
            }
            channelsRead = Triple(taApi.baseUrl, now, reading)
            reading
        }

    private suspend fun readChannels(): List<TaChannel> = coroutineScope {
        val first = taApi.getChannels(1)
        val rest = (2..(first.paginate?.lastPage ?: 1)).toList()
        first.data +
            rest.chunked(PAGES_AT_ONCE).flatMap { pages ->
                pages.map { async { taApi.getChannels(it).data } }.awaitAll().flatten()
            }
    }

    private fun withDownloads(channels: List<CoordinatorFound<TaChannel>>): Set<String> =
        channels.filter { !it.near }.ifEmpty { channels }.map { it.item.id }.toSet()

    private fun page(videos: List<TaVideo>, page: Int, total: Int) =
        TaPage(videos, TaPaginate(page, (total + VIDEOS - 1) / VIDEOS, total))

    private companion object {
        val KEYWORD = Regex("^\\s*(simple|video|channel|playlist|full):", RegexOption.IGNORE_CASE)
        const val VIDEOS = 30
        const val NAMES = 10
        const val NAMES_WAIT_MS = 1_500L
        const val CHANNELS_KEPT_MS = 10 * 60_000L
        const val PAGES_AT_ONCE = 4
    }
}
