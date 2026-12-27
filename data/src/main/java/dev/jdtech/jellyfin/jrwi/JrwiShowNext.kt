package dev.jdtech.jellyfin.jrwi

import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The episode after a JRWI episode, as its show's page lists them, for the audio player and the
 * video player alike: the next item in the episode's own tab, oldest first, so in Episodes by
 * season and number, across seasons. Without a connection, the next of the show's episodes on the
 * phone.
 */
class JrwiShowNext(
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val downloads: JrwiDownloads,
    private val taApi: TaApi,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val taOfflineStore: TaOfflineStore,
    private val appPreferences: AppPreferences,
) {
    /**
     * The item after [item], or null at the show's end. Without a connection, among the downloaded
     * videos with [video], else the downloaded audio.
     */
    suspend fun after(item: JrwiItem, video: Boolean): JrwiItem? =
        try {
            onArchiver(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not find the episode after ${item.id}, looking in the downloads")
            withContext(Dispatchers.IO) { downloaded(item, video) }
        }

    /**
     * The Just Rolled With It about [item] that's meant to be watched now, [item] being the last
     * episode it's about, with the episode after [item] to go on to after it; null when there's
     * none. Whatever versions it has, as the player picks one with [versionFor] and plays the other
     * when it can't play that: most Rolled are audio only, and one without a video Jellyfin has
     * went unoffered in the video player (reported by the user on 2026-12-18). [video] is for the
     * downloads only. Asked of the archiver where it has `rolled` (v0.36); without a connection,
     * among the Rolled on the phone that were kept with their episodes.
     */
    suspend fun rolledAfter(item: JrwiItem, video: Boolean): JrwiAfterEpisode? =
        try {
            if (jrwiApi.has(JrwiFeature.ROLLED) != true) {
                null
            } else {
                // The next episode whatever versions it has: asked for one version, the archiver
                // passes over episodes without it, so an audio player went from a show's video-only
                // episodes to the next post with audio (reported by the user on 2026-12-16)
                val after = jrwiApi.getAfter(item.id)
                after.rolledNow
                    .firstOrNull { it.video != null || it.audio != null }
                    ?.let { JrwiAfterEpisode(rolled = it, next = after.next) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask what follows ${item.id}, looking in the downloads")
            withContext(Dispatchers.IO) { downloadedRolled(item, video) }
        }

    /**
     * At the end of the Just Rolled With It [rolled]: the next Rolled in its own tab to offer, with
     * the episode after the last one [rolled] is about to go on to instead. After the tab's last
     * Rolled, the episode alone, so the question still comes. Null when [rolled] isn't a Rolled,
     * and when there's no episode after it, so the player goes on to the next Rolled as before.
     * [episodeAfter], when known (the Rolled was played after that episode), saves asking.
     */
    suspend fun afterRolled(
        rolled: JrwiItem,
        video: Boolean,
        episodeAfter: JrwiItem? = null,
    ): JrwiAfterEpisode? {
        val last = rolled.covers.lastOrNull() ?: return null
        val nextRolled = after(rolled, video)?.takeIf { it.video != null || it.audio != null }
        val next = episodeAfter ?: nextEpisode(last, video) ?: return null
        return JrwiAfterEpisode(rolled = nextRolled, next = next, nextRolled = true)
    }

    /**
     * The episode after the episode [itemId] in the show's Episodes, whatever versions it has (the
     * player decides whether it can play it): asked of the archiver where it has `rolled` (v0.36);
     * without a connection, among the downloads, when that episode is kept on the phone.
     */
    private suspend fun nextEpisode(itemId: Long, video: Boolean): JrwiItem? =
        try {
            if (jrwiApi.has(JrwiFeature.ROLLED) != true) null else jrwiApi.getAfter(itemId).next
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask what follows $itemId, looking in the downloads")
            withContext(Dispatchers.IO) {
                (downloads.savedItem(itemId)
                        ?: downloads.savedVideos().firstOrNull { it.item.id == itemId }?.item)
                    ?.let { downloaded(it, video) }
            }
        }

    /** The Rolled on the phone whose last episode is [item], with the next downloaded episode. */
    private fun downloadedRolled(item: JrwiItem, video: Boolean): JrwiAfterEpisode? {
        val onPhone =
            if (video) {
                downloads.savedVideos().map { it.item }
            } else {
                downloads.downloads.value
                    .filter { it.done }
                    .mapNotNull { downloads.savedItem(it.itemId) }
            }
        val rolled = onPhone.firstOrNull { it.covers.lastOrNull() == item.id } ?: return null
        return JrwiAfterEpisode(rolled = rolled, next = downloaded(item, video))
    }

    /**
     * The item after [item] in its show's tab: asked of the archiver in one request where it has
     * `next` (v0.33), else found a page at a time.
     */
    private suspend fun onArchiver(item: JrwiItem): JrwiItem? {
        val (show, tab) = placeOf(item)
        if (jrwiApi.has(JrwiFeature.NEXT) == true) {
            return jrwiApi.getNext(item.id, show = show, tab = tab)
        }
        var found = false
        for (page in 1..MAX_PAGES) {
            val result =
                jrwiApi.getShowItems(
                    showId = show,
                    tab = tab,
                    page = page,
                    order = "asc",
                    pageSize = PAGE_SIZE,
                )
            for (entry in result.items) {
                if (found) return entry
                if (entry.id == item.id) found = true
            }
            if (!result.hasMore) break
        }
        return null
    }

    /** The episode after [item] among the show's downloads, in the show's order. */
    private fun downloaded(item: JrwiItem, video: Boolean): JrwiItem? {
        val (show, tab) = placeOf(item)
        val order =
            if (tab == "episodes") {
                compareBy<JrwiItem>(
                    { it.season ?: 1 },
                    { it.episode ?: Int.MAX_VALUE },
                    { it.date.orEmpty() },
                    { it.id },
                )
            } else {
                compareBy<JrwiItem>({ it.date.orEmpty() }, { it.id })
            }
        val onPhone =
            if (video) {
                downloads.savedVideos().map { it.item }
            } else {
                downloads.downloads.value
                    .filter { it.done }
                    .mapNotNull { downloads.savedItem(it.itemId) }
            }
        return onPhone
            .filter { placeOf(it) == show to tab && order.compare(it, item) > 0 }
            .minWithOrNull(order)
    }

    /**
     * Whether a Rolled plays rather than the episode when both could and the question isn't
     * answered in time, as picked in the settings: one pick for after an episode, and one for after
     * another Rolled ([nextRolled]).
     */
    fun prefersRolled(nextRolled: Boolean): Boolean =
        appPreferences.getValue(
            if (nextRolled) appPreferences.playerAtRolledEnd else appPreferences.playerAfterRolled
        ) == Constants.AfterEpisode.ROLLED

    /**
     * Which version of [item], a show's next episode, a player goes on to: one downloaded to the
     * phone first (when only one is), else the one picked in the settings, else the version it has.
     * Null when it has neither.
     */
    suspend fun versionFor(item: JrwiItem): JrwiNextVersion? {
        val video = item.video
        val audio = item.audio
        if (video == null && audio == null) return null
        val videoKept =
            video != null &&
                withContext(Dispatchers.IO) {
                    downloads.savedVideo(item.id) != null ||
                        video.youtubeId
                            ?.takeIf { video.isYoutube }
                            ?.let { taOfflineStore.savedItemId(it) } != null
                }
        val audioKept =
            audio != null &&
                withContext(Dispatchers.IO) { downloads.forAudio(audio.postId)?.done == true }
        val preferAudio =
            appPreferences.getValue(appPreferences.playerJrwiNextVersion) ==
                Constants.EpisodeVersion.AUDIO
        return when {
            videoKept && !audioKept -> JrwiNextVersion.VIDEO
            audioKept && !videoKept -> JrwiNextVersion.AUDIO
            preferAudio && audio != null -> JrwiNextVersion.AUDIO
            !preferAudio && video != null -> JrwiNextVersion.VIDEO
            video != null -> JrwiNextVersion.VIDEO
            else -> JrwiNextVersion.AUDIO
        }
    }

    /**
     * Jellyfin's copy of [item]'s video, for the video player: its archived video, or
     * TubeArchivist's copy when it's on YouTube (only there, or handed over), as its page plays
     * them. A download's first, which also plays without a connection. Null when Jellyfin doesn't
     * have it, or the item has no video.
     */
    suspend fun videoEpisodeId(item: JrwiItem): UUID? {
        val video = item.video ?: return null
        val youtubeId = video.youtubeId?.takeIf { video.isYoutube }
        val kept = withContext(Dispatchers.IO) { downloads.savedVideo(item.id) }
        if (youtubeId == null) {
            return jrwiProgress.episodeId(item)
                ?: kept?.takeIf { it.youtubeId == null }?.episodeId?.toUuid()
        }
        val downloaded =
            withContext(Dispatchers.IO) { taOfflineStore.savedItemId(youtubeId) }
                ?: kept?.takeIf { it.youtubeId == youtubeId }?.episodeId?.toUuid()
        if (downloaded != null) return downloaded
        return try {
            val found = taApi.getVideo(youtubeId)
            taJellyfinLookup.findEpisodeId(
                videoId = youtubeId,
                title = found.title,
                channelId = found.channel?.id,
                channelName = found.channel?.name,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not find TubeArchivist video $youtubeId in Jellyfin")
            null
        }
    }

    /**
     * The show and tab whose order [item] is followed in: a Just Rolled With It's show's Rolled
     * tab, else its own. A Rolled tagged with its show's plain tag has Episodes as its main tab too
     * (the archiver's `is_rolled`), so following that tab went on from the Rolled to the next post
     * in Episodes, which may not be an episode at all (reported by the user on 2026-12-16).
     */
    private fun placeOf(item: JrwiItem): Pair<String, String> {
        val rolled =
            item.places.firstOrNull { it.tab == ROLLED_TAB }
                ?: if (
                    item.tab == ROLLED_TAB || ROLLED_TAB in item.tabs || item.covers.isNotEmpty()
                )
                    JrwiPlace(item.show, ROLLED_TAB)
                else null
        return if (rolled != null) rolled.show to ROLLED_TAB else item.show to item.tab
    }

    private fun String.toUuid(): UUID? = runCatching { UUID.fromString(this) }.getOrNull()

    private companion object {
        const val PAGE_SIZE = 200
        const val MAX_PAGES = 10
        const val ROLLED_TAB = "aftershow"
    }
}

/** A version of a JRWI episode a player goes on to. */
enum class JrwiNextVersion {
    VIDEO,
    AUDIO,
}

/**
 * A Just Rolled With It to offer once an episode ends, and [next], the episode after the one that
 * ended, to go on to after the Rolled, or instead of it; null after the show's last episode. With
 * [nextRolled], what ended was itself a Rolled: [rolled] is the next one in its tab, and [next] the
 * episode after the last one the Rolled that ended is about; [rolled] is null after the tab's last
 * Rolled, leaving the episode alone to offer.
 */
data class JrwiAfterEpisode(
    val rolled: JrwiItem?,
    val next: JrwiItem?,
    val nextRolled: Boolean = false,
)
