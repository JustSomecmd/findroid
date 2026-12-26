package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import dev.jdtech.jellyfin.tubearchivist.TaComment
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Whose comments go with what's playing. */
sealed interface CommentSource {
    /** Those TubeArchivist saved of a YouTube video. */
    data class TubeArchivist(val videoId: String) : CommentSource

    /**
     * Those of a JRWI item. For an episode with both a video and an audio, only those of the post
     * [postId] that plays, as its page shows them; null for the whole item's. [audio] when it's the
     * audio that plays.
     */
    data class Jrwi(val itemId: Long, val postId: Long?, val audio: Boolean) : CommentSource {
        companion object {
            fun of(item: JrwiItem, audio: Boolean) =
                Jrwi(
                    itemId = item.id,
                    postId =
                        (if (audio) item.audio?.postId else item.video?.postId).takeIf {
                            item.hasBoth
                        },
                    audio = audio,
                )
        }
    }
}

/** The comments of a [CommentSource], in the order its page shows them. */
sealed interface LoadedComments {
    data class TubeArchivist(val comments: List<TaComment>) : LoadedComments

    data class Jrwi(val comments: List<JrwiComment>) : LoadedComments
}

/**
 * The comments to read in the players, from their server, or as kept with a download when that
 * can't be reached. The last ones stay for opening them again.
 */
@Singleton
class PlayingComments
@Inject
constructor(
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val jrwiApi: JrwiApi,
    private val jrwiDownloads: JrwiDownloads,
) {
    @Volatile private var last: Pair<CommentSource, LoadedComments>? = null

    /** Those of [source] when they were the last to load. */
    fun loaded(source: CommentSource): LoadedComments? = last?.takeIf { it.first == source }?.second

    /** Loads those of [source]; null when they can't be reached and aren't on the phone. */
    suspend fun load(source: CommentSource): LoadedComments? =
        withContext(Dispatchers.IO) {
            val comments =
                try {
                    when (source) {
                        is CommentSource.TubeArchivist -> ofVideo(source.videoId)
                        is CommentSource.Jrwi -> ofJrwi(source)
                    }.also { last = source to it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not load the comments")
                    null
                }
            comments ?: kept(source)
        }

    private suspend fun ofVideo(videoId: String): LoadedComments {
        val comments =
            try {
                taApi.getComments(videoId)
            } catch (e: TaApiException) {
                // None were saved for this video
                if (e.code == NOT_FOUND) emptyList() else throw e
            }
        return LoadedComments.TubeArchivist(comments.distinctBy { it.id })
    }

    private suspend fun ofJrwi(source: CommentSource.Jrwi): LoadedComments {
        // All of them, as the archive pages them newest first and they're shown most liked first
        val comments = mutableListOf<JrwiComment>()
        for (number in 1..MAX_PAGES) {
            val page =
                source.postId?.let { jrwiApi.getPostComments(it, number) }
                    ?: jrwiApi.getComments(source.itemId, number)
            comments += page.items
            if (!page.hasMore || page.items.isEmpty()) break
        }
        return LoadedComments.Jrwi(mostLikedFirst(comments))
    }

    private suspend fun kept(source: CommentSource): LoadedComments? =
        when (source) {
            is CommentSource.TubeArchivist ->
                taOfflineStore.load(source.videoId)?.let {
                    LoadedComments.TubeArchivist(it.comments.distinctBy { c -> c.id })
                }
            is CommentSource.Jrwi -> {
                val audio =
                    jrwiDownloads
                        .get(source.itemId)
                        ?.takeIf { it.done }
                        ?.let { jrwiDownloads.savedComments(source.itemId) }
                val video = jrwiDownloads.savedVideoPost(source.itemId)?.comments
                when {
                    source.postId == null -> audio ?: video
                    source.audio -> audio
                    else -> video
                }?.let { LoadedComments.Jrwi(mostLikedFirst(it)) }
            }
        }

    private fun mostLikedFirst(comments: List<JrwiComment>): List<JrwiComment> =
        comments.distinctBy { it.id }.sortedByDescending { it.likeCount ?: 0 }

    private companion object {
        const val NOT_FOUND = 404
        const val MAX_PAGES = 30
    }
}
