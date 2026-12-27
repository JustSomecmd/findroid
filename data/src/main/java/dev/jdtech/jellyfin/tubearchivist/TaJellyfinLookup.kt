package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.links.ServerLinks
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** Name the TubeArchivist Jellyfin plugin stores its IDs under. */
private const val PROVIDER_NAME = "TubeArchivist"

// TubeArchivist keeps each video as <channel ID>/<video ID>.mp4
private val VIDEO_FILE_REGEX =
    Regex("""(?:^|[/\\])UC[A-Za-z0-9_-]{22}[/\\]([A-Za-z0-9_-]{11})\.[A-Za-z0-9]+$""")
private val CHANNEL_FOLDER_REGEX = Regex("""(?:^|[/\\])(UC[A-Za-z0-9_-]{22})[/\\]?$""")

private val LOOKUP_FIELDS = listOf(ItemFields.PROVIDER_IDS, ItemFields.PATH)

/**
 * The TubeArchivist ID of a Jellyfin item: the video ID of an episode or the channel ID of a show.
 * Read from the plugin's provider ID, or else from the file name, which TubeArchivist sets to the
 * video ID (and the folder to the channel ID).
 */
fun BaseItemDto.tubeArchivistId(): String? {
    providerIds
        ?.entries
        ?.firstOrNull { it.key.equals(PROVIDER_NAME, ignoreCase = true) }
        ?.value
        ?.takeIf { it.isNotBlank() }
        ?.let {
            return it
        }
    val itemPath = path ?: mediaSources?.firstOrNull()?.path ?: return null
    return when (type) {
        BaseItemKind.EPISODE,
        BaseItemKind.VIDEO,
        BaseItemKind.MOVIE -> VIDEO_FILE_REGEX.find(itemPath)?.groupValues?.get(1)
        BaseItemKind.SERIES -> CHANNEL_FOLDER_REGEX.find(itemPath)?.groupValues?.get(1)
        else -> null
    }
}

/**
 * Finds the Jellyfin copies of TubeArchivist videos and channels, so they can be played and
 * downloaded through Jellyfin, and the other way around. Asks the media coordinator's link table
 * first, where it has one; searches Jellyfin itself otherwise. Results are kept for the session.
 */
