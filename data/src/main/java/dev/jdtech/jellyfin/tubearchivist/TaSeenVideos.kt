package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which TubeArchivist videos have been seen: those whose video page was opened on this phone. A
 * video downloaded before this was first used counts as seen, so a channel starts with nothing new
 * rather than every video it ever had.
 */
class TaSeenVideos(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** When this was first used, in seconds since 1970: videos downloaded before it are seen. */
    val since: Long =
        prefs.getLong(KEY_SINCE, 0L).takeIf { it > 0L }
            ?: (System.currentTimeMillis() / 1000).also {
                prefs.edit().putLong(KEY_SINCE, it).apply()
            }

    // Oldest first, so the oldest go when there are too many
    private var order: List<String> =
        prefs.getString(KEY_IDS, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    private val _seen = MutableStateFlow(order.toSet())

    /** The IDs of the videos whose page was opened. */
    val seen: StateFlow<Set<String>> = _seen.asStateFlow()

    /** Whether the video counts as seen, from its ID and when it was downloaded. */
    fun isSeen(youtubeId: String, dateDownloaded: Long?): Boolean =
        youtubeId in _seen.value || (dateDownloaded != null && dateDownloaded <= since)

    /** Notes that [youtubeId]'s video page was opened. */
    @Synchronized
    fun markSeen(youtubeId: String) {
        if (youtubeId in _seen.value) return
        order = (order + youtubeId).takeLast(MAX_IDS)
        prefs.edit().putString(KEY_IDS, order.joinToString("\n")).apply()
        _seen.value = order.toSet()
    }

    private companion object {
        const val PREFS_NAME = "ta_seen_videos"
        const val KEY_SINCE = "since"
        const val KEY_IDS = "ids"
        const val MAX_IDS = 5000
    }
}
