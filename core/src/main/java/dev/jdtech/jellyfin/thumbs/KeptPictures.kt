package dev.jdtech.jellyfin.thumbs

import android.content.Context
import android.graphics.BitmapFactory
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
 * download, its season and its show, which the downloads list by the item's ID. TubeArchivist's
 * thumbnail stands in for one that Jellyfin doesn't have.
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
     * Where else to look for the picture [path] of a download, named by its place in the app's
     * files, when it isn't there: Jellyfin's own, as of a video that was just put in the queue, and
     * then TubeArchivist's thumbnail of it.
     */
    fun elsewhere(path: String): List<String> {
        val (itemId, name) =
            path.trim('/').split('/').takeIf { it.size == 3 }?.drop(1) ?: return emptyList()
        val type = if (name == "backdrop") "Backdrop/0" else "Primary"
        val server = repository().getBaseUrl().trimEnd('/')
        return listOfNotNull(
            "$server/Items/$itemId/Images/$type".takeIf { server.isNotEmpty() },
            runCatching { UUID.fromString(itemId) }.getOrNull()?.let(::taThumbnail),
        )
    }

    /** The address of TubeArchivist's thumbnail of the download [itemId], when it's a video's. */
    private fun taThumbnail(itemId: UUID): String? =
        taOfflineStore
            .videoIdForItem(itemId)
            ?.let(taOfflineStore::savedVideo)
            ?.thumbUrl
            ?.let(taApi::mediaUrl)

    /**
     * Fetches the pictures that aren't here yet, and forgets those no download needs any more.
     * False when some couldn't be fetched, to be tried again.
     */
    suspend fun update(): Boolean =
        withContext(Dispatchers.IO) {
            updating.withLock {
                forgetGone()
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

    /**
     * Clears what was kept with downloads that are gone, which deleting one normally does itself:
     * something still being fetched for it then could land here afterwards.
     */
    private suspend fun forgetGone() {
        // Looked at before the downloads are, so one added meanwhile isn't taken for gone
        val folders =
            listOf("images", "trickplay").flatMap {
                File(context.filesDir, it).listFiles().orEmpty().toList()
            }
        val details = taOfflineStore.savedVideoIds().mapNotNull(taOfflineStore::savedItemId)
        // Of every server, not only the one in use
        val items = mutableSetOf<UUID>()
        val around = mutableSetOf<UUID>()
        database.getMovies().mapTo(items) { it.id }
        database.getEpisodes().forEach {
            items += it.id
            around += listOf(it.seasonId, it.seriesId)
        }
        details.filter { it !in items }.forEach(taOfflineStore::delete)
        val names = (items + around).map { it.toString() }.toSet()
        folders.filter { it.name !in names }.forEach { it.deleteRecursively() }
        jrwiDownloads.trimCache()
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
        val primary = File(folder, "primary")
        // One that can't be shown is fetched again
        if (primary.isFile && !isPicture(primary)) primary.delete()
        val complete = File(folder, COMPLETE)
        // Marked so before without a picture, it's looked for again
        if (complete.isFile && primary.isFile) return true
        val images =
            try {
                repository().getItem(itemId)?.images
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "Could not ask for the pictures of $itemId")
                // TubeArchivist can still have one, as when Jellyfin no longer has the video
                fetchTaThumbnail(itemId, primary)
                return false
            } ?: return fetchTaThumbnail(itemId, primary)
        val fetched =
            listOf("primary" to images.primary, "backdrop" to images.backdrop).map { (name, uri) ->
                uri == null || fetch(uri.toString(), File(folder, name))
            }
        if (!fetched.all { it } || !fetchTaThumbnail(itemId, primary)) return false
        // Jellyfin can still be making one for a new video, so it's asked for again without
        if (primary.isFile) complete.createNewFile()
        return true
    }

    /** Puts TubeArchivist's thumbnail in [file] when nothing is there and there's one. */
    private fun fetchTaThumbnail(itemId: UUID, file: File): Boolean =
        file.isFile || taThumbnail(itemId)?.let { fetch(it, file) } ?: true

    private fun isPicture(file: File): Boolean {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        return size.outWidth > 0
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
