package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.net.OfflineModeException

/**
 * Where the pages read TubeArchivist's library from: its server, or in offline mode what's on the
 * phone, asked the same questions. So a page is the same page offline, with what there is.
 */
class TaLibrary(private val taApi: TaApi, private val phone: TaPhoneLibrary) {
    /** Offline mode: there's only what's on the phone. */
    val offline: Boolean
        get() = !taApi.isOnline

    suspend fun videos(
        page: Int = 1,
        channel: String? = null,
        watch: String? = null,
        sort: String? = null,
        order: String? = null,
        type: String? = null,
    ): TaPage<TaVideo> =
        if (offline) phone.videos(channel, watch, sort, order, type)
        else
            taApi.getVideos(
                page = page,
                channel = channel,
                watch = watch,
                sort = sort,
                order = order,
                type = type,
            )

    suspend fun video(videoId: String): TaVideo =
        if (offline) phone.video(videoId) ?: throw OfflineModeException()
        else taApi.getVideo(videoId)

    suspend fun channels(page: Int = 1, subscribedOnly: Boolean = false): TaPage<TaChannel> =
        if (offline) phone.channels(subscribedOnly) else taApi.getChannels(page, subscribedOnly)

    suspend fun channel(channelId: String): TaChannel =
        if (offline) phone.channel(channelId) ?: throw OfflineModeException()
        else taApi.getChannel(channelId)

    suspend fun channelNav(channelId: String): TaChannelNav =
        if (offline) phone.channelNav(channelId) else taApi.getChannelNav(channelId)

    suspend fun channelTotals(channelId: String): TaChannelTotals =
        if (offline) phone.channelTotals(channelId) else taApi.getChannelTotals(channelId)

    suspend fun channelPlaylists(channelId: String, page: Int = 1): TaPage<TaPlaylist> =
        if (offline) phone.playlists(channelId)
        else taApi.getPlaylists(page = page, channel = channelId)

    suspend fun search(query: String): TaSearchResults =
        if (offline) phone.search(query) else taApi.search(query)

    /** Whether sizes are in GB rather than GiB, as TubeArchivist's user settings have it. */
    suspend fun usesMetricSizes(): Boolean =
        if (offline) phone.metricSizes else taApi.usesMetricSizes().also { phone.metricSizes = it }
}
