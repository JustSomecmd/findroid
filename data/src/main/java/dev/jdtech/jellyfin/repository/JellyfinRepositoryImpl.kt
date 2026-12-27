package dev.jdtech.jellyfin.repository

import android.content.Context
import android.net.Uri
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
import dev.jdtech.jellyfin.models.toFindroidItem
import dev.jdtech.jellyfin.models.toFindroidMediaStream
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.models.toFindroidPerson
import dev.jdtech.jellyfin.models.toFindroidSeason
import dev.jdtech.jellyfin.models.toFindroidSegment
import dev.jdtech.jellyfin.models.toFindroidShow
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodingProfile
import timber.log.Timber

class JellyfinRepositoryImpl(
    private val context: Context,
    private val jellyfinApi: JellyfinApi,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
) : JellyfinRepository {
    override suspend fun getEpisode(itemId: UUID): FindroidEpisode =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidEpisode(this@JellyfinRepositoryImpl, database)!!
        }

    override suspend fun getMovie(itemId: UUID): FindroidMovie =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidMovie(this@JellyfinRepositoryImpl, database)
        }

    override suspend fun getShow(itemId: UUID): FindroidShow =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidShow(this@JellyfinRepositoryImpl)
        }

    override suspend fun getSeason(itemId: UUID): FindroidSeason =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidSeason(this@JellyfinRepositoryImpl)
        }

    override suspend fun getItem(itemId: UUID): FindroidItem? =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(itemId = itemId, userId = jellyfinApi.userId!!)
                .content
                .toFindroidItem(this@JellyfinRepositoryImpl)
        }

    override suspend fun getPerson(personId: UUID): FindroidPerson =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItem(personId, jellyfinApi.userId!!)
                .content
                .toFindroidPerson(this@JellyfinRepositoryImpl)
        }

    override suspend fun getPersonItems(
        personIds: List<UUID>,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
    ): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            jellyfinApi.libraryApi
                .getItems(
                    jellyfinApi.userId!!,
                    personIds = personIds,
                    includeItemTypes = includeTypes,
                    recursive = recursive,
                )
                .content
                .items
                .mapNotNull { it.toFindroidItem(this@JellyfinRepositoryImpl, database) }
        }

    override suspend fun getSeasons(seriesId: UUID, offline: Boolean): List<FindroidSeason> =
        withContext(Dispatchers.IO) {
            if (!offline) {
                jellyfinApi.showApi.getSeasons(seriesId, jellyfinApi.userId!!).content.items.map {
                    it.toFindroidSeason(this@JellyfinRepositoryImpl)
                }
            } else {
                database.getSeasonsByShowId(seriesId).map {
                    it.toFindroidSeason(database, jellyfinApi.userId!!)
                }
            }
        }

    override suspend fun getNextUp(seriesId: UUID): FindroidEpisode? =
        withContext(Dispatchers.IO) {
            jellyfinApi.showApi
                .getNextUp(
                    jellyfinApi.userId!!,
                    limit = 1,
                    seriesId = seriesId,
                    enableResumable = false,
                )
                .content
                .items
                .firstOrNull()
                ?.toFindroidEpisode(this@JellyfinRepositoryImpl)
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
            if (!offline) {
                jellyfinApi.showApi
                    .getEpisodes(
                        seriesId,
                        jellyfinApi.userId!!,
                        seasonId = seasonId,
                        fields = fields,
                        startItemId = startItemId,
                        limit = limit,
                    )
                    .content
                    .items
                    .mapNotNull { it.toFindroidEpisode(this@JellyfinRepositoryImpl, database) }
            } else {
                database.getEpisodesBySeasonId(seasonId).map {
                    it.toFindroidEpisode(database, jellyfinApi.userId!!)
                }
            }
        }

    override suspend fun getAllEpisodes(seriesId: UUID): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            jellyfinApi.showApi
                .getEpisodes(seriesId, jellyfinApi.userId!!)
                .content
                .items
                .mapNotNull { it.toFindroidEpisode(this@JellyfinRepositoryImpl, database) }
        }

    override suspend fun getMediaSources(itemId: UUID, includePath: Boolean): List<FindroidSource> =
        withContext(Dispatchers.IO) {
            val sources = mutableListOf<FindroidSource>()
            sources.addAll(
                jellyfinApi.mediaInfoApi
                    .getPostedPlaybackInfo(
                        itemId,
                        PlaybackInfoDto(
                            userId = jellyfinApi.userId!!,
                            deviceProfile =
                                DeviceProfile(
                                    name = "Direct play all",
                                    maxStaticBitrate = 1_000_000_000,
                                    maxStreamingBitrate = 1_000_000_000,
                                    codecProfiles = emptyList(),
                                    containerProfiles = emptyList(),
                                    directPlayProfiles = emptyList(),
                                    transcodingProfiles = emptyList(),
                                    subtitleProfiles =
                                        listOf(
                                            SubtitleProfile("srt", SubtitleDeliveryMethod.EXTERNAL),
                                            SubtitleProfile("ass", SubtitleDeliveryMethod.EXTERNAL),
                                        ),
                                ),
                            maxStreamingBitrate = 1_000_000_000,
                        ),
                    )
                    .content
                    .mediaSources
                    .map { it.toFindroidSource(this@JellyfinRepositoryImpl, itemId, includePath) }
            )
            sources.addAll(database.getSources(itemId).map { it.toFindroidSource(database) })
            sources
        }

    override suspend fun getStreamUrl(itemId: UUID, mediaSourceId: String): String =
        withContext(Dispatchers.IO) {
            try {
                jellyfinApi.videoApi.getVideoStreamUrl(
                    itemId,
                    static = true,
                    mediaSourceId = mediaSourceId,
                )
            } catch (e: Exception) {
                Timber.e(e)
                ""
            }
        }

    override suspend fun getAudioOnlyStream(
        itemId: UUID,
        mediaSourceId: String,
        bitrate: Int,
    ): FindroidTranscodeStream? =
        withContext(Dispatchers.IO) {
            val accessToken = jellyfinApi.api.accessToken ?: return@withContext null
            // The server's audio playlist works for videos too: it leaves the picture out
            val url =
                jellyfinApi.api.createUrl(
                    "/Audio/{itemId}/main.m3u8",
                    pathParameters = mapOf("itemId" to itemId),
                    queryParameters =
                        mapOf(
                            "mediaSourceId" to mediaSourceId,
                            "audioCodec" to "aac",
                            "audioBitRate" to bitrate,
                            "maxAudioChannels" to 2,
                            "segmentContainer" to "ts",
                            "playSessionId" to UUID.randomUUID().toString().replace("-", ""),
                            "deviceId" to jellyfinApi.api.deviceInfo.id,
                            "ApiKey" to accessToken,
                        ),
                )
            FindroidTranscodeStream(url = url, subtitles = emptyList())
        }

    override suspend fun getTranscodeStream(
        itemId: UUID,
        mediaSourceId: String,
        maxWidth: Int,
        maxHeight: Int,
        maxBitrate: Int,
    ): FindroidTranscodeStream? =
        withContext(Dispatchers.IO) {
            val sizeConditions =
                listOf(
                    ProfileCondition(
                        condition = ProfileConditionType.LESS_THAN_EQUAL,
                        property = ProfileConditionValue.WIDTH,
                        value = maxWidth.toString(),
                        isRequired = false,
                    ),
                    ProfileCondition(
                        condition = ProfileConditionType.LESS_THAN_EQUAL,
                        property = ProfileConditionValue.HEIGHT,
                        value = maxHeight.toString(),
                        isRequired = false,
                    ),
                )
            val response =
                jellyfinApi.mediaInfoApi
                    .getPostedPlaybackInfo(
                        itemId,
                        PlaybackInfoDto(
                            userId = jellyfinApi.userId!!,
                            mediaSourceId = mediaSourceId,
                            maxStreamingBitrate = maxBitrate,
                            enableDirectPlay = false,
                            enableDirectStream = false,
                            enableTranscoding = true,
                            allowVideoStreamCopy = false,
                            allowAudioStreamCopy = true,
                            autoOpenLiveStream = true,
                            deviceProfile =
                                DeviceProfile(
                                    name = "Tubedroid transcode",
                                    maxStreamingBitrate = maxBitrate,
                                    maxStaticBitrate = maxBitrate,
                                    directPlayProfiles = emptyList(),
                                    transcodingProfiles =
                                        listOf(
                                            TranscodingProfile(
                                                container = "ts",
                                                type = DlnaProfileType.VIDEO,
                                                videoCodec = "h264",
                                                audioCodec = "aac",
                                                protocol = MediaStreamProtocol.HLS,
                                                context = EncodingContext.STREAMING,
                                                maxAudioChannels = "2",
                                                minSegments = 1,
                                                breakOnNonKeyFrames = true,
                                                conditions = emptyList(),
                                            )
                                        ),
                                    containerProfiles = emptyList(),
                                    codecProfiles =
                                        listOf(
                                            CodecProfile(
                                                type = CodecType.VIDEO,
                                                codec = "h264",
                                                conditions = sizeConditions,
                                                applyConditions = emptyList(),
                                            )
                                        ),
                                    subtitleProfiles =
                                        listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt").map {
                                            SubtitleProfile(it, SubtitleDeliveryMethod.EXTERNAL)
                                        },
                                ),
                        ),
                    )
                    .content
            val source =
                response.mediaSources.firstOrNull { it.id == mediaSourceId }
                    ?: response.mediaSources.firstOrNull()
                    ?: return@withContext null
            val transcodingUrl = source.transcodingUrl
            if (transcodingUrl.isNullOrBlank()) {
                Timber.w("Server returned no transcoding url (error: ${response.errorCode})")
                return@withContext null
            }
            val subtitles =
                source.mediaStreams
                    .orEmpty()
                    .filter {
                        it.type == MediaStreamType.SUBTITLE &&
                            it.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL &&
                            !it.deliveryUrl.isNullOrBlank()
                    }
                    .map { it.toFindroidMediaStream(this@JellyfinRepositoryImpl) }
            FindroidTranscodeStream(
                url = limitSize(getBaseUrl() + transcodingUrl, maxWidth, maxHeight),
                subtitles = subtitles,
            )
        }

    /**
     * Makes sure the stream address asks for at most the given size, whatever the server derived
     * from the device profile.
     */
    private fun limitSize(url: String, maxWidth: Int, maxHeight: Int): String {
        val uri = Uri.parse(url)
        val builder = uri.buildUpon().clearQuery()
        for (name in uri.queryParameterNames) {
            if (name.equals("MaxWidth", ignoreCase = true)) continue
            if (name.equals("MaxHeight", ignoreCase = true)) continue
            for (value in uri.getQueryParameters(name)) {
                builder.appendQueryParameter(name, value)
            }
        }
        builder.appendQueryParameter("MaxWidth", maxWidth.toString())
        builder.appendQueryParameter("MaxHeight", maxHeight.toString())
        return builder.build().toString()
    }

    override suspend fun getSegments(itemId: UUID): List<FindroidSegment> =
        withContext(Dispatchers.IO) {
            val databaseSegments = database.getSegments(itemId).map { it.toFindroidSegment() }

            if (databaseSegments.isNotEmpty()) {
                return@withContext databaseSegments
            }

            try {
                val apiSegments =
                    jellyfinApi.mediaSegmentApi.getItemSegments(itemId).content.items.map {
                        it.toFindroidSegment()
                    }

                return@withContext apiSegments
            } catch (e: Exception) {
                Timber.e(e)
                return@withContext emptyList()
            }
        }

    override suspend fun getTrickplayData(itemId: UUID, width: Int, index: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                try {
                    val sources = File(context.filesDir, "trickplay/$itemId").listFiles()
                    if (sources != null) {
                        return@withContext File(sources.first(), index.toString()).readBytes()
                    }
                } catch (_: Exception) {}

                return@withContext jellyfinApi.trickPlayApi
                    .getTrickplayTileImage(itemId, width, index)
                    .content
            } catch (_: Exception) {
                return@withContext null
            }
        }

    override suspend fun postPlaybackStart(itemId: UUID) {
        Timber.d("Sending start $itemId")
        withContext(Dispatchers.IO) {
            jellyfinApi.sessionApi.reportPlaybackStart(
                PlaybackStartInfo(
                    itemId = itemId,
                    canSeek = true,
                    isPaused = false,
                    isMuted = false,
                    playMethod = PlayMethod.DIRECT_PLAY,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                )
            )
        }
    }

    /**
     * Tells Jellyfin of a change to [itemId] with [send]. One it can't be told of waits for the
     * app's next start. Once a later one gets through, what waited goes with it, so that start
     * doesn't put an old place back over a newer one from another device.
     */
    private suspend fun tell(itemId: UUID, send: suspend () -> Unit) {
        val userId = jellyfinApi.userId!!
        try {
            send()
            database.getUserDataToBeSynced(userId, itemId)?.let { waiting ->
                jellyfinApi.sendUserData(waiting)
                database.setUserDataToBeSynced(userId, itemId, false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            database.setUserDataToBeSynced(userId, itemId, true)
        }
    }

    override suspend fun postPlaybackStop(
        itemId: UUID,
        positionTicks: Long,
        playedPercentage: Int,
    ) {
        Timber.d("Sending stop $itemId")
        withContext(Dispatchers.IO) {
            database.setStopped(itemId, jellyfinApi.userId!!, positionTicks, playedPercentage)
            tell(itemId) {
                jellyfinApi.sessionApi.reportPlaybackStopped(
                    PlaybackStopInfo(itemId = itemId, positionTicks = positionTicks, failed = false)
                )
            }
        }
        MediaChanges.watched(itemId = itemId)
    }

    override suspend fun postPlaybackProgress(
        itemId: UUID,
        positionTicks: Long,
        isPaused: Boolean,
    ) {
        Timber.d("Posting progress of $itemId, position: $positionTicks")
        withContext(Dispatchers.IO) {
            database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, positionTicks)
            tell(itemId) {
                jellyfinApi.sessionApi.reportPlaybackProgress(
                    PlaybackProgressInfo(
                        itemId = itemId,
                        canSeek = true,
                        isPaused = isPaused,
                        isMuted = false,
                        playMethod = PlayMethod.DIRECT_PLAY,
                        repeatMode = RepeatMode.REPEAT_NONE,
                        playbackOrder = PlaybackOrder.DEFAULT,
                        positionTicks = positionTicks,
                    )
                )
            }
        }
    }

    override suspend fun markAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setFavorite(jellyfinApi.userId!!, itemId, true)
            tell(itemId) { jellyfinApi.userDataApi.markFavoriteItem(itemId) }
        }
    }

    override suspend fun unmarkAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setFavorite(jellyfinApi.userId!!, itemId, false)
            tell(itemId) { jellyfinApi.userDataApi.unmarkFavoriteItem(itemId) }
        }
    }

    override suspend fun markAsPlayed(itemId: UUID) {
        withContext(Dispatchers.IO) {
            database.setPlayed(jellyfinApi.userId!!, itemId, true)
            tell(itemId) { jellyfinApi.userDataApi.markPlayedItem(itemId) }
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
            tell(itemId) { jellyfinApi.userDataApi.markUnplayedItem(itemId) }
        }
        MediaChanges.watched(itemId = itemId)
    }

    override fun getBaseUrl() = jellyfinApi.api.baseUrl.orEmpty()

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
