package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.utils.orNull
import java.io.IOException
import java.util.UUID

/** One of a channel's videos to go on to, which plays as the Jellyfin episode [itemId]. */
data class TaNextVideo(
    val video: TaVideo,
    val itemId: UUID,
    /** Whether its page was opened before. */
    val seen: Boolean,
)

/** What to watch next on a channel, once one of its videos has ended. */
class TaChannelNext(
    private val library: TaLibrary,
    private val phone: TaPhoneLibrary,
    private val seenVideos: TaSeenVideos,
    private val episodes: TaEpisodeFinder,
) {
    /**
     * Up to three videos of the channel [videoId] is from, that aren't watched yet: the newest of
     * those whose page was never opened, then the newest of the rest. Only of its own kind, as a
     * video isn't followed by a short, and only what Jellyfin has, as that plays them. Those in
     * [without] are left out. Null when it can't be told, such as without a connection.
     */
    suspend fun after(videoId: String, without: Set<String>): List<TaNextVideo>? =
        orNull({ "look up more of the channel of $videoId" }) {
            val found =
                try {
                    unwatched(library.video(videoId), without, library::videos)
                } catch (e: IOException) {
                    // Without a connection there's still what's on the phone
                    val playing = phone.video(videoId) ?: throw e
                    unwatched(playing, without) { _, channel, watch, sort, order, type ->
                        phone.videos(channel, watch, sort, order, type)
                    }
                }
            found?.let { playable(it) }
        }

    private suspend fun unwatched(
        playing: TaVideo,
        without: Set<String>,
        videos: suspend (Int, String?, String?, String?, String?, String?) -> TaPage<TaVideo>,
    ): List<Pair<TaVideo, Boolean>>? {
        val channelId = playing.channel?.id ?: return null
        return unseenFirst(
            count = COUNT,
            noneUnseen = seenVideos.unseenCounts.value?.let { channelId !in it } == true,
            page = { number ->
                val page =
                    videos(number, channelId, "unwatched", "published", "desc", playing.type)
                page.copy(
                    data =
                        page.data.filter {
                            it.player?.watched != true &&
                                it.youtubeId != playing.youtubeId &&
                                it.youtubeId !in without
                        }
                )
            },
            seenAmong = seenVideos::seenAmong,
        )
    }

    private suspend fun playable(videos: List<Pair<TaVideo, Boolean>>): List<TaNextVideo> {
        val next = mutableListOf<TaNextVideo>()
        for ((video, seen) in videos.take(MOST_TRIED)) {
            if (next.size == COUNT) break
            val itemId = orNull({ "find ${video.youtubeId} in Jellyfin" }) { episodes.find(video) }
            itemId?.let { next += TaNextVideo(video, it, seen) }
        }
        return next
    }

    private companion object {
        const val COUNT = 3

        // Jellyfin may not have the newest yet, but one it doesn't know takes long to look for
        const val MOST_TRIED = 6
    }
}

/**
 * The videos each [page] gives, with whether each is seen: the unseen first, and both in the order
 * they came in. It reads on until there are [count] unseen, or as many of any when the channel is
 * known to have [noneUnseen], but not through a whole channel for it.
 */
internal suspend fun unseenFirst(
    count: Int,
    noneUnseen: Boolean,
    page: suspend (Int) -> TaPage<TaVideo>,
    seenAmong: suspend (List<TaVideo>) -> Set<String>,
): List<Pair<TaVideo, Boolean>> {
    val unseen = mutableListOf<TaVideo>()
    val seen = mutableListOf<TaVideo>()
    for (number in 1..MOST_PAGES) {
        val read = page(number)
        val videos = read.data
        val opened = if (videos.isEmpty()) emptySet() else seenAmong(videos)
        val (known, new) = videos.partition { it.youtubeId in opened }
        seen += known
        unseen += new
        val enough = if (noneUnseen) unseen.size + seen.size else unseen.size
        if (enough >= count || !read.hasMore) break
    }
    return (unseen.map { it to false } + seen.map { it to true }).distinctBy { (video, _) ->
        video.youtubeId
    }
}

private const val MOST_PAGES = 8
