package dev.jdtech.jellyfin.film.presentation.episode

import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItemPerson
import dev.jdtech.jellyfin.models.VideoMetadata

data class EpisodeState(
    val episode: FindroidEpisode? = null,
    val videoMetadata: VideoMetadata? = null,
    val actors: List<FindroidItemPerson> = emptyList(),
    val displayExtraInfo: Boolean = false,
    /** When true, the button at the top opens the show instead of the season. */
    val linkToShow: Boolean = false,
    val error: Exception? = null,
    /** The other devices with a copy, as the media coordinator knows (phase 6). */
    val heldElsewhere: List<CoordinatorHolder> = emptyList(),
)
