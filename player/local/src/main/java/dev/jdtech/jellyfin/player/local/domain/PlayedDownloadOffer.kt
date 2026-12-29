package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.progress.PlayedRule
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A download that plays: a video's ([videoItemId]), or a JRWI episode's audio ([audioOf]). */
data class PlayingDownload(
    val title: String,
    /** The video's item in Jellyfin. */
    val videoItemId: UUID? = null,
    /** The archiver's item the audio is of. */
    val audioOf: Long? = null,
)

/**
 * When a player asks whether to delete a download it played ([PlayedDownloads]): at its end, or
 * where it's left once it counts as watched ([PlayedRule]), and only once. One for each player. It
 * keeps the rules for that, which the player reads for its own ends too.
 */
class PlayedDownloadOffer(
    private val scope: CoroutineScope,
    private val playedDownloads: PlayedDownloads,
    private val readRules: suspend () -> PlayedRule.Rules,
) {
    @Volatile private var rules = PlayedRule.OWN

    /** What was asked about, as the player calls it ([Playing.key]). */
    private var askedAbout: String? = null

    /** Something else starts: the rules may have changed since the last. */
    fun refreshRules() {
        scope.launch { rules = readRules() }
    }

    /** It's to be asked about again, as it was loaded anew. */
    fun askAnew() {
        askedAbout = null
    }

    /** Whether [positionMs] counts as watched, for a JRWI episode or not. */
    fun watched(positionMs: Long, durationMs: Long, jrwi: Boolean): Boolean =
        rules.watched(positionMs, durationMs, jrwi)

    /**
     * [key] has played: asks about its [download], when it plays from one. [jrwiItemId] is the
     * archiver's item of a video that's known to be a JRWI episode's.
     */
    fun played(key: String, jrwiItemId: Long? = null, download: () -> PlayingDownload?) {
        if (askedAbout == key) return
        askedAbout = key
        download()?.let { ask(it, jrwiItemId) }
    }

    /** Asks about [download], whether it was asked about before or not. */
    fun ask(download: PlayingDownload, jrwiItemId: Long? = null) {
        download.audioOf?.let { playedDownloads.playedJrwiAudio(it, download.title) }
        download.videoItemId?.let { playedDownloads.playedVideo(it, download.title, jrwiItemId) }
    }

    /**
     * It went back in [key], its [download] if it is one, to where it doesn't count as watched any more: the question goes, and
     * comes again once it has played after all.
     */
    fun takeBack(key: String?, download: PlayingDownload) {
        if (askedAbout == key) askedAbout = null
        playedDownloads.notPlayed(download.videoItemId, download.audioOf)
    }
}
