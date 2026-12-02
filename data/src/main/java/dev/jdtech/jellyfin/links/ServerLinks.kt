package dev.jdtech.jellyfin.links

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorLink
import dev.jdtech.jellyfin.coordinator.CoordinatorLinksIndexed
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * What the media coordinator knows of one video or episode on the other servers, with when it last
 * read each server whole. [jellyfinKnown] and [jrwiKnown] say whether its answer for that server
 * can be trusted (contract v0.3): while it hasn't read a server, the app keeps its own lookup.
 */
data class ServerLink(val link: CoordinatorLink, val indexed: CoordinatorLinksIndexed) {
    val jellyfinKnown: Boolean
        get() = indexed.jellyfin != null

    val jrwiKnown: Boolean
        get() = indexed.jrwi != null

    /** Jellyfin's copy of TubeArchivist's video, as a UUID. */
    val jellyfinFromTa: UUID?
        get() = link.jellyfinFromTa?.id?.let(::jellyfinUuid)

    /**
     * Jellyfin's item of the archiver's post [postId], else of any of the item's archived posts.
     */
    fun jellyfinForPost(postId: Long): UUID? {
        val own = link.jellyfin.filter { it.source == SOURCE_JRWI }
        val item = own.firstOrNull { it.jrwiPost == postId } ?: own.firstOrNull()
        return item?.id?.let(::jellyfinUuid)
    }

    companion object {
        private const val SOURCE_JRWI = "jrwi"
    }
}

/**
 * The coordinator's link table (phase 2), in place of the app's own searches through Jellyfin and
 * the archiver: one request says what a TubeArchivist video, a Jellyfin item or an archiver post is
 * on the other servers. Null whenever the coordinator isn't set up, doesn't have `links`, or can't
 * be reached, so the callers go on with their own lookups. Answers are kept for 10 minutes.
 */
class ServerLinks(private val coordinatorApi: CoordinatorApi) {
    private val kept = ConcurrentHashMap<String, Pair<ServerLink, Long>>()

    suspend fun youtube(youtubeId: String): ServerLink? =
        one("y:$youtubeId") { coordinatorApi.getLinks(youtubeIds = listOf(youtubeId)) }

    suspend fun jellyfin(itemId: UUID): ServerLink? {
        val id = jellyfinId(itemId)
        return one("j:$id") { coordinatorApi.getLinks(jellyfinIds = listOf(id)) }
    }

    suspend fun post(postId: Long): ServerLink? =
        one("p:$postId") { coordinatorApi.getLinks(jrwiPosts = listOf(postId)) }

    /**
     * Asks for many YouTube IDs in one go (100 a request), so a playlist or a page of cards finds
     * its Jellyfin copies at once rather than one by one. Returns what it found, by YouTube ID.
     */
    suspend fun youtube(youtubeIds: Collection<String>): Map<String, ServerLink> {
        val now = System.currentTimeMillis()
        val found = mutableMapOf<String, ServerLink>()
        val missing = mutableListOf<String>()
        for (id in youtubeIds.distinct()) {
            val hit = kept["y:$id"]?.takeIf { now - it.second < KEPT_MS }
            if (hit != null) found[id] = hit.first else missing += id
        }
        if (missing.isEmpty() || !usable()) return found
        try {
            val answer = coordinatorApi.getLinks(youtubeIds = missing)
            for (link in answer.links) {
                val id = link.asked.youtubeId ?: continue
                val serverLink = ServerLink(link, answer.indexed)
                kept["y:$id"] = serverLink to now
                found[id] = serverLink
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the coordinator for links")
        }
        return found
    }

    private suspend fun one(
        key: String,
        ask: suspend () -> dev.jdtech.jellyfin.coordinator.CoordinatorLinks,
    ): ServerLink? {
        val now = System.currentTimeMillis()
        kept[key]?.let { (link, at) -> if (now - at < KEPT_MS) return link }
        if (!usable()) return null
        return try {
            val answer = ask()
            val link = answer.links.firstOrNull() ?: return null
            ServerLink(link, answer.indexed).also { kept[key] = it to now }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the coordinator for links")
            null
        }
    }

    private suspend fun usable(): Boolean =
        coordinatorApi.isConfigured && coordinatorApi.has(CoordinatorFeature.LINKS)

    private companion object {
        const val KEPT_MS = 10 * 60_000L
    }
}

/** Jellyfin's ID as its REST API writes it, without dashes, as the coordinator keeps it. */
fun jellyfinId(id: UUID): String = id.toString().replace("-", "")

/** A Jellyfin ID with or without dashes as a UUID; null when it isn't one. */
fun jellyfinUuid(id: String): UUID? {
    val hex = id.replace("-", "")
    if (hex.length != 32) return null
    return try {
        UUID.fromString(
            "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
                "${hex.substring(16, 20)}-${hex.substring(20)}"
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}
