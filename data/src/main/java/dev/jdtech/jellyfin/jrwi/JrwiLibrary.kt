package dev.jdtech.jellyfin.jrwi

/**
 * Where the pages read the JRWI archive's lists from: the archiver, or in offline mode what's on
 * the phone, asked the same questions. So a page is the same page offline, with what there is.
 */
class JrwiLibrary(private val jrwiApi: JrwiApi, private val phone: JrwiPhoneLibrary) {
    /** Offline mode: there's only what's on the phone. */
    val offline: Boolean
        get() = !jrwiApi.isOnline

    suspend fun shows(): List<JrwiShow> = if (offline) phone.shows() else jrwiApi.getShows()

    suspend fun show(showId: String): JrwiShow =
        if (offline) phone.show(showId) else jrwiApi.getShow(showId)

    /** A page of one tab of a show, or of one season of it. */
    suspend fun showItems(
        showId: String,
        tab: String,
        season: Int?,
        page: Int,
    ): JrwiPage<JrwiItem> =
        if (offline) phone.posts(show = showId, tab = tab, season = season)
        else jrwiApi.getShowItems(showId, tab, season = season, page = page)

    /** A page of the posts that match, each on its own; on the phone, an episode is one of them. */
    suspend fun posts(
        page: Int,
        pageSize: Int,
        order: String,
        query: String?,
        show: String?,
        tab: String?,
        tag: String?,
    ): JrwiPage<JrwiItem> =
        if (offline) {
            phone.posts(query = query, show = show, tab = tab, tag = tag, order = order)
        } else {
            jrwiApi.getPosts(
                page = page,
                pageSize = pageSize,
                order = order,
                query = query,
                show = show,
                tab = tab,
                tag = tag,
            )
        }

    /** The search in transcripts and comments, for one search page. */
    fun textSearch(): JrwiTextSearch = JrwiTextSearch(jrwiApi, phone)

    /** The tags posts carry; see [JrwiApi.getTags]. */
    suspend fun tags(): List<JrwiTagCount> = if (offline) phone.tags() else jrwiApi.getTags()
}
