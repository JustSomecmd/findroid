package dev.jdtech.jellyfin.repository

import android.content.Context
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidPerson
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidTranscodeStream
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.models.toFindroidSeason
import dev.jdtech.jellyfin.models.toFindroidSegment
import dev.jdtech.jellyfin.models.toFindroidShow
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.net.OfflineModeException
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields

class JellyfinRepositoryOfflineImpl(
    private val context: Context,
    private val jellyfinApi: JellyfinApi,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
) : JellyfinRepository {
    override suspend fun getMovie(itemId: UUID): FindroidMovie =
        withContext(Dispatchers.IO) {
            database.getMovie(itemId).toFindroidMovie(database, jellyfinApi.userId!!)
        }

    override suspend fun getShow(itemId: UUID): FindroidShow =
        withContext(Dispatchers.IO) {
            database.getShow(itemId).toFindroidShow(database, jellyfinApi.userId!!)
        }

    override suspend fun getSeason(itemId: UUID): FindroidSeason =
        withContext(Dispatchers.IO) {
            database.getSeason(itemId).toFindroidSeason(database, jellyfinApi.userId!!)
        }

    override suspend fun getEpisode(itemId: UUID): FindroidEpisode =
        withContext(Dispatchers.IO) {
            database.getEpisode(itemId).toFindroidEpisode(database, jellyfinApi.userId!!)
        }

    override suspend fun getItem(itemId: UUID): FindroidItem? =
        withContext(Dispatchers.IO) {
            val userId = jellyfinApi.userId ?: return@withContext null
            database
                .getEpisodes()
                .firstOrNull { it.id == itemId }
                ?.toFindroidEpisode(database, userId)
                ?: database
                    .getMovies()
                    .firstOrNull { it.id == itemId }
                    ?.toFindroidMovie(database, userId)
        }

    // Not kept with the downloads
    override suspend fun getPerson(personId: UUID): FindroidPerson = throw OfflineModeException()

    override suspend fun getPersonItems(
        personIds: List<UUID>,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
    ): List<FindroidItem> = throw OfflineModeException()

    override suspend fun getSeasons(seriesId: UUID, offline: Boolean): List<FindroidSeason> =
        withContext(Dispatchers.IO) {
            database.getSeasonsByShowId(seriesId).map {
                it.toFindroidSeason(database, jellyfinApi.userId!!)
            }
        }

    override suspend fun getNextUp(seriesId: UUID): FindroidEpisode? {
        val episodes = getAllEpisodes(seriesId)
        return episodes.getOrNull(episodes.indexOfLast { it.played } + 1)?.takeIf {
            it.playbackPositionTicks == 0L
        }
    }

    override suspend fun getEpisodes(
        seriesId: UUID,
        seasonId: UUID,
        fields: List<ItemFields>?,
        startItemId: UUID?,
        limit: Int?,
        offline: Boolean,
    ): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            val items =
                database.getEpisodesBySeasonId(seasonId).map {
                    it.toFindroidEpisode(database, jellyfinApi.userId!!)
                }
            if (startItemId != null) return@withContext items.dropWhile { it.id != startItemId }
            items
        }

    override suspend fun getAllEpisodes(seriesId: UUID): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            database.getEpisodesByShowId(seriesId).map {
                it.toFindroidEpisode(database, jellyfinApi.userId!!)
            }
        }

    override suspend fun getMediaSources(itemId: UUID, includePath: Boolean): List<FindroidSource> =
        withContext(Dispatchers.IO) {
            database.getSources(itemId).map { it.toFindroidSource(database) }
        }

    // Converting needs the server
    override suspend fun getTranscodeStream(
        itemId: UUID,
        mediaSourceId: String,
        maxWidth: Int,
        maxHeight: Int,
        maxBitrate: Int,
    ): FindroidTranscodeStream? = null

    override suspend fun getAudioOnlyStream(
        itemId: UUID,
        mediaSourceId: String,
        bitrate: Int,
    ): FindroidTranscodeStream? = null

    override suspend fun getStreamUrl(itemId: UUID, mediaSourceId: String): String =
        throw OfflineModeException()

    override suspend fun getSegments(itemId: UUID): List<FindroidSegment> =
        withContext(Dispatchers.IO) { database.getSegments(itemId).map { it.toFindroidSegment() } }

    override suspend fun getTrickplayData(itemId: UUID, width: Int, index: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val sources =
                    File(context.filesDir, "trickplay/$itemId").listFiles()
                        ?: return@withContext null
                File(sources.first(), index.toString()).readBytes()
            } catch (_: Exception) {
                null
            }
        }

    override suspend fun postPlaybackStart(itemId: UUID) {}

    override suspend fun postPlaybackStop(
        itemId: UUID,
        positionTicks: Long,
        playedPercentage: Int,
    ) {
        withContext(Dispatchers.IO) {
            database.setStopped(itemId, jellyfinApi.userId!!, positionTicks, playedPercentage)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
        MediaChanges.watched(itemId = itemId)
    }

    override suspend fun postPlaybackProgress(
        itemId: UUID,
        positionTicks: Long,
        isPaused: Boolean,
    ) {
        withContext(Dispatchers.IO) {
            database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, positionTicks)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
    }

    override suspend fun markAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setFavorite(jellyfinApi.userId!!, itemId, true)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
    }

    override suspend fun unmarkAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setFavorite(jellyfinApi.userId!!, itemId, false)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
    }

    override suspend fun markAsPlayed(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setPlayed(jellyfinApi.userId!!, itemId, true)
            database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, 0)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
        MediaChanges.watched(itemId = itemId)
    }

    override suspend fun setPlayedOnPhone(itemId: UUID, played: Boolean, positionTicks: Long) {
        withContext(Dispatchers.IO) {
            val userId = jellyfinApi.userId ?: return@withContext
            database.setPlayed(userId, itemId, played)
            database.setPlaybackPositionTicks(itemId, userId, positionTicks)
        }
    }

    override suspend fun markAsUnplayed(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setPlayed(jellyfinApi.userId!!, itemId, false)
            // It starts over, as Jellyfin has it too
            database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, 0)
            database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
        }
        MediaChanges.watched(itemId = itemId)
    }

    override fun getBaseUrl(): String {
        return ""
    }

    override suspend fun getDownloads(): List<FindroidItem> =
        withContext(Dispatchers.IO) { database.downloads(currentServer(), jellyfinApi.userId!!) }

    override suspend fun getDownloadedEpisodes(): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            database.downloadedEpisodes(currentServer(), jellyfinApi.userId!!)
        }

    override fun getUserId(): UUID {
        return jellyfinApi.userId!!
    }

    private fun currentServer(): String = appPreferences.getValue(appPreferences.currentServer)!!
}