class TaJellyfinLookup(
    private val jellyfinApi: JellyfinApi,
    private val links: ServerLinks,
    /** False in offline mode: then only what's already known is answered, Jellyfin isn't asked. */
    private val online: () -> Boolean = { true },
) {
    private val episodeIds = ConcurrentHashMap<String, UUID>()
    private val seriesIds = ConcurrentHashMap<String, UUID>()
    private val videoIds = ConcurrentHashMap<UUID, String>()

    /** The Jellyfin episode of a TubeArchivist video, or null if Jellyfin doesn't have it (yet). */
    suspend fun findEpisodeId(
        videoId: String,
        title: String,
        channelId: String?,
        channelName: String?,
    ): UUID? =
        withContext(Dispatchers.IO) {
            episodeIds[videoId]?.let {
                return@withContext it
            }
            links.youtube(videoId)?.jellyfinFromTa?.let {
                episodeIds[videoId] = it
                videoIds[it] = videoId
                return@withContext it
            }
            if (!online()) return@withContext null
            val userId = jellyfinApi.userId ?: return@withContext null

            // A search by title is usually enough
            val searchTerm = title.trim().take(SEARCH_LENGTH)
            if (searchTerm.isNotEmpty()) {
                val found =
                    try {
                        jellyfinApi.libraryApi
                            .getItems(
                                userId = userId,
                                searchTerm = searchTerm,
                                includeItemTypes = listOf(BaseItemKind.EPISODE),
                                recursive = true,
                                fields = LOOKUP_FIELDS,
                                limit = 25,
                                enableUserData = false,
                            )
                            .content
                            .items
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        emptyList()
                    }
                remember(found)
                episodeIds[videoId]?.let {
                    return@withContext it
                }
            }

            // Otherwise go through every episode of the channel
            val seriesId =
                channelId?.let { findSeriesId(it, channelName) } ?: return@withContext null
            rememberEpisodesOf(seriesId, userId)
            episodeIds[videoId]
        }

    /** The Jellyfin episode of a video that was looked up before, without asking anyone. */
    fun knownEpisodeId(videoId: String): UUID? = episodeIds[videoId]

    /** Goes through every episode of a channel's show. */
    private suspend fun rememberEpisodesOf(seriesId: UUID, userId: UUID) {
        val episodes =
            jellyfinApi.libraryApi
                .getItems(
                    userId = userId,
                    parentId = seriesId,
                    includeItemTypes = listOf(BaseItemKind.EPISODE),
                    recursive = true,
                    fields = LOOKUP_FIELDS,
                    enableUserData = false,
                )
                .content
                .items
        remember(episodes)
    }

    /** The Jellyfin show of a TubeArchivist channel. */
    suspend fun findSeriesId(channelId: String, channelName: String?): UUID? =
        withContext(Dispatchers.IO) {
            seriesIds[channelId]?.let {
                return@withContext it
            }
            if (!online()) return@withContext null
            val userId = jellyfinApi.userId ?: return@withContext null
            val byName =
                channelName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { name ->
                        jellyfinApi.libraryApi
                            .getItems(
                                userId = userId,
                                searchTerm = name.take(SEARCH_LENGTH),
                                includeItemTypes = listOf(BaseItemKind.SERIES),
                                recursive = true,
                                fields = LOOKUP_FIELDS,
                                limit = 25,
                                enableUserData = false,
                            )
                            .content
                            .items
                    }
                    .orEmpty()
            rememberSeries(byName)
            seriesIds[channelId]?.let {
                return@withContext it
            }
            val allSeries =
                jellyfinApi.libraryApi
                    .getItems(
                        userId = userId,
                        includeItemTypes = listOf(BaseItemKind.SERIES),
                        recursive = true,
                        fields = LOOKUP_FIELDS,
                        enableUserData = false,
                    )
                    .content
                    .items
            rememberSeries(allSeries)
            seriesIds[channelId]
        }

    /**
     * When each of the episodes last played in Jellyfin was, in milliseconds, by TubeArchivist
     * video ID. TubeArchivist doesn't keep when something was watched, but Jellyfin does.
     */
    suspend fun recentlyPlayed(limit: Int = 100): Map<String, Long> =
        withContext(Dispatchers.IO) {
            if (!online()) return@withContext emptyMap()
            val userId = jellyfinApi.userId ?: return@withContext emptyMap()
            val items =
                jellyfinApi.libraryApi
                    .getItems(
                        userId = userId,
                        includeItemTypes = listOf(BaseItemKind.EPISODE),
                        recursive = true,
                        sortBy = listOf(ItemSortBy.DATE_PLAYED),
                        sortOrder = listOf(SortOrder.DESCENDING),
                        fields = LOOKUP_FIELDS,
                        limit = limit,
                        enableImages = false,
                    )
                    .content
                    .items
            remember(items)
            items
                .mapNotNull { item ->
                    // Jellyfin's client gives it in the phone's own time zone
                    val playedAt = item.userData?.lastPlayedDate?.atZone(ZoneId.systemDefault())
                    val videoId = item.tubeArchivistId()
                    if (videoId == null || playedAt == null) null
                    else videoId to playedAt.toInstant().toEpochMilli()
                }
                .toMap()
        }

    /**
     * Asks the coordinator for the Jellyfin copies of many videos at once, so [findEpisodeId] has
     * them without a request each. Does nothing without a coordinator that has links.
     */
    suspend fun prefetch(videoIds: Collection<String>) {
        val missing = videoIds.filter { !episodeIds.containsKey(it) }
        if (missing.isEmpty()) return
        links.youtube(missing).forEach { (videoId, link) ->
            link.jellyfinFromTa?.let {
                episodeIds[videoId] = it
                this.videoIds[it] = videoId
            }
        }
    }

    /**
     * As [prefetch], for videos that are all [channel]'s: those the coordinator doesn't have are
     * found by going through the channel's show in Jellyfin, once for all of them.
     */
    suspend fun prefetch(videoIds: Collection<String>, channel: TaChannel?) =
        withContext(Dispatchers.IO) {
            prefetch(videoIds)
            if (channel == null || videoIds.all(episodeIds::containsKey) || !online()) {
                return@withContext
            }
            val userId = jellyfinApi.userId ?: return@withContext
            val seriesId = findSeriesId(channel.id, channel.name) ?: return@withContext
            rememberEpisodesOf(seriesId, userId)
        }

    /** The TubeArchivist video ID of a Jellyfin item, or null if it isn't from TubeArchivist. */
    suspend fun videoIdForItem(itemId: UUID): String? =
        withContext(Dispatchers.IO) {
            videoIds[itemId]?.let {
                return@withContext it
            }
            links
                .jellyfin(itemId)
                ?.takeIf { link -> link.jellyfinFromTa == itemId }
                ?.link
                ?.youtubeId
                ?.let {
                    videoIds[itemId] = it
                    episodeIds[it] = itemId
                    return@withContext it
                }
            if (!online()) return@withContext null
            val userId = jellyfinApi.userId ?: return@withContext null
            val item = jellyfinApi.libraryApi.getItem(itemId, userId).content
            val videoId = item.tubeArchivistId() ?: return@withContext null
            videoIds[itemId] = videoId
            episodeIds[videoId] = itemId
            videoId
        }

    private fun remember(items: List<BaseItemDto>) {
        items.forEach { item ->
            item.tubeArchivistId()?.let { videoId ->
                episodeIds[videoId] = item.id
                videoIds[item.id] = videoId
            }
        }
    }

    private fun rememberSeries(items: List<BaseItemDto>) {
        items.forEach { item -> item.tubeArchivistId()?.let { seriesIds[it] = item.id } }
    }

    companion object {
        private const val SEARCH_LENGTH = 60
    }
}
