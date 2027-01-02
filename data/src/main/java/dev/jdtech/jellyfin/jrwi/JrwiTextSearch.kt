package dev.jdtech.jellyfin.jrwi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Searches what's said in the transcripts and written in the comments, for one search page: on the
 * archiver, or in offline mode in what's kept with the downloads. That's read from the phone once,
 * at the first search, and let go of with the page.
 */
class JrwiTextSearch
internal constructor(private val jrwiApi: JrwiApi, private val phone: JrwiPhoneLibrary) {
    private val reading = Mutex()
    private var onPhone: JrwiPhoneText? = null

    private val offline: Boolean
        get() = !jrwiApi.isOnline

    /** Whether it can be searched: the archiver can since its 0.27.0, and the phone by itself. */
    suspend fun isOffered(): Boolean = offline || jrwiApi.has(JrwiFeature.SEARCH_TEXT) == true

    /** A page of the episodes with lines that match; on the phone they're all on the first. */
    suspend fun lines(
        query: String,
        show: String?,
        order: JrwiSearchOrder,
        page: Int,
        pageSize: Int,
    ): JrwiFoundPage<JrwiFoundEpisode> =
        if (offline) inPhoneText { it.lines(query, show, order) }
        else jrwiApi.searchLines(query, show, order, page, pageSize)

    /** Every line of one episode that matches, in the order they're said. */
    suspend fun linesOf(itemId: Long, query: String): JrwiFoundEpisode? =
        if (offline) inPhoneText { it.linesOf(itemId, query) }
        else jrwiApi.searchLinesOf(itemId, query)

    /** A page of the comments that match, as [lines] gives episodes. */
    suspend fun comments(
        query: String,
        show: String?,
        order: JrwiSearchOrder,
        page: Int,
        pageSize: Int,
    ): JrwiFoundPage<JrwiFoundComment> =
        if (offline) inPhoneText { it.comments(query, show, order) }
        else jrwiApi.searchComments(query, show, order, page, pageSize)

    private suspend fun <T> inPhoneText(search: (JrwiPhoneText) -> T): T {
        val text = reading.withLock { onPhone ?: phone.text().also { onPhone = it } }
        return withContext(Dispatchers.Default) { search(text) }
    }
}
