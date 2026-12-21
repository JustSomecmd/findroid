package dev.jdtech.jellyfin.player.local.domain

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What either player played last, kept so pressing play on headphones, in the car or in Android's
 * media controls can carry on with it after the app was closed, as its sound in the audio player.
 */
@Singleton
class LastPlayed @Inject constructor(@ApplicationContext context: Context) {
    private val prefs =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs ->
            // Kept before finished videos were forgotten, so it may be one long watched: dropped
            // once, so Android's media controls stop offering it
            if (prefs.getInt(VERSION, 0) < CURRENT_VERSION) {
                prefs.edit {
                    clear()
                    putInt(VERSION, CURRENT_VERSION)
                }
            }
        }

    /** A JRWI episode's audio, by the archiver post that plays. */
    data class Jrwi(override val title: String, override val subtitle: String?, val postId: Long) :
        Entry

    /**
     * A video in Jellyfin, [itemId] of [kind] (a Jellyfin `BaseItemKind` name), with [videoId] its
     * TubeArchivist video when it's one.
     */
    data class Video(
        override val title: String,
        override val subtitle: String?,
        val itemId: UUID,
        val kind: String,
        val videoId: String?,
    ) : Entry

    sealed interface Entry {
        val title: String
        val subtitle: String?
    }

    fun get(): Entry? {
        val title = prefs.getString(TITLE, null) ?: return null
        val subtitle = prefs.getString(SUBTITLE, null)
        return when (prefs.getString(TYPE, null)) {
            TYPE_JRWI ->
                prefs.getLong(POST_ID, 0L).takeIf { it > 0 }?.let { Jrwi(title, subtitle, it) }
            TYPE_VIDEO -> {
                val itemId =
                    prefs
                        .getString(ITEM_ID, null)
                        ?.let { runCatching { UUID.fromString(it) } }
                        ?.getOrNull() ?: return null
                Video(
                    title,
                    subtitle,
                    itemId,
                    prefs.getString(KIND, null) ?: "Episode",
                    prefs.getString(VIDEO_ID, null),
                )
            }
            else -> null
        }
    }

    fun set(entry: Entry) {
        prefs.edit {
            clear()
            putInt(VERSION, CURRENT_VERSION)
            putString(TITLE, entry.title)
            putString(SUBTITLE, entry.subtitle)
            when (entry) {
                is Jrwi -> {
                    putString(TYPE, TYPE_JRWI)
                    putLong(POST_ID, entry.postId)
                }
                is Video -> {
                    putString(TYPE, TYPE_VIDEO)
                    putString(ITEM_ID, entry.itemId.toString())
                    putString(KIND, entry.kind)
                    putString(VIDEO_ID, entry.videoId)
                }
            }
        }
    }

    /**
     * [itemId] or JRWI post [postId] was played to its end (or watched past most of it): nothing is
     * left to carry on with, so it's forgotten, and Android's media controls stop offering it.
     */
    fun finished(itemId: UUID? = null, postId: Long? = null) {
        val last = get() ?: return
        val same =
            when (last) {
                is Video -> itemId != null && last.itemId == itemId
                is Jrwi -> postId != null && last.postId == postId
            }
        if (same)
            prefs.edit {
                clear()
                putInt(VERSION, CURRENT_VERSION)
            }
    }

    /** Forgets what played last, so nothing offers to carry on with it. */
    fun forget() {
        prefs.edit {
            clear()
            putInt(VERSION, CURRENT_VERSION)
        }
    }

    private companion object {
        const val PREFS = "last_played"
        const val VERSION = "version"
        const val CURRENT_VERSION = 2
        const val TYPE = "type"
        const val TYPE_JRWI = "jrwi"
        const val TYPE_VIDEO = "video"
        const val TITLE = "title"
        const val SUBTITLE = "subtitle"
        const val POST_ID = "post_id"
        const val ITEM_ID = "item_id"
        const val KIND = "kind"
        const val VIDEO_ID = "video_id"
    }
}
