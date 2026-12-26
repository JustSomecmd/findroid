package dev.jdtech.jellyfin.thumbs

import android.content.Context
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPhoneLibrary
import dev.jdtech.jellyfin.work.KeepForOfflineWorker
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber

/**
 * The servers' pictures that go with what's downloaded, kept on the phone so they show without a
 * connection: TubeArchivist's thumbnails of the videos, their channels' banners and avatars and
 * their playlists' pictures, the JRWI archive's of its episodes, and Jellyfin's own of each
 * download, its season and its show, which the downloads list by the item's ID.
 *
 * [KeepForOfflineWorker] brings them up to date, and goes on until every picture is in; the app's
 * picture loader asks [file] for the kept copy when a picture's server can't be asked.
 */
class KeptPictures(
    private val context: Context,
    private val appPreferences: AppPreferences,
    private val taApi: TaApi,
    private val jrwiApi: JrwiApi,
    private val client: PictureClient,
    private val database: ServerDatabaseDao,
    private val taOfflineStore: TaOfflineStore,
    private val taPhone: TaPhoneLibrary,
    private val jrwiDownloads: JrwiDownloads,
    private val jrwiTaThumbs: JrwiTaThumbs,
    // Online or offline, as it is at the time
    private val repository: () -> JellyfinRepository,
) {
    private val dir = File(context.filesDir, "kept_pictures")
    private val updating = Mutex()

    // The names of the kept files, so asking for one that isn't kept reads nothing
    private val kept: MutableSet<String> by lazy {
        ConcurrentHashMap.newKeySet<String>().apply {
            dir.list()?.filterTo(this) { !it.endsWith(PART) }
        }
    }

    /** The kept copy of the picture at the address [url], or null when there's none. */
    fun file(url: String): File? = name(url).takeIf { it in kept }?.let { File(dir, it) }

    /**
     * Where Jellyfin has the picture [path] of a download, named by its place in the app's files,
     * for one that isn't here yet, as of a video that was just put in the queue.
     */
    fun jellyfinUrl(path: String): String? {
        val (itemId, name) =
            path.trim('/').split('/').takeIf { it.size == 3 }?.drop(1) ?: return null
        val type = if (name == "backdrop") "Backdrop/0" else "Primary"
        val server =
            repository().getBaseUrl().trimEnd('/').ifEmpty {
                return null
            }
        return "$server/Items/$itemId/Images/$type"
    }

    /**
     * Fetches the pictures that aren't here yet, and forgets those no download needs any more.
     * False when some couldn't be fetched, to be tried again.
     */
    suspend fun update(): Boolean =
        withContext(Dispatchers.IO) {
            updating.withLock {
                val wanted = serversPictures()
                val names = wanted.map { name(it) }.toSet()
                dir.listFiles()
                    ?.filter { it.name !in names }
                    ?.forEach { file ->
                        kept -= file.name
                        file.delete()
                    }
                val servers = wanted.map { url ->
                    val file = File(dir, name(url))
                    fetch(url, file).also { if (file.isFile) kept += file.name }
                }
                val jellyfin = jellyfinItems().map { fetchJellyfin(it) }
                (servers + jellyfin).all { it }
            }
        }

    /** The addresses of TubeArchivist's and the archive's pictures that the downloads show. */
    private suspend fun serversPictures(): Set<String> = buildSet {
        fun fromTa(path: String?) = taApi.mediaUrl(path)?.let { add(it) }
        fun fromArchive(path: String?) = jrwiApi.fileUrl(path)?.let { add(it) }

        taOfflineStore.savedVideoIds().mapNotNull(taOfflineStore::savedVideo).forEach { video ->
            fromTa(video.thumbUrl)
            fromTa(video.channel?.thumbUrl)
            fromTa(video.channel?.bannerUrl)
        }
        taPhone.playlists().data.forEach { fromTa(it.thumbUrl) }
        val items =
            jrwiDownloads.savedVideos().map { it.item } +
                jrwiDownloads.downloads.value.mapNotNull { jrwiDownloads.savedItem(it.itemId) }
        items.forEach { item ->
            // An audio download keeps its own
            fromArchive(item.thumbnail?.takeUnless { it.startsWith("file:") })
            // The better one TubeArchivist has of an episode on YouTube
            jrwiTaThumbs.youtubeIdOf(item)?.let { fromTa(jrwiTaThumbs.resolve(it)) }
        }
    }

    /** Every download from Jellyfin, with the seasons and shows they're listed under. */
    private suspend fun jellyfinItems(): Set<UUID> {
        val server = appPreferences.getValue(appPreferences.currentServer) ?: return emptySet()
        return buildSet {
            database.getMoviesByServerId(server).mapTo(this) { it.id }
            database.getEpisodesByServerId(server).forEach {
                add(it.id)
                add(it.seasonId)
                add(it.seriesId)
            }
        }
    }

    /** Where `FindroidImages` has a download's pictures. True once they're in. */
    private suspend fun fetchJellyfin(itemId: UUID): Boolean {
        val folder = File(context.filesDir, "images/$itemId")
        val complete = File(folder, COMPLETE)
        if (complete.isFile) return true
        val images =
            try {
                repository().getItem(itemId)?.images ?: return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "Could not ask for the pictures of $itemId")
                return false
            }
        val fetched =
            listOf("primary" to images.primary, "backdrop" to images.backdrop).map { (name, uri) ->
                uri == null || fetch(uri.toString(), File(folder, name))
            }
        // Jellyfin can still be making one for a new video, so it's asked for again without
        if (images.primary != null && fetched.all { it }) complete.createNewFile()
        return fetched.all { it }
    }

    /** True once the picture at [url] is in [file], or when its server says there's none. */
    private fun fetch(url: String, file: File): Boolean {
        if (file.length() > 0) return true
        return try {
            client.http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when {
                    response.code == NOT_FOUND -> true
                    !response.isSuccessful -> false
                    // Such as a Wi-Fi network's own page to sign in on
                    response.body.contentType()?.type == "text" -> false
                    else -> {
                        file.parentFile?.mkdirs()
                        val part = File(file.path + PART)
                        part.outputStream().use { response.body.byteStream().copyTo(it) }
                        part.renameTo(file)
                    }
                }
            }
        } catch (e: Exception) {
            Timber.d(e, "Could not keep a picture")
            false
        }
    }

    /**
     * What a picture is kept as: by its path on its server, so it's found again when the server's
     * address changes, as from the home network's to one that works everywhere.
     */
    private fun name(url: String): String {
        val path =
            listOfNotNull(taApi.baseUrl, jrwiApi.baseUrl)
                .firstOrNull { url.startsWith(it) }
                ?.let { url.removePrefix(it) } ?: url
        val digest = MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PART = ".part"
        const val COMPLETE = "complete"
        const val NOT_FOUND = 404
    }
}
