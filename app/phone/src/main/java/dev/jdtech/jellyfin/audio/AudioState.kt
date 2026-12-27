package dev.jdtech.jellyfin.audio

import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.domain.UpNext
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemKind

/** What the audio player has loaded. */
sealed interface AudioEpisode {
    val title: String

    /** A JRWI episode's audio, from the archiver or its download. */
    data class Jrwi(val item: JrwiItem) : AudioEpisode {
        override val title: String
            get() = item.title
    }

    /**
     * The sound of a video in Jellyfin, a movie or an episode ([kind]). [videoId] is its
     * TubeArchivist video when it's one, which keeps its place too. [playlistId] is the
     * TubeArchivist playlist it was played from, whose other videos follow it.
     */
    data class Video(
        val itemId: UUID,
        val kind: BaseItemKind,
        val videoId: String?,
        override val title: String,
        val playlistId: String?,
    ) : AudioEpisode
}

/** What the audio player is playing, and how. */
data class AudioState(
    val episode: AudioEpisode? = null,
    /** Under the title: the JRWI show, or the video's channel or show. */
    val subtitle: String? = null,
    /** The episode's picture: an archiver path, a Jellyfin image, or the phone's copy. */
    val picture: String? = null,
    /** The archive's look for a JRWI episode, its audio or its video's sound, or the app's own. */
    val style: PlayerStyle = PlayerStyle.App,
    val loading: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val sleep: SleepTimer? = null,
    /** Played from the copy on the phone. */
    val fromPhone: Boolean = false,
    val error: String? = null,
    /** A segment playing now, which a button skips. */
    val segment: FindroidSegment? = null,
    /**
     * Something waits in the play queue, the playlist has a video after this one, or the JRWI show
     * an episode with audio.
     */
    val hasNext: Boolean = false,
    /** The show's next episode, in the last seconds of this one when it's going to play on. */
    val upNext: UpNext? = null,
    /** The archiver's item of a JRWI episode whose video's sound this is, whose page it has. */
    val linkedJrwiId: Long? = null,
    /**
     * The post whose transcript follows what plays, timed in its timeline: a JRWI episode's audio,
     * or the video of the JRWI episode whose sound this is. Null without a transcript (v0.23).
     */
    val transcriptPostId: Long? = null,
    /** Whose comments go with what plays, as its page has them; null without such a page. */
    val commentSource: CommentSource? = null,
    /** The chapters of the video whose sound this is, to name while the bar is dragged. */
    val chapters: List<PlayerChapter> = emptyList(),
) {
    /** Something is loaded, playing or not, which the mini player shows. */
    val active: Boolean
        get() = episode != null || loading

    val jrwiItem: JrwiItem?
        get() = (episode as? AudioEpisode.Jrwi)?.item

    val video: AudioEpisode.Video?
        get() = episode as? AudioEpisode.Video
}
