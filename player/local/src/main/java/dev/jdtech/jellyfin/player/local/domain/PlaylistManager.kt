package dev.jdtech.jellyfin.player.local.domain

import androidx.core.net.toUri
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.models.FindroidChapter
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.player.core.domain.models.ExternalSubtitle
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.core.domain.models.TrickplayInfo
import dev.jdtech.jellyfin.playqueue.PlayOrder
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaEpisodeFinder
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlayablePlaylist
import dev.jdtech.jellyfin.utils.DownloadRemover
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

/**
 * What plays before and after the video playing: the rest of a TubeArchivist playlist, a Jellyfin
 * playlist, or the season the video is of. The play queue goes before all of these and is the
 * players' own; its videos only pass through here to be looked up ([queued]).
 */
class PlaylistManager
@Inject
internal constructor(
    private val repository: JellyfinRepository,
    appPreferences: AppPreferences,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val taEpisodes: TaEpisodeFinder,
    private val downloadRemover: DownloadRemover,
) {
    /** One of the videos to play through, looked up only once it's needed. */
    private sealed interface Entry {
        data class Jellyfin(val item: FindroidItem) : Entry

        data class TubeArchivist(val videoId: String, val title: String) : Entry
    }

    private var order = PlayOrder<Entry>(emptyList())

    // The TubeArchivist playlist to play from, until the video it starts at is known
    private var taEntries: List<Entry.TubeArchivist> = emptyList()

    // The Jellyfin episodes found for its videos so far
    private val taEpisodeIds = mutableMapOf<String, UUID>()

    /**
     * Plays the videos of a TubeArchivist playlist before and after the one it starts at, instead
     * of the show's other episodes. Set before [getInitialItem]; null plays the show as usual.
     */
    fun setTubeArchivistPlaylist(playlist: TaPlayablePlaylist?) {
        taEntries = playlist?.entries.orEmpty().map { Entry.TubeArchivist(it.youtubeId, it.title) }
        taEpisodeIds.clear()
        order = PlayOrder(emptyList())
    }

    /** The TubeArchivist video playing from the playlist, if one is. */
    val currentTaVideoId: String?
        get() = (order.current as? Entry.TubeArchivist)?.videoId

    /** The playlist's video after the one playing, if there is one. */
    val nextTaVideoId: String?
        get() =
            if (order.current == null) null
            else (order.following.firstOrNull() as? Entry.TubeArchivist)?.videoId

    /** The playlist's videos in the order they play in. */
    val taVideoIds: List<String>
        get() =
            order.items
                .mapNotNull { (it as? Entry.TubeArchivist)?.videoId }
                .ifEmpty { taEntries.map { it.videoId } }

    /** The title of the playlist's first video, which a looping playlist goes back to. */
    val firstTaTitle: String?
        get() = (order.items.firstOrNull() as? Entry.TubeArchivist)?.title

    /** Whether the videos play in a random order, the one playing first. */
    var shuffled: Boolean
        get() = order.isShuffled
        set(value) {
            if (value != order.isShuffled) {
                order = if (value) order.shuffled() else order.unshuffled()
            }
        }

    /**
     * Goes back to the first of the playlist's videos that Jellyfin has, from its start, for a
     * playlist that loops.
     */
    suspend fun restart(): PlayerItem? {
        val start = order.atStart()
        for (entry in start.following) {
            val item = load(entry) ?: continue
            order = start.at { it == entry } ?: continue
            return item.toPlayerItem(null, 0L)
        }
        return null
    }

    /**
     * Moves to one of the playlist's videos, picked from the playlist in the player, from where it
     * was left off. Null if it isn't in the playlist or Jellyfin doesn't have it.
     */
    suspend fun startAt(videoId: String): PlayerItem? {
        val target = order.at { it is Entry.TubeArchivist && it.videoId == videoId } ?: return null
        val item = target.current?.let { load(it) } ?: return null
        order = target
        return item.toPlayerItem(null, item.playbackPositionTicks.div(TICKS_PER_MS))
    }

    /**
     * A video of the play queue, from where it was left off, or from the start when it was watched.
     * Null when Jellyfin doesn't have it or can't be asked.
     */
    suspend fun queued(entry: PlayQueueEntry): QueuedItem? =
        try {
            val id =
                entry.itemId?.let { UUID.fromString(it) }
                    ?: entry.videoId?.let { taEpisodes.findOrNull(it, entry.title) }
            val kind =
                if (entry.kind == BaseItemKind.MOVIE.serialName) BaseItemKind.MOVIE
                else BaseItemKind.EPISODE
            id?.let {
                val item =
                    if (kind == BaseItemKind.MOVIE) repository.getMovie(it)
                    else repository.getEpisode(it)
                val position = if (item.played) 0L else item.playbackPositionTicks
                QueuedItem(entry, kind, item.toPlayerItem(null, position.div(TICKS_PER_MS)))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load ${entry.key} from the play queue")
            null
        }

    /** The Jellyfin item of one of the videos, or null when Jellyfin doesn't have it. */
    private suspend fun load(entry: Entry): FindroidItem? =
        when (entry) {
            is Entry.Jellyfin -> entry.item
            is Entry.TubeArchivist -> episodeId(entry)?.let { repository.getEpisode(it) }
        }

    private suspend fun episodeId(entry: Entry.TubeArchivist): UUID? =
        taEpisodeIds[entry.videoId]
            ?: taEpisodes.findOrNull(entry.videoId, entry.title)?.also {
                taEpisodeIds[entry.videoId] = it
            }

    private suspend fun itemId(entry: Entry): UUID? =
        when (entry) {
            is Entry.Jellyfin -> entry.item.id
            is Entry.TubeArchivist -> episodeId(entry)
        }

    /** The video before the one playing. [have] as for [getNextPlayerItem]. */
    suspend fun getPreviousPlayerItem(have: List<PlayerItem> = emptyList()): PlayerItem? =
        firstPlayable(if (order.current == null) emptyList() else order.preceding, have)

    /**
     * The video after the one playing, passing over those Jellyfin doesn't have. One of [have], the
     * videos the player already has, is given back rather than loaded again.
     */
    suspend fun getNextPlayerItem(have: List<PlayerItem> = emptyList()): PlayerItem? =
        firstPlayable(if (order.current == null) emptyList() else order.following, have)

    private suspend fun firstPlayable(
        entries: List<Entry>,
        have: List<PlayerItem>,
    ): PlayerItem? {
        for (entry in entries) {
            val id = itemId(entry) ?: continue
            have
                .firstOrNull { it.itemId == id }
                ?.let {
                    return it
                }
            return try {
                load(entry)?.toPlayerItem(null, 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Could not load $id, which plays around the current video")
                null
            }
        }
        return null
    }

    /**
     * Moves to the video [itemId] of those being played through, nearest first. False when it isn't
     * one of them.
     */
    fun moveTo(itemId: UUID): Boolean {
        val near = listOfNotNull(order.current) + order.following.take(1) + order.preceding.take(1)
        val entry = near.firstOrNull { it.isItem(itemId) }
        order = order.at { if (entry != null) it === entry else it.isItem(itemId) } ?: return false
        return true
    }

    private fun Entry.isItem(itemId: UUID): Boolean =
        when (this) {
            is Entry.Jellyfin -> item.id == itemId
            is Entry.TubeArchivist -> taEpisodeIds[videoId] == itemId
        }

    /** A Jellyfin episode as a player item, from its start, such as a JRWI show's next episode. */
    suspend fun episodePlayerItem(itemId: UUID): PlayerItem =
        repository.getEpisode(itemId).toPlayerItem(null, 0L)

    /** Quality used for streamed items. Changing it applies to items loaded from then on. */
    var quality: StreamQuality =
        StreamQuality.fromKey(appPreferences.getValue(appPreferences.playerStreamQuality))

    /**
     * The video to start with: [itemId] itself, or the one to watch next of a show, the first of a
     * season or playlist. Null when there's nothing to play in it.
     */
    suspend fun getInitialItem(
        itemId: UUID,
        itemKind: BaseItemKind,
        mediaSourceIndex: Int? = null,
        startFromBeginning: Boolean = false,
    ): PlayerItem? {
        Timber.d("Retrieving initial player item")
        val (start, items) =
            when (itemKind) {
                BaseItemKind.MOVIE -> repository.getMovie(itemId).let { it to listOf(it) }
                BaseItemKind.EPISODE -> {
                    val episode = repository.getEpisode(itemId)
                    episode to seasonEpisodes(episode.seriesId, episode.seasonId)
                }
                BaseItemKind.SEASON -> {
                    val episodes = seasonEpisodes(repository.getSeason(itemId).seriesId, itemId)
                    episodes.firstOrNull() to episodes
                }
                BaseItemKind.SERIES -> {
                    val nextUp = repository.getNextUp(itemId).firstOrNull()
                    val seasonId =
                        nextUp?.seasonId ?: repository.getSeasons(itemId).firstOrNull()?.id
                    val episodes = seasonId?.let { seasonEpisodes(itemId, it) }.orEmpty()
                    // Nothing when the season has no episodes to play, the next one included
                    (nextUp ?: episodes.firstOrNull()).takeIf { episodes.isNotEmpty() } to episodes
                }
                BaseItemKind.PLAYLIST ->
                    repository.getPlaylistItems(itemId).let { it.firstOrNull() to it }
                else -> null to emptyList<FindroidItem>()
            }
        if (start == null) return null

        order =
            startInTubeArchivist(start.id)
                ?: PlayOrder<Entry>(items.map { Entry.Jellyfin(it) }).let { all ->
                    all.at { it.isItem(start.id) } ?: all
                }
        val position = if (startFromBeginning) 0 else start.playbackPositionTicks.div(TICKS_PER_MS)
        return start.toPlayerItem(mediaSourceIndex, position)
    }

    private suspend fun seasonEpisodes(seriesId: UUID, seasonId: UUID): List<FindroidItem> =
        repository
            .getEpisodes(
                seriesId = seriesId,
                seasonId = seasonId,
                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
            )
            .filter { !it.missing }

    /** The TubeArchivist playlist at the video [itemId], or null when it isn't in it. */
    private suspend fun startInTubeArchivist(itemId: UUID): PlayOrder<Entry>? {
        if (taEntries.isEmpty()) return null
        val videoId =
            try {
                taOfflineStore.videoIdForItem(itemId) ?: taJellyfinLookup.videoIdForItem(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not find the TubeArchivist video of $itemId")
                null
            } ?: return null
        taEpisodeIds[videoId] = itemId
        return PlayOrder<Entry>(taEntries).at { it.isItem(itemId) }
    }

    /** Loads a video the player has again with the current [quality]. */
    suspend fun reloadPlayerItem(playerItem: PlayerItem): PlayerItem {
        val id = playerItem.itemId
        val item =
            order.items.firstNotNullOfOrNull { entry ->
                (entry as? Entry.Jellyfin)?.item?.takeIf { it.id == id }
            }
                // Without a connection only the episodes on the phone are known
                ?: repository.getItem(id)
                ?: repository.getEpisode(id)
        return item.toPlayerItem(null, playerItem.playbackPosition)
    }

    private suspend fun FindroidItem.toPlayerItem(
        mediaSourceIndex: Int?,
        playbackPosition: Long,
    ): PlayerItem {
        Timber.d("Converting FindroidItem ${this.id} to PlayerItem")

        val mediaSources = repository.getMediaSources(id, true)
        // A download whose file was deleted outside the app is passed over for the server's copy
        val playable = mediaSources.filter {
            it.type != FindroidSourceType.LOCAL || File(it.path).isFile
        }
        if (playable.size < mediaSources.size) {
            Timber.i("The download of $id is gone from the phone, streaming it instead")
            downloadRemover.forgetMissingFiles()
        }
        val mediaSource =
            mediaSourceIndex?.let { mediaSources.getOrNull(it) }?.takeIf { it in playable }
                ?: playable.firstOrNull { it.type == FindroidSourceType.LOCAL }
                ?: playable.firstOrNull()
                ?: mediaSources[0]
        val isLocal = mediaSource.type == FindroidSourceType.LOCAL
        val transcodeStream =
            if (!isLocal && quality != StreamQuality.ORIGINAL) {
                try {
                    if (quality == StreamQuality.AUDIO_ONLY) {
                        repository.getAudioOnlyStream(
                            itemId = id,
                            mediaSourceId = mediaSource.id,
                            bitrate = quality.maxBitrate,
                        )
                    } else {
                        repository.getTranscodeStream(
                            itemId = id,
                            mediaSourceId = mediaSource.id,
                            maxWidth = quality.maxWidth,
                            maxHeight = quality.maxHeight,
                            maxBitrate = quality.maxBitrate,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Could not get a converted stream, playing the original")
                    null
                }
            } else {
                null
            }
        val transcodeSubtitles =
            transcodeStream?.subtitles?.mapNotNull { mediaStream ->
                val path = mediaStream.path ?: return@mapNotNull null
                ExternalSubtitle(
                    mediaStream.title,
                    mediaStream.language,
                    path.toUri(),
                    // The server may convert the subtitle, so the file type decides
                    when (path.substringBefore('?').substringAfterLast('.').lowercase()) {
                        "vtt" -> MimeTypes.TEXT_VTT
                        "ass",
                        "ssa" -> MimeTypes.TEXT_SSA
                        else -> MimeTypes.APPLICATION_SUBRIP
                    },
                )
            }
        val externalSubtitles =
            transcodeSubtitles
                ?: mediaSource.mediaStreams
                    .filter { mediaStream ->
                        mediaStream.isExternal &&
                            mediaStream.type == MediaStreamType.SUBTITLE &&
                            !mediaStream.path.isNullOrBlank()
                    }
                    .map { mediaStream ->
                        ExternalSubtitle(
                            mediaStream.title,
                            mediaStream.language,
                            mediaStream.path!!.toUri(),
                            when (mediaStream.codec) {
                                "subrip" -> MimeTypes.APPLICATION_SUBRIP
                                "webvtt" -> MimeTypes.APPLICATION_SUBRIP
                                "ass" -> MimeTypes.TEXT_SSA
                                else -> MimeTypes.TEXT_UNKNOWN
                            },
                        )
                    }
        val trickplayInfo =
            when (this) {
                is FindroidSources -> {
                    this.trickplayInfo?.get(mediaSource.id)?.let {
                        TrickplayInfo(
                            width = it.width,
                            height = it.height,
                            tileWidth = it.tileWidth,
                            tileHeight = it.tileHeight,
                            thumbnailCount = it.thumbnailCount,
                            interval = it.interval,
                            bandwidth = it.bandwidth,
                        )
                    }
                }
                else -> null
            }
        return PlayerItem(
            name = name,
            itemId = id,
            mediaSourceId = mediaSource.id,
            mediaSourceUri = transcodeStream?.url ?: mediaSource.path,
            playbackPosition = playbackPosition,
            parentIndexNumber = if (this is FindroidEpisode) parentIndexNumber else null,
            indexNumber = if (this is FindroidEpisode) indexNumber else null,
            indexNumberEnd = if (this is FindroidEpisode) indexNumberEnd else null,
            externalSubtitles = externalSubtitles,
            chapters = chapters.toPlayerChapters(),
            trickplayInfo = trickplayInfo,
            isLocal = isLocal,
            isTranscoded = transcodeStream != null,
            isAudioOnly = transcodeStream != null && quality == StreamQuality.AUDIO_ONLY,
            subtitle = (this as? FindroidEpisode)?.seriesName?.takeIf { it.isNotBlank() },
            played = played,
        )
    }

    private fun List<FindroidChapter>.toPlayerChapters(): List<PlayerChapter> {
        return this.map { chapter ->
            PlayerChapter(startPosition = chapter.startPosition, name = chapter.name)
        }
    }
}

/** A video of the play queue ([entry]), ready to play: a movie or an episode ([kind]). */
class QueuedItem(val entry: PlayQueueEntry, val kind: BaseItemKind, val item: PlayerItem)

private const val TICKS_PER_MS = 10_000
