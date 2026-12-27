package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidUserDataDto
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.models.toFindroidShow
import java.util.UUID
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto

// What both repositories, online and offline, do with the downloads in the phone's database

/** The movies on the phone, and the shows with an episode on it. */
internal suspend fun ServerDatabaseDao.downloads(
    serverId: String,
    userId: UUID,
): List<FindroidItem> =
    getMoviesByServerId(serverId).map { it.toFindroidMovie(this, userId) } +
        getShowsByServerId(serverId).map { it.toFindroidShow(this, userId) }

internal suspend fun ServerDatabaseDao.downloadedEpisodes(
    serverId: String,
    userId: UUID,
): List<FindroidEpisode> =
    getEpisodesByServerId(serverId).map { it.toFindroidEpisode(this, userId) }

/** Keeps where playing stopped. Nearly at the start, or at the end, it starts over next time. */
internal suspend fun ServerDatabaseDao.setStopped(
    itemId: UUID,
    userId: UUID,
    positionTicks: Long,
    playedPercentage: Int,
) {
    val place = if (playedPercentage in 10..90) positionTicks else 0
    setPlaybackPositionTicks(itemId, userId, place)
    setPlayed(userId, itemId, playedPercentage > 90)
}

/** Gives Jellyfin all that [userData] has: how the item was watched, and whether it's liked. */
suspend fun JellyfinApi.sendUserData(userData: FindroidUserDataDto) {
    userDataApi.updateItemUserData(
        itemId = userData.itemId,
        userId = userData.userId,
        data =
            UpdateUserItemDataDto(
                playbackPositionTicks = userData.playbackPositionTicks,
                isFavorite = userData.favorite,
                played = userData.played,
            ),
    )
}
