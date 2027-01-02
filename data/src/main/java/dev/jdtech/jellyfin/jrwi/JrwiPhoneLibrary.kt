package dev.jdtech.jellyfin.jrwi

import android.net.Uri
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.net.OfflineModeException
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.tubearchivist.searchable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Puts shows in the archiver's [order], as Shows lists them, and those it doesn't have after them
 * by name.
 */
fun <T> inShowOrder(
    order: List<String>,
    id: (T) -> String?,
    name: (T) -> String,
): Comparator<T> {
    val places = order.withIndex().associate { it.value to it.index }
    return compareBy({ id(it)?.let(places::get) ?: Int.MAX_VALUE }, { name(it).lowercase() })
}

/**
 * The JRWI archive as far as it's on the phone: the episodes whose audio or video was downloaded
 * and the posts kept to read, each as it was kept, with where it was left here, and their shows.
 * [JrwiLibrary] gives the pages this in offline mode.
 */
class JrwiPhoneLibrary(
    private val downloads: JrwiDownloads,
    private val progressStore: JrwiProgressStore,
    // Online or offline, as it is at the time
    private val repository: () -> JellyfinRepository,
) {
    /** Every episode and post on the phone, newest first. */
    private suspend fun all(): List<JrwiItem> =
        withContext(Dispatchers.IO) {
            (keptItems() + savedVideos().map { it.item })
                .distinctBy { it.id }
                .map { it.withPlaceHere() }
                .sortedWith(
                    compareByDescending<JrwiItem> { it.date.orEmpty() }.thenByDescending { it.id }
                )
        }

    // Those with their audio, and the posts to read
    private fun keptItems(): List<JrwiItem> =
        downloads.downloads.value.filter { it.done }.mapNotNull { downloads.savedItem(it.itemId) }

    private suspend fun savedVideos(): List<JrwiSavedVideo> {
        val whole =
            repository()
                .getDownloadedEpisodes()
                .filter { it.isDownloaded() }
                .map { it.id.toString() }
                .toSet()
        return downloads.savedVideos().filter { it.episodeId in whole }
    }

    /** With where it was left on this phone, unless what was kept with it is newer. */
    private fun JrwiItem.withPlaceHere(): JrwiItem {
        val here = progressStore.last(id) ?: return this
        val kept = progress?.updatedAt.orEmpty()
        return if (here.updatedAt.orEmpty() >= kept) copy(progress = here) else this
    }

    /**
     * Newest first, or oldest first with [order] "asc", those that have every word of [query] in
     * their title, text or tags, ignoring case and accents, and are in [show], its [tab] and
     * [season], with [tag].
     */
    suspend fun posts(
        query: String? = null,
        show: String? = null,
        tab: String? = null,
        season: Int? = null,
        tag: String? = null,
        order: String = "desc",
    ): JrwiPage<JrwiItem> {
        val words = query.orEmpty().searchable().split(' ').filter { it.isNotEmpty() }
        val found =
            all().filter { item ->
                (show == null && tab == null ||
                    item.allPlaces.any {
                        (show == null || it.show == show) && (tab == null || it.tab == tab)
                    }) &&
                    (season == null || (item.season ?: 1) == season) &&
                    (tag == null || tag in item.tags) &&
                    (words.isEmpty() ||
                        (listOf(item.title, item.bodyText.orEmpty()) + item.tags)
                            .joinToString(" ")
                            .searchable()
                            .let { text -> words.all { it in text } })
            }
        return onePage(if (order == "asc") found.reversed() else found)
    }

    /** The transcripts and comments kept with what's on the phone, to search in. */
    suspend fun text(): JrwiPhoneText =
        withContext(Dispatchers.IO) {
            val items = all()
            JrwiPhoneText(
                transcripts =
                    items.mapNotNull { item ->
                        // In the main post's timeline where that's here, as the archiver gives it
                        listOfNotNull(item.id, item.video?.postId, item.audio?.postId)
                            .distinct()
                            .firstNotNullOfOrNull(downloads::savedTranscript)
                            ?.let { item to it }
                    },
                comments =
                    items.flatMap { item ->
                        listOf(false, true)
                            .mapNotNull { video -> downloads.keptPost(item, video) }
                            .flatMap { kept ->
                                JrwiPhoneText.commentsOn(kept.post ?: item, kept.comments)
                            }
                            .distinctBy { it.comment.id }
                    },
            )
        }

    /** The feed's page: every episode and post with the comments kept with it. */
    suspend fun feed(): JrwiPage<JrwiFeedEntry> =
        withContext(Dispatchers.IO) {
            onePage(
                all().map { item ->
                    val kept =
                        downloads.keptPost(item, video = false)
                            ?: downloads.keptPost(item, video = true)
                    val comments =
                        kept
                            ?.comments
                            .orEmpty()
                            .sortedWith(compareBy({ !it.pinned }, { -(it.likeCount ?: 0) }))
                    JrwiFeedEntry(
                        post = item,
                        topComments = comments.take(FEED_COMMENTS),
                        moreComments = comments.size > FEED_COMMENTS,
                    )
                }
            )
        }

    /** The tags of what's on the phone, with how many have each. */
    suspend fun tags(): List<JrwiTagCount> =
        all()
            .flatMap { it.tags.distinct() }
            .groupingBy { it }
            .eachCount()
            .map { (name, count) -> JrwiTagCount(name = name, count = count) }

    /** The shows that have something on the phone, in the archiver's order, any others by name. */
    suspend fun shows(): List<JrwiShow> {
        val items = all()
        val showIds = items.flatMap { item -> item.allPlaces.map { it.show } }.distinct()
        return withContext(Dispatchers.IO) {
            val kept = downloads.keptShows().associateBy { it.show.id }
            showIds
                .map { showOf(it, items, kept[it]) }
                .sortedWith(inShowOrder(downloads.showOrder.value, { it.id }, { it.name }))
        }
    }

    suspend fun show(showId: String): JrwiShow = showOrNull(showId) ?: throw OfflineModeException()

    /** The show as it's kept with its downloads, or null with none on the phone. */
    suspend fun showOrNull(showId: String): JrwiShow? = shows().firstOrNull { it.id == showId }

    /** [showId] with its tabs and seasons counted from [items], as [kept] with a download of it. */
    private fun showOf(showId: String, items: List<JrwiItem>, kept: JrwiKeptShow?): JrwiShow {
        val inShow = items.filter { item -> item.allPlaces.any { it.show == showId } }
        val known = kept?.show ?: JrwiShow(id = showId, name = nameOf(showId, inShow))
        val here = inShow.flatMap { item ->
            item.allPlaces.filter { it.show == showId }.map { it.tab to item }
        }
        val tabs =
            here
                .groupBy({ it.first }, { it.second })
                .map { (id, inTab) ->
                    val tab = known.tabs.firstOrNull { it.id == id }
                    val seasons = inTab.groupBy { it.season ?: 1 }.toSortedMap(reverseOrder())
                    JrwiTab(
                        id = id,
                        name = tab?.name ?: id.replaceFirstChar { it.uppercase() },
                        count = inTab.size,
                        seasons =
                            seasons.map { (season, inSeason) ->
                                val name = tab?.seasons?.firstOrNull { it.season == season }?.name
                                JrwiSeason(season, name, inSeason.size)
                            },
                    )
                }
                // In the site's order, those it doesn't list last
                .sortedBy { tab ->
                    known.tabs
                        .indexOfFirst { it.id == tab.id }
                        .let { if (it < 0) Int.MAX_VALUE else it }
                }
        return known.copy(
            image = kept?.picture?.let { Uri.fromFile(it).toString() } ?: known.image,
            itemCount = inShow.size,
            latest = inShow.firstOrNull()?.date,
            tabs = tabs,
            seasons = emptyList(),
        )
    }

    /** A show's name from its downloads, for one that wasn't kept with them. */
    private fun nameOf(showId: String, items: List<JrwiItem>): String =
        items.firstNotNullOfOrNull { item ->
            if (item.show != showId) return@firstNotNullOfOrNull null
            downloads.get(item.id)?.showName ?: downloads.savedVideo(item.id)?.showName
        } ?: showId.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    /**
     * The episodes started on this phone and not finished that are on it, the one played last
     * first, each on the version played last, or the one that's here when that isn't.
     */
    suspend fun continueWatching(limit: Int): List<JrwiContinue> {
        val items = all().associateBy { it.id }
        return withContext(Dispatchers.IO) {
            val videos = savedVideos().map { it.item.id }.toSet()
            progressStore
                .started()
                .mapNotNull { (itemId, place) ->
                    val item = items[itemId] ?: return@mapNotNull null
                    val here =
                        listOfNotNull(
                            item.video?.postId?.takeIf { itemId in videos },
                            downloads.get(itemId)?.takeIf { it.done }?.audioPostId,
                        )
                    val postId = place.postId?.takeIf { it in here } ?: here.firstOrNull()
                    JrwiContinue(item, place.copy(postId = postId))
                }
                .take(limit)
        }
    }

    /** Every show and tab the item is in, also from archivers older than v0.13. */
    private val JrwiItem.allPlaces: List<JrwiPlace>
        get() = places.ifEmpty { ownTabs.map { JrwiPlace(show, it) } }

    private fun <T> onePage(items: List<T>) =
        JrwiPage(items, page = 1, pageSize = items.size.coerceAtLeast(1), total = items.size)

    private companion object {
        // As many as the archiver's feed gives with each post
        const val FEED_COMMENTS = 2
    }
}
