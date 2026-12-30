package dev.jdtech.jellyfin.player.local.presentation

import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.MarkingStep
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.domain.UpNext
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.util.UUID

/** What the video player shows. */
data class PlayerUiState(
    val currentItemTitle: String,
    /** The channel of the video, or the show of the episode, under the title. */
    val currentItemSubtitle: String? = null,
    val currentSegment: FindroidSegment?,
    val currentSkipButtonStringRes: Int,
    /** Whether parts of the video can be marked to skip: one of TubeArchivist's. */
    val canMark: Boolean = false,
    /** Those that were marked, by where they start. */
    val marked: List<CoordinatorSegment> = emptyList(),
    /**
     * How far the one being marked is. Where it is changes with a finger: `SegmentMarker.marking`.
     */
    val marking: MarkingStep? = null,
    val currentTrickplay: Trickplay?,
    val currentChapters: List<PlayerChapter>,
    val fileLoaded: Boolean,
    val currentQuality: StreamQuality,
    /** False for downloaded items, which play from the device. */
    val canChangeQuality: Boolean,
    /** The sound tracks to pick from, and the one playing. */
    val audioTracks: TrackChoice = TrackChoice(),
    /** The same for captions, with none picked while they're off. */
    val captions: TrackChoice = TrackChoice(),
    /** How fast it plays. */
    val speed: Float = 1f,
    /** Whether only the sound of the current item is streamed. */
    val isAudioOnly: Boolean = false,
    /** Whether the next video plays on its own when this one ends. */
    val autoplay: Boolean = true,
    /** Whether the video starts over when it ends, for this player only. */
    val loopVideo: Boolean = false,
    /**
     * The video that plays next, shown while the current one is about to end. A JRWI episode asks
     * at its end instead ([PlayerViewModel.whereToNext]).
     */
    val upNext: UpNext? = null,
    /** The sleep timer, when one is set. */
    val sleepTimer: SleepTimer? = null,
    /** The TubeArchivist playlist being played, when what plays is from one. */
    val playlist: PlayingPlaylist? = null,
    /** What waits in the play queue, before the rest of the playlist. */
    val queue: List<PlayQueueEntry> = emptyList(),
    /** The archive's look for a JRWI episode, archived or on YouTube, or the app's own. */
    val style: PlayerStyle = PlayerStyle.App,
    /**
     * The JRWI post whose transcript follows what plays, timed in its video's timeline. Null
     * without a transcript (v0.23).
     */
    val transcriptPostId: Long? = null,
    /** Whose comments go with what plays, as its page has them; null without such a page. */
    val commentSource: CommentSource? = null,
)

/** The [names] of the tracks of one kind, and which is picked, or null for none. */
data class TrackChoice(val names: List<String> = emptyList(), val selected: Int? = null)

/** The TubeArchivist playlist being played, for this time the player is open. */
data class PlayingPlaylist(
    val id: String,
    val name: String,
    /** Its videos, in the order they play in. */
    val videos: List<TaVideo> = emptyList(),
    /** Which of them is playing, or null while a video of the play queue does. */
    val currentVideoId: String? = null,
    /** Whether it starts over after its last video, as on YouTube. */
    val loop: Boolean = false,
)

/** The page of what's playing. */
sealed interface ItemPage {
    data class Jrwi(val postId: Long) : ItemPage

    /** [jrwiItemId] is the archiver's item of a JRWI episode that plays through TubeArchivist. */
    data class TubeArchivist(
        val videoId: String,
        val playlistId: String?,
        val jrwiItemId: Long? = null,
    ) : ItemPage

    data class Jellyfin(val itemId: UUID, val isEpisode: Boolean) : ItemPage
}

/** What happens in the video player that its screen answers to, once each. */
sealed interface PlayerEvents {
    data object NavigateBack : PlayerEvents

    /** The show's next episode goes on in the app's audio player, from its audio [postId]. */
    data class ContinueInAudio(val postId: Long) : PlayerEvents

    data class IsPlayingChanged(val isPlaying: Boolean) : PlayerEvents

    /** The sleep timer stopped playback, and went back [rewoundMinutes], 0 for not at all. */
    data class SleepTimerPaused(val rewoundMinutes: Int) : PlayerEvents

    /** Back in the app, the video went to [positionMs], where another device left it. */
    data class CaughtUp(val positionMs: Long) : PlayerEvents

    /** What was playing was finished on another device or player, so the player closes. */
    data object FinishedElsewhere : PlayerEvents
}
