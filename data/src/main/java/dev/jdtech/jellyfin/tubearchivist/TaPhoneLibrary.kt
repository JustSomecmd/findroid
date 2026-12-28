package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.search.SearchQuery
import java.text.Normalizer
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * TubeArchivist's library as far as it's on the phone: the videos downloaded to it, with the
 * details kept with each and the mark and place the phone has for it, their channels, and the
 * playlists they're in. [TaLibrary] gives the pages this in offline mode.
 */
class TaPhoneLibrary(
    context: Context,
    private val offlineStore: TaOfflineStore,
    private val playlistCache: TaPlaylistCache,
    // Online or offline, as it is at the time
    private val repository: () -> JellyfinRepository,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Every video on the phone, the one TubeArchivist downloaded last first. */
    suspend fun downloads(): List<TaDownload> =
        withContext(Dispatchers.IO) {
            repository()
                .getDownloadedEpisodes()
                .filter { it.isDownloaded() }
                .mapNotNull { episode ->
                    offlineStore
                        .videoIdForItem(episode.id)
                        ?.let { offlineStore.savedVideo(it) }
                        ?.let { TaDownload(it.playedAs(episode), episode) }
                }
                .sortedByDescending { it.video.dateDownloaded ?: 0L }
        }

    private suspend fun all(): List<TaVideo> = downloads().map { it.video }

    // As TubeArchivist's own requests for these, all on one page

    /** The videos of a [channel] or [type], by when they were downloaded or [sort] says. */
    suspend fun videos(
        channel: String? = null,
        watch: String? = null,
        sort: String? = null,
        order: String? = null,
        type: String? = null,
    ): TaPage<TaVideo> {
        val found =
            all().filter { video ->
                (channel == null || video.channel?.id == channel) &&
                    (type == null || (video.type ?: "videos") == type) &&
                    (watch != "unwatched" || video.player?.watched != true)
            }
        val sorted =
            if (sort == "published") found.sortedByDescending { it.published.orEmpty() } else found
        return onePage(if (order == "asc") sorted.reversed() else sorted)
    }

    suspend fun video(videoId: String): TaVideo? = all().firstOrNull { it.youtubeId == videoId }

    /** The channels with a video on the phone, by name, each as kept with its newest video. */
    suspend fun channels(subscribedOnly: Boolean = false): TaPage<TaChannel> =
        onePage(
            all()
                .mapNotNull { it.channel }
                .groupBy { it.id }
                .map { (_, kept) -> kept.maxBy { it.lastRefresh.orEmpty() } }
                .filter { !subscribedOnly || it.subscribed }
                .sortedBy { it.name.lowercase() }
        )

    suspend fun channel(channelId: String): TaChannel? =
        channels().data.firstOrNull { it.id == channelId }

    /** Which of a channel's tabs have anything on the phone. */
    suspend fun channelNav(channelId: String): TaChannelNav {
        val types = videos(channel = channelId).data.map { it.type ?: "videos" }.toSet()
        return TaChannelNav(
            hasPlaylists = playlists(channelId).data.isNotEmpty(),
            hasVideos = "videos" in types,
            hasStreams = "streams" in types,
            hasShorts = "shorts" in types,
        )
    }

    /** What a channel's videos on the phone come to. */
    suspend fun channelTotals(channelId: String): TaChannelTotals {
        val videos = videos(channel = channelId).data
        return TaChannelTotals(
            count = videos.size.toLong(),
            mediaSize = videos.sumOf { it.mediaSize ?: 0L },
            duration = videos.sumOf { it.player?.duration ?: 0.0 }.toLong(),
        )
    }

    /** The playlists that have a video on the phone, as last seen, with only what's on it. */
    suspend fun playlists(channel: String? = null): TaPage<TaPlaylist> {
        val videos = all()
        return onePage(
            playlistCache
                .loadPlaylists()
                .filter { channel == null || it.channelId == channel }
                .mapNotNull { playlist ->
                    val count = videosIn(playlist, videos).size
                    playlist.takeIf { count > 0 }?.copy(entryCount = count)
                }
        )
    }

    /** A playlist with its videos on the phone in its own order, or null when it was never seen. */
    suspend fun playlist(playlistId: String): TaPlaylistContent? {
        val playlist =
            playlistCache.loadPlaylist(playlistId)?.playlist
                ?: playlistCache.loadPlaylists().firstOrNull { it.id == playlistId }
                ?: return null
        val videos = videosIn(playlist, all())
        return TaPlaylistContent(
            playlist = playlist.copy(entryCount = videos.size),
            videos = videos,
            saved = true,
            complete = true,
        )
    }

    /**
     * Which of [videos] are in [playlist]: in the order of its entries when they're known, which
     * they are once it was opened, else those that say they're in it.
     */
    private suspend fun videosIn(playlist: TaPlaylist, videos: List<TaVideo>): List<TaVideo> {
        val entries =
            playlist.entries.ifEmpty {
                playlistCache.loadPlaylist(playlist.id)?.playlist?.entries.orEmpty()
            }
        if (entries.isEmpty()) return videos.filter { playlist.id in it.playlist }
        val byId = videos.associateBy { it.youtubeId }
        return entries.mapNotNull { byId[it.youtubeId] }
    }

    // Continue watching

    /**
     * The videos on the phone that are part way through, as Continue watching had them, those it
     * didn't have last. [lastPlayed] says when, which goes before this order.
     */
    suspend fun continueWatching(): List<TaVideo> {
        val order = prefs.getString(KEY_CONTINUE, null)?.split('\n').orEmpty()
        val leftOut = prefs.getStringSet(KEY_CONTINUE_LEFT_OUT, null).orEmpty()
        return partWay()
            // Back on it once it's played here again
            .filter { it.youtubeId !in leftOut || playedHere(it.youtubeId) != null }
            .sortedBy { video ->
                order.indexOf(video.youtubeId).let { if (it < 0) Int.MAX_VALUE else it }
            }
    }

    /**
     * When each of [videoIds] was last played, in milliseconds: as the servers had it when they
     * were last asked, or here since then without a connection. 0 when neither is known.
     */
    fun lastPlayed(videoIds: Collection<String>): Map<String, Long> {
        val there =
            prefs
                .getString(KEY_CONTINUE_PLAYED, null)
                .orEmpty()
                .lines()
                .mapNotNull { line ->
                    val at = line.substringAfterLast(' ').toLongOrNull()
                    at?.let { line.substringBeforeLast(' ') to it }
                }
                .toMap()
        return videoIds.associateWith { maxOf(there[it] ?: 0L, playedHere(it) ?: 0L) }
    }

    /** When a video was played here without a connection, or null once that was sent. */
    private fun playedHere(videoId: String): Long? =
        offlineStore.pendingProgressTime(videoId)?.let {
            runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
        }

    private suspend fun partWay(): List<TaVideo> =
        all().filter { it.player?.watched != true && (it.player?.position ?: 0.0) > 0 }

    /** Whether sizes are in GB rather than GiB, as TubeArchivist had it when it was last asked. */
    var metricSizes: Boolean
        get() = prefs.getBoolean(KEY_METRIC_SIZES, false)
        set(value) = prefs.edit().putBoolean(KEY_METRIC_SIZES, value).apply()

    /**
     * Keeps Continue watching as the servers had it, for [continueWatching]: its [order], when each
     * video was last played ([playedAt], in milliseconds), and what the coordinator left out though
     * it's part way through, such as a video taken off it. [listed] is all the coordinator has on
     * it, or null when that isn't known.
     */
    suspend fun keepContinue(
        order: List<String>,
        playedAt: Map<String, Long>,
        listed: List<String>?,
    ) {
        val leftOut = listed?.let { on -> partWay().map { it.youtubeId }.toSet() - on.toSet() }
        prefs
            .edit()
            .putString(KEY_CONTINUE, order.joinToString("\n"))
            .putString(
                KEY_CONTINUE_PLAYED,
                playedAt.entries.joinToString("\n") { (videoId, at) -> "$videoId $at" },
            )
            .putStringSet(KEY_CONTINUE_LEFT_OUT, leftOut)
            .apply()
    }

    // Search

    /**
     * What on the phone [query] finds, forgiving typos as [SearchQuery] does: channels and
     * playlists by their name, and videos by their title, then all of a channel that's found, then
     * those with every word as typed in their tags or description.
     */
    suspend fun search(query: String): TaFound {
        val typed = SearchQuery(query)
        val words = query.searchable().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return TaFound()
        val all = all()
        val byTitle =
            all.mapNotNull { video ->
                    typed.title(video.title, video.channel?.name)?.let { video to it }
                }
                .sortedBy { it.second }
                .map { it.first }
        val channels = typed.search(channels().data) { it.name }
        // As typed when there are any: "cars" isn't after a channel about cats too
        val found = channels.filter { !it.second.near }.ifEmpty { channels }
        val foundIds = found.map { it.first.id }.toSet()
        val inText = all.filter { video ->
            (listOf(video.title, video.channel?.name, video.description) + video.tags)
                .joinToString(" ") { it.orEmpty() }
                .searchable()
                .let { text -> words.all { it in text } }
        }
        val videos =
            (byTitle + all.filter { it.channel?.id in foundIds } + inText).distinctBy {
                it.youtubeId
            }
        return TaFound(
            channels = channels.map { it.first },
            playlists = typed.search(playlists().data) { it.name }.map { it.first },
            videos = onePage(videos),
        )
    }

    private fun <T> onePage(items: List<T>) =
        TaPage(items, TaPaginate(currentPage = 1, lastPage = 1, totalHits = items.size))

    private companion object {
        const val PREFS_NAME = "tubearchivist_phone_library"
        const val KEY_CONTINUE = "continue_order"
        const val KEY_CONTINUE_PLAYED = "continue_played"
        const val KEY_CONTINUE_LEFT_OUT = "continue_left_out"
        const val KEY_METRIC_SIZES = "metric_sizes"
    }
}

/** A TubeArchivist video on the phone: the [video] as kept with it, and what it is in Jellyfin. */
data class TaDownload(val video: TaVideo, val episode: FindroidEpisode)

/**
 * The video with the mark and place the phone has for [episode], its download, which the details
 * kept with the download are behind.
 */
fun TaVideo.playedAs(episode: FindroidEpisode): TaVideo {
    val duration = player?.duration?.takeIf { it > 0 } ?: (episode.runtimeTicks / TICKS_PER_SECOND)
    val position = if (episode.played) 0.0 else episode.playbackPositionTicks / TICKS_PER_SECOND
    return copy(
        player =
            (player ?: TaPlayer()).copy(
                watched = episode.played,
                duration = duration,
                position = position,
                progress =
                    if (position > 0 && duration > 0) position / duration * PERCENT else null,
            )
    )
}

/** Small letters without accents, so "Pokemon" finds "Pokémon". */
fun String.searchable(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "")

private val ACCENTS = Regex("\\p{Mn}+")
private const val PERCENT = 100.0
