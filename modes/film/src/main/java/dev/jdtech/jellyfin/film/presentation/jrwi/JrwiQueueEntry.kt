package dev.jdtech.jellyfin.film.presentation.jrwi

import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * A JRWI episode's video to wait in the play queue, under the names the archive has for it and its
 * show ([showName]). [episode] is Jellyfin's copy of the video; one on YouTube can wait before
 * Jellyfin has it. Null for an episode without a video, or whose archived video Jellyfin lacks.
 */
fun JrwiItem.toQueueEntry(episode: FindroidEpisode?, showName: String?): PlayQueueEntry? {
    val video = video ?: return null
    val youtubeId = video.youtubeId?.takeIf { video.isYoutube }
    if (episode == null && youtubeId == null) return null
    return PlayQueueEntry(
        videoId = youtubeId,
        itemId = episode?.id?.toString(),
        kind = BaseItemKind.EPISODE.serialName,
        title = title,
        subtitle = showName ?: episode?.seriesName,
        thumbUrl = episode?.images?.let { it.primary ?: it.backdrop }?.toString(),
        duration =
            video.duration
                ?: episode?.let { it.runtimeTicks / TICKS_PER_SECOND }?.takeIf { it > 0 },
    )
}

