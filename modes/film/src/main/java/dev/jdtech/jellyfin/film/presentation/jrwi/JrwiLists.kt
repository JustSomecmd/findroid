package dev.jdtech.jellyfin.film.presentation.jrwi

import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPage
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiProgressChange
import dev.jdtech.jellyfin.tubearchivist.TaPage
import dev.jdtech.jellyfin.tubearchivist.TaPaginate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.map
import timber.log.Timber

/** A page of the archiver's list in the shape the TubeArchivist lists are paged with. */
fun <T> JrwiPage<T>.asTaPage(): TaPage<T> =
    TaPage(
        data = items,
        paginate =
            TaPaginate(
                currentPage = page,
                lastPage = if (hasMore) page + 1 else page,
                totalHits = total,
            ),
    )

/** Messages the JRWI pages show as a short note. */
object JrwiMessages {
    const val SAVED = "jrwi:saved"
    const val CHECK_STARTED = "jrwi:check_started"
    const val CHECK_RUNNING = "jrwi:check_running"
    const val NOT_IN_JELLYFIN = "jrwi:not_in_jellyfin"
    const val NOT_SAVED = "jrwi:not_saved"
    const val STOPPING = "jrwi:stopping"
    const val NOTHING_RUNNING = "jrwi:nothing_running"
    const val REREAD_STARTED = "jrwi:reread_started"
    const val PODCAST_READING = "jrwi:podcast_reading"
}

/** [this] with the progress just saved for one of its items. */
internal fun List<JrwiItem>.withProgress(change: JrwiProgressChange): List<JrwiItem> {
    return map { if (it.id == change.itemId) it.copy(progress = change.progress) else it }
}

/**
 * A single post with the progress just saved for its episode, when it's one of the episode's
 * versions. The archive keeps one record per episode, so every version shows it.
 */
internal fun JrwiItem.withEpisodeProgress(change: JrwiProgressChange): JrwiItem {
    if (video == null && audio == null) return this
    if ((itemId ?: id) != change.itemId && id != change.itemId) return this
    return copy(progress = change.progress)
}

/** A post's own progress, for its watched mark; null for a post without a video or audio. */
internal suspend fun JrwiApi.postProgress(post: JrwiItem): JrwiProgress? {
    if (post.video == null && post.audio == null) return null
    return try {
        getProgress(post.id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.d(e, "No progress for post ${post.id}")
        null
    }
}

/** A post's first comments as the site's feed picks them: pinned ones, then the most liked. */
internal fun List<JrwiComment>.topComments(count: Int): List<JrwiComment> =
    sortedWith(compareBy<JrwiComment>({ !it.pinned }, { -(it.likeCount ?: 0) })).take(count)
