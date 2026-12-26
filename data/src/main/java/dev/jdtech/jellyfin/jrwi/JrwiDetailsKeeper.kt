package dev.jdtech.jellyfin.jrwi

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Brings what's kept on the phone around the JRWI downloads up to date, so their pages are the same
 * without a connection: the shows they're in, with their pictures and tabs, and the text and
 * comments of a downloaded video's own post, as an audio's download keeps the audio's.
 */
class JrwiDetailsKeeper(private val jrwiApi: JrwiApi, private val downloads: JrwiDownloads) {
    private val updating = Mutex()

    /** False when some couldn't be read, to be tried again. */
    suspend fun update(): Boolean {
        if (!jrwiApi.isConfigured || !jrwiApi.isOnline) return true
        return withContext(Dispatchers.IO) {
            updating.withLock {
                val shows = keepShows()
                keepVideoPosts() && shows
            }
        }
    }

    /**
     * Keeps each download's show as the archiver has it now, picture and all, and forgets those
     * with nothing left on the phone.
     */
    private suspend fun keepShows(): Boolean {
        // A download made before the show's ID was kept with it, and without its item on the
        // phone, asks the archiver once which show it's in
        val found =
            downloads.downloads.value
                .filter { it.showId == null && downloads.savedItem(it.itemId) == null }
                .map { download ->
                    kept("which show ${download.itemId} is in") {
                        val show = jrwiApi.getItem(download.itemId).show
                        downloads.update(download.itemId) { it.copy(showId = show) }
                    }
                }
        // Every show each is listed in, as the archive has them: some episodes are in another
        // show's Extras too
        val showIds =
            (downloads.downloads.value.flatMap {
                    downloads.savedItem(it.itemId)?.allShows ?: listOfNotNull(it.showId)
                } + downloads.savedVideos().flatMap { it.item.allShows })
                .toSet()
        val order =
            showIds.isEmpty() ||
                kept("the shows' order") {
                    downloads.keepShowOrder(jrwiApi.getShows().map { it.id })
                }
        val shows = showIds.map { showId ->
            kept("the show $showId") {
                downloads.keepShow(jrwiApi.getShow(showId)) { jrwiApi.openImage(it) }
            }
        }
        downloads.forgetShowsBut(showIds)
        return order && (found + shows).all { it }
    }

    private val JrwiItem.allShows: List<String>
        get() = listOf(show) + places.map { it.show }

    /** Keeps the text and comments of each downloaded video's own post, once. */
    private suspend fun keepVideoPosts(): Boolean =
        downloads
            .savedVideos()
            .map { it.item }
            .filter { downloads.savedVideoPost(it.id) == null }
            .map { item ->
                kept("the video post of ${item.id}") {
                    // With one version, the whole item is the post its page shows
                    val postId = item.video?.postId?.takeIf { item.hasBoth }
                    downloads.saveVideoPost(
                        item.id,
                        JrwiKeptPost(
                            post = postId?.let { jrwiApi.getPost(it) },
                            comments =
                                readAllComments { page ->
                                    if (postId != null) jrwiApi.getPostComments(postId, page)
                                    else jrwiApi.getComments(item.id, page)
                                },
                        ),
                    )
                }
            }
            .all { it }

    /** Whether [keep] went through, or never will as the archiver won't give it. */
    private suspend fun kept(what: String, keep: suspend () -> Unit): Boolean =
        try {
            keep()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not keep $what")
            e is JrwiApiException && e.code in 400..499
        }
}

/** Every comment, by asking [read] for one page after the other. */
suspend fun readAllComments(read: suspend (page: Int) -> JrwiPage<JrwiComment>): List<JrwiComment> {
    val comments = mutableListOf<JrwiComment>()
    for (page in 1..MAX_COMMENT_PAGES) {
        val result = read(page)
        comments += result.items
        if (!result.hasMore || result.items.isEmpty()) break
    }
    return comments
}

private const val MAX_COMMENT_PAGES = 20
