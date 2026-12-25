package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidPerson
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidTranscodeStream
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields

interface JellyfinRepository {
    suspend fun getEpisode(itemId: UUID): FindroidEpisode

    suspend fun getMovie(itemId: UUID): FindroidMovie

    suspend fun getShow(itemId: UUID): FindroidShow

    suspend fun getSeason(itemId: UUID): FindroidSeason

    suspend fun getItem(itemId: UUID): FindroidItem?

    suspend fun getPerson(personId: UUID): FindroidPerson

    suspend fun getPersonItems(
        personIds: List<UUID>,
        includeTypes: List<BaseItemKind>? = null,
        recursive: Boolean = true,
    ): List<FindroidItem>

    suspend fun getSeasons(seriesId: UUID, offline: Boolean = false): List<FindroidSeason>

    /** The episode of the show [seriesId] to go on with, one that hasn't been started yet. */
    suspend fun getNextUp(seriesId: UUID): FindroidEpisode?

    suspend fun getEpisodes(
        seriesId: UUID,
        seasonId: UUID,
        fields: List<ItemFields>? = null,
        startItemId: UUID? = null,
        limit: Int? = null,
        offline: Boolean = false,
    ): List<FindroidEpisode>

    /** Every episode of a show across all seasons, in no particular order. */
    suspend fun getAllEpisodes(seriesId: UUID): List<FindroidEpisode>

    suspend fun getMediaSources(itemId: UUID, includePath: Boolean = false): List<FindroidSource>

    suspend fun getStreamUrl(itemId: UUID, mediaSourceId: String): String

    /**
     * Asks the server to convert a video to at most [maxWidth] x [maxHeight] and [maxBitrate] bits
     * per second. Returns null when the server can't convert it.
     */
    suspend fun getTranscodeStream(
        itemId: UUID,
        mediaSourceId: String,
        maxWidth: Int,
        maxHeight: Int,
        maxBitrate: Int,
    ): FindroidTranscodeStream?

    /**
     * Asks the server for only the sound of a video, converted to AAC at [bitrate] bits per second
     * and streamed over HLS. Returns null when it can't be streamed.
     */
    suspend fun getAudioOnlyStream(
        itemId: UUID,
        mediaSourceId: String,
        bitrate: Int,
    ): FindroidTranscodeStream?

    suspend fun getSegments(itemId: UUID): List<FindroidSegment>

    suspend fun getTrickplayData(itemId: UUID, width: Int, index: Int): ByteArray?

    suspend fun postPlaybackStart(itemId: UUID)

    suspend fun postPlaybackStop(itemId: UUID, positionTicks: Long, playedPercentage: Int)

    suspend fun postPlaybackProgress(itemId: UUID, positionTicks: Long, isPaused: Boolean)

    suspend fun markAsFavorite(itemId: UUID)

    suspend fun unmarkAsFavorite(itemId: UUID)

    suspend fun markAsPlayed(itemId: UUID)

    suspend fun markAsUnplayed(itemId: UUID)

    /**
     * Sets a downloaded item's watched mark and place on the phone only, as the media coordinator
     * has them, with nothing sent to Jellyfin (the coordinator writes there itself).
     */
    suspend fun setPlayedOnPhone(itemId: UUID, played: Boolean, positionTicks: Long)

    fun getBaseUrl(): String

    suspend fun getDownloads(): List<FindroidItem>

    /** Every downloaded episode on this device for the current server. */
    suspend fun getDownloadedEpisodes(): List<FindroidEpisode>

    fun getUserId(): UUID
}
