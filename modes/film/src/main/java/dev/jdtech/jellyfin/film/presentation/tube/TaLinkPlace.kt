package dev.jdtech.jellyfin.film.presentation.tube

/** What a link to YouTube is of, for putting it in a topic. */
internal sealed interface TaLinkPlace {
    data class Video(val id: String) : TaLinkPlace

    data class Channel(val id: String) : TaLinkPlace
}

/**
 * The video or channel a link is of, or that's named by its ID alone, or null for what only YouTube
 * can say: a channel by its handle, or the videos of a playlist.
 */
internal fun linkPlace(link: String): TaLinkPlace? {
    val channel = CHANNEL_LINK.find(link)?.groupValues?.get(1) ?: link.takeIf(CHANNEL_ID::matches)
    if (channel != null) return TaLinkPlace.Channel(channel)
    val video = VIDEO_LINK.find(link)?.groupValues?.get(1) ?: link.takeIf(VIDEO_ID::matches)
    return video?.let(TaLinkPlace::Video)
}

private const val VIDEO = "[A-Za-z0-9_-]{11}"
private const val CHANNEL = "UC[A-Za-z0-9_-]{22}"

private val VIDEO_ID = Regex(VIDEO)
private val CHANNEL_ID = Regex(CHANNEL)
private val VIDEO_LINK =
    Regex("""(?:youtu\.be/|[?&]v=|/(?:shorts|live|embed|v)/)($VIDEO)(?![A-Za-z0-9_-])""")
private val CHANNEL_LINK = Regex("""/channel/($CHANNEL)(?![A-Za-z0-9_-])""")
