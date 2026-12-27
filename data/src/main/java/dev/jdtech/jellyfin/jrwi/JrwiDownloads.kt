package dev.jdtech.jellyfin.jrwi

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * What's kept on the phone of an episode or post, for when there's no connection: an episode's
 * audio, or a post without a video or audio, to read.
 */
@Serializable
data class JrwiDownload(
    val itemId: Long,
    /** The post whose audio is kept; null for a post that's kept to read. */
    val audioPostId: Long? = null,
    val title: String = "",
    val showName: String? = null,
    /**
     * The archiver's ID of its show, which the archiver gives every item from its post's tags, so
     * Downloads files it under its show by that, whatever its name. Null for downloads made before.
     */
    val showId: String? = null,
    val mime: String? = null,
    /** What the audio takes, as the archiver gave it, or a post with its files. */
    val size: Long? = null,
    /** The audio's ETag, to tell when the archiver has a new copy. */
    val etag: String? = null,
    /** All of it is on the phone. */
    val done: Boolean = false,
    /** The archiver refused it, so it won't be tried again by itself. */
    val failed: Boolean = false,
    /** When it was asked for, so the newest come first. */
    val addedAt: Long = 0,
    /** The post's files are kept too (decision 17), unless they were left out when it started. */
    val withFiles: Boolean = true,
    /** Where the archiver has its picture, for the queue until the picture is on the phone. */
    val thumbnail: String? = null,
) {
    val isAudio: Boolean
        get() = audioPostId != null

    /** The post its page opens on: the audio's, or the post itself. */
    val pagePostId: Long
        get() = audioPostId ?: itemId
}

/**
 * A post a download plays, [postId] of the item [itemId], whose transcript is kept with it.
 * [withFiles] when the download keeps the post's files, the transcript's PDF among them.
 */
data class JrwiTranscriptTarget(val itemId: Long, val postId: Long, val withFiles: Boolean)

/**
 * A JRWI episode whose archived video was downloaded through Jellyfin, as its other downloads are.
 * The episode is kept with the Jellyfin episode's ID, so the video's progress still goes to the
 * archive, and its page still opens, without a connection. With [withFiles] the post's files are
 * kept too, in the episode's folder, as with the audio's download.
 */
@Serializable
data class JrwiSavedVideo(
    val episodeId: String,
    val item: JrwiItem,
    val withFiles: Boolean = false,
    /**
     * Set when the Jellyfin episode is TubeArchivist's copy of the episode's YouTube video, a
     * TubeArchivist download that's listed with JRWI's too, rather than the archived video.
     */
    @SerialName("youtube_id") val youtubeId: String? = null,
    /**
     * The episode's show, for TubeArchivist's copy, which Jellyfin files under its channel rather
     * than under the show as it does the archived videos.
     */
    @SerialName("show_name") val showName: String? = null,
)

/** The text and comments of the post a page shows, as kept with its download. */
@Serializable
data class JrwiKeptPost(
    /** Null where the item itself is all there is to it. */
    val post: JrwiItem? = null,
    val comments: List<JrwiComment> = emptyList(),
)

/**
 * Starts and removes downloads of episodes' audio, and of posts to read, which run in the
 * background.
 */
interface JrwiDownloader {
    /**
     * Downloads the audio of [item], or the post itself when it has no video or audio, with what's
     * needed to show its page without a connection, and the post's files unless [withFiles] is
     * false. [showName] is its show's, when known, so it's listed under it while it waits in the
     * queue.
     */
    fun download(item: JrwiItem, withFiles: Boolean = true, showName: String? = null)

    /** Stops a download, if it's still going, and takes the episode off the phone. */
    fun remove(itemId: Long)

    /** Keeps what's new for a whole download, such as the post's files, without the audio again. */
    fun refresh(itemId: Long)

    /**
     * Keeps the post's files, when its download asked for them, and the episode's transcript on the
     * phone with the video's download, in the background.
     */
    fun keepFilesForVideo(itemId: Long)

    /**
     * The video's download is gone, and its files go too unless the audio's download keeps them.
     */
    fun forgetVideo(itemId: Long)
}

/**
 * The episodes whose audio is kept on the phone, and the posts kept to read. Each has a folder of
 * its own with its picture, the episode or post as the archiver gave it, its comments, its files
 * and any audio with the audio's own post, so its page and its audio both work without a
 * connection.
 */
class JrwiDownloads(context: Context) {
    private val dir = File(context.filesDir, "jrwi")
    private val cacheDir = context.cacheDir
    private val videoDir = File(dir, VIDEOS)
    private val showsDir = File(dir, SHOWS)
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val _downloads = MutableStateFlow(readAll())

    /** Every episode on the phone or on its way, newest first. */
    val downloads: StateFlow<List<JrwiDownload>> = _downloads.asStateFlow()

    private val _progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** How far each running download has got, from 0 to 1, by item ID. */
    val progress: StateFlow<Map<Long, Float>> = _progress.asStateFlow()

    private val _showOrder =
        MutableStateFlow(File(showsDir, SHOW_ORDER).takeIf { it.isFile }?.readLines().orEmpty())

    /**
     * The IDs of the archive's shows in the archiver's order, which is Shows' own, as last read
     * from it; empty before it was. Everything that lists shows goes by it.
     */
    val showOrder: StateFlow<List<String>> = _showOrder.asStateFlow()

    fun get(itemId: Long): JrwiDownload? = _downloads.value.firstOrNull { it.itemId == itemId }

    /** The finished download whose audio is the post [audioPostId]. */
    fun forAudio(audioPostId: Long): JrwiDownload? =
        _downloads.value.firstOrNull { it.audioPostId == audioPostId && it.done }

    /** The download of an episode, by any of its post IDs that a page or the player has. */
    fun forPost(postId: Long): JrwiDownload? =
        get(postId) ?: _downloads.value.firstOrNull { it.audioPostId == postId }

    /** The episode's picture on the phone, as an address an image loader takes. */
    fun thumbnailUri(itemId: Long): String? =
        thumbnailFile(itemId).takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

    fun audioFile(itemId: Long): File = File(folder(itemId), AUDIO)

    /** Where the audio goes while it downloads, so a stopped download can go on. */
    fun partFile(itemId: Long): File = File(folder(itemId), "$AUDIO.part")

    fun thumbnailFile(itemId: Long): File = File(folder(itemId), THUMBNAIL)

    /** How much of the phone a download takes, with all that's kept with it. */
    fun bytesOnPhone(itemId: Long): Long =
        folder(itemId).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * The picture for audio players kept with the audio's download (v0.37), the show's own one set
     * on the archiver; null when none is kept.
     */
    fun audioImageFile(itemId: Long): File? = File(folder(itemId), AUDIO_IMAGE).takeIf { it.isFile }

    /**
     * Keeps the archive's picture for audio players at [path] with the audio's download, in place
     * of one kept from another path, as when the show's picture was changed. [open] gives the
     * picture's bytes, or null when the archiver didn't. Blocks. True once it's kept.
     */
    fun keepAudioImage(itemId: Long, path: String, open: (String) -> InputStream?): Boolean {
        val target = File(folder(itemId), AUDIO_IMAGE)
        val from = File(folder(itemId), AUDIO_IMAGE_FROM)
        if (target.isFile && from.isFile && from.readText() == path) return true
        if (get(itemId) == null || !folder(itemId).isDirectory) return false
        val temp = File(target.path + ".part")
        return try {
            val input = open(path) ?: return false
            input.use { bytes -> temp.outputStream().use { bytes.copyTo(it) } }
            if (!temp.renameTo(target)) {
                temp.delete()
                return false
            }
            from.writeText(path)
            true
        } catch (e: IOException) {
            temp.delete()
            Timber.w(e, "Could not keep the audio picture of $itemId")
            false
        }
    }

    /**
     * The shows of the episodes on the phone, as kept with their downloads ([keepShow]), so JRWI's
     * Downloads can show each by its picture and tabs without a connection.
     */
    fun keptShows(): List<JrwiKeptShow> {
        val files =
            showsDir.listFiles { file -> file.name.endsWith(SHOW_SUFFIX) } ?: return emptyList()
        return files.mapNotNull { file ->
            val show =
                try {
                    json.decodeFromString(JrwiShow.serializer(), file.readText())
                } catch (e: Exception) {
                    Timber.w(e, "Could not read the kept show ${file.name}")
                    return@mapNotNull null
                }
            JrwiKeptShow(show, File(showsDir, show.id + PICTURE_SUFFIX).takeIf { it.isFile })
        }
    }

    /**
     * Keeps [show] on the phone with its picture, fetched with [open] unless the one kept came from
     * the same path. Blocks.
     */
    fun keepShow(show: JrwiShow, open: (String) -> InputStream?) {
        showsDir.mkdirs()
        File(showsDir, show.id + SHOW_SUFFIX)
            .writeText(json.encodeToString(JrwiShow.serializer(), show))
        val path = show.image ?: show.poster ?: show.banner ?: return
        val picture = File(showsDir, show.id + PICTURE_SUFFIX)
        val from = File(showsDir, show.id + PICTURE_FROM_SUFFIX)
        if (picture.isFile && from.isFile && from.readText() == path) return
        val temp = File(picture.path + ".part")
        try {
            val input = open(path) ?: return
            input.use { bytes -> temp.outputStream().use { bytes.copyTo(it) } }
            if (temp.renameTo(picture)) from.writeText(path) else temp.delete()
        } catch (e: IOException) {
            temp.delete()
            Timber.w(e, "Could not keep the picture of the show ${show.id}")
        }
    }

    /** Keeps the order the archiver lists its shows in as [showOrder]. Blocks. */
    fun keepShowOrder(showIds: List<String>) {
        if (showIds == _showOrder.value) return
        showsDir.mkdirs()
        File(showsDir, SHOW_ORDER).writeText(showIds.joinToString("\n"))
        _showOrder.value = showIds
    }

    /** Forgets the kept shows that none of [showIds] is. */
    fun forgetShowsBut(showIds: Set<String>) {
        showsDir.listFiles()?.forEach { file ->
            if (file.name == SHOW_ORDER) return@forEach
            val id = file.name.substringBefore('.')
            if (id !in showIds) file.delete()
        }
    }

    /**
     * The episode or post as it was when downloaded, with its pictures from the phone where they
     * were kept with it.
     */
    fun savedItem(itemId: Long): JrwiItem? {
        val item = read(itemId, ITEM, JrwiItem.serializer()) ?: return null
        return item
            .copy(thumbnail = thumbnailUri(itemId) ?: item.thumbnail)
            .withPicturesFrom(itemId)
    }

    /** The audio's own post, with its description, and its pictures from the phone likewise. */
    fun savedPost(itemId: Long): JrwiItem? =
        read(itemId, POST, JrwiItem.serializer())?.withPicturesFrom(itemId)

    private fun JrwiItem.withPicturesFrom(itemId: Long): JrwiItem {
        if (images.isEmpty()) return this
        val local = localUrls(itemId)
        return copy(images = images.map { it.copy(url = local[it.url] ?: it.url) })
    }

    // A post's files, kept with the download so the file inspector works without a connection

    /**
     * The files of the item's versions as listed when it was downloaded; empty from old archivers.
     */
    fun savedFiles(itemId: Long): List<JrwiPostFile>? =
        read(itemId, FILES, ListSerializer(JrwiPostFile.serializer()))

    fun saveFiles(itemId: Long, files: List<JrwiPostFile>) {
        write(itemId, FILES, json.encodeToString(ListSerializer(JrwiPostFile.serializer()), files))
    }

    /** Where a file of the item is kept on the phone, by its path under /files/. */
    fun fileFor(itemId: Long, path: String): File =
        File(File(folder(itemId), FILE_DIR), storedName(path))

    /** The phone's copy of one of the item's files, once it's whole. */
    fun localFile(itemId: Long, path: String?): File? =
        path?.let { fileFor(itemId, it) }?.takeIf { it.isFile }

    /** The phone's copy of one of the archive's files, whichever download it was kept with. */
    fun keptFile(path: String?): File? =
        dir.listFiles()
            ?.mapNotNull { it.name.toLongOrNull() }
            ?.firstNotNullOfOrNull { localFile(it, path) }

    /** What's inside one of the item's files, as the archiver gave it when it was downloaded. */
    fun savedPreview(itemId: Long, path: String?): JrwiPreview? = path?.let {
        read(itemId, "$PREVIEW_DIR/${storedName(it)}.json", JrwiPreview.serializer())
    }

    fun savePreview(itemId: Long, path: String, preview: JrwiPreview) {
        File(folder(itemId), PREVIEW_DIR).mkdirs()
        write(
            itemId,
            "$PREVIEW_DIR/${storedName(path)}.json",
            json.encodeToString(JrwiPreview.serializer(), preview),
        )
    }

    // An episode's transcript, kept by the post whose timeline its lines are in: the audio's with
    // the audio's download, the video's with the video's

    /**
     * Every post a download on the phone plays, whose transcript is kept with it: the audio's with
     * the audio's download, the video's with the video's.
     */
    fun transcriptTargets(): List<JrwiTranscriptTarget> =
        (_downloads.value.mapNotNull { download ->
                download.audioPostId?.let {
                    JrwiTranscriptTarget(download.itemId, it, download.withFiles)
                }
            } +
                savedVideos().mapNotNull { video ->
                    video.item.video?.postId?.let {
                        JrwiTranscriptTarget(video.item.id, it, video.withFiles)
                    }
                })
            .distinctBy { it.postId }

    /** Whether a download on the phone plays the post [postId], so its transcript is kept. */
    fun keepsTranscript(postId: Long): Boolean =
        _downloads.value.any { it.audioPostId == postId } ||
            savedVideos().any { it.item.video?.postId == postId }

    fun savedTranscript(postId: Long): JrwiTranscript? {
        val file = transcriptFile(postId)
        if (!file.exists()) return null
        return try {
            json.decodeFromString(JrwiTranscript.serializer(), file.readText())
        } catch (e: Exception) {
            Timber.w(e, "Could not read the kept transcript of $postId")
            null
        }
    }

    @Synchronized
    fun saveTranscript(postId: Long, transcript: JrwiTranscript) {
        val file = transcriptFile(postId)
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(json.encodeToString(JrwiTranscript.serializer(), transcript))
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
    }

    private fun deleteTranscript(postId: Long?) {
        postId?.let { transcriptFile(it).delete() }
    }

    private fun transcriptFile(postId: Long): File = File(File(dir, TRANSCRIPTS), "$postId.json")

    /**
     * How much the app understood of a transcript when it last went through the kept ones, as the
     * archiver's contract version: what a newer app reads as well isn't in a copy from before.
     */
    var transcriptsReadAs: Int
        get() =
            try {
                File(File(dir, TRANSCRIPTS), TRANSCRIPTS_READ_AS).readText().trim().toInt()
            } catch (_: IOException) {
                0
            } catch (_: NumberFormatException) {
                0
            }
        set(value) {
            val folder = File(dir, TRANSCRIPTS)
            folder.mkdirs()
            File(folder, TRANSCRIPTS_READ_AS).writeText(value.toString())
        }

    /** A file fetched only to be shown, such as a PDF to draw, which Android can clear. */
    fun cacheFileFor(path: String): File = File(File(cacheDir, CACHE_DIR), storedName(path))

    /** Clears the files fetched only to be shown that were fetched more than a week ago. */
    fun trimCache() {
        val oldest = System.currentTimeMillis() - CACHE_KEPT_MS
        File(cacheDir, CACHE_DIR)
            .listFiles()
            ?.filter { it.lastModified() < oldest }
            ?.forEach { it.delete() }
    }

    /** The archiver's addresses of the item's files mapped to the phone's copies. */
    private fun localUrls(itemId: Long): Map<String, String> =
        savedFiles(itemId)
            .orEmpty()
            .mapNotNull { file ->
                val url = file.url ?: return@mapNotNull null
                localFile(itemId, file.path)?.let { url to Uri.fromFile(it).toString() }
            }
            .toMap()

    /** The comments on the audio's own post, or on the post kept to read. */
    fun savedComments(itemId: Long): List<JrwiComment> =
        read(itemId, COMMENTS, ListSerializer(JrwiComment.serializer())).orEmpty()

    /** What's kept with a video's download of its own post, or null when that isn't here yet. */
    fun savedVideoPost(itemId: Long): JrwiKeptPost? {
        val file = videoPostFile(itemId)
        if (!file.exists()) return null
        return try {
            json.decodeFromString(JrwiKeptPost.serializer(), file.readText())
        } catch (e: Exception) {
            Timber.w(e, "Could not read the kept video post of $itemId")
            null
        }
    }

    /** Keeps the video's own post with its download, unless that's gone meanwhile. */
    @Synchronized
    fun saveVideoPost(itemId: Long, kept: JrwiKeptPost) {
        if (!File(videoDir, "$itemId.json").exists()) return
        val file = videoPostFile(itemId)
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(json.encodeToString(JrwiKeptPost.serializer(), kept))
        if (!temp.renameTo(file)) temp.delete()
    }

    private fun videoPostFile(itemId: Long): File = File(File(dir, VIDEO_POSTS), "$itemId.json")

    /**
     * What's kept of the post that [item]'s page shows for its [video] or its audio, or for a post
     * without either; null when the download that has it isn't on the phone.
     */
    fun keptPost(item: JrwiItem, video: Boolean): JrwiKeptPost? =
        if (video) {
            savedVideoPost(item.id)?.let { kept ->
                kept.copy(post = kept.post?.withPicturesFrom(item.id))
            }
        } else {
            get(item.id)
                ?.takeIf { it.done }
                ?.let { JrwiKeptPost(savedPost(item.id), savedComments(item.id)) }
        }

    /** Keeps what's needed to show the episode's page without a connection. */
    fun saveDetails(itemId: Long, item: JrwiItem, post: JrwiItem?, comments: List<JrwiComment>) {
        write(itemId, ITEM, json.encodeToString(JrwiItem.serializer(), item))
        post?.let { write(itemId, POST, json.encodeToString(JrwiItem.serializer(), it)) }
        write(
            itemId,
            COMMENTS,
            json.encodeToString(
                ListSerializer(JrwiComment.serializer()),
                comments,
            ),
        )
    }

    /** Adds a download that's about to start, or changes one. */
    @Synchronized
    fun put(download: JrwiDownload) {
        write(download.itemId, STATE, json.encodeToString(JrwiDownload.serializer(), download))
        _downloads.update { list ->
            (list.filter { it.itemId != download.itemId } + download).sortedByDescending {
                it.addedAt
            }
        }
    }

    /** Changes a download that's still listed; one removed meanwhile stays removed. */
    @Synchronized
    fun update(itemId: Long, change: (JrwiDownload) -> JrwiDownload): JrwiDownload? {
        val download = get(itemId)?.let(change) ?: return null
        put(download)
        return download
    }

    fun setProgress(itemId: Long, fraction: Float?) {
        _progress.update { if (fraction == null) it - itemId else it + (itemId to fraction) }
    }

    /**
     * Takes an episode's audio or a post off the phone, and the rest kept with it. The post's files
     * stay when the video's download keeps them.
     */
    @Synchronized
    fun delete(itemId: Long) {
        deleteTranscript(get(itemId)?.audioPostId)
        if (videoKeepsFiles(itemId)) {
            folder(itemId)
                .listFiles()
                ?.filter { it.name !in FILE_PARTS }
                ?.forEach { it.deleteRecursively() }
        } else {
            folder(itemId).deleteRecursively()
        }
        _downloads.update { list -> list.filter { it.itemId != itemId } }
        setProgress(itemId, null)
    }

    /** The post's files are wanted on the phone, with the audio's download or the video's. */
    fun keepsFiles(itemId: Long): Boolean =
        get(itemId)?.withFiles == true || videoKeepsFiles(itemId)

    fun videoKeepsFiles(itemId: Long): Boolean =
        readVideo(File(videoDir, "$itemId.json"))?.withFiles == true

    /**
     * Takes the post's files off the phone, unless the audio's or the video's download keeps them.
     */
    @Synchronized
    fun dropUnwantedFiles(itemId: Long) {
        if (keepsFiles(itemId)) return
        // Without the audio's download, the folder only held the video's files
        if (get(itemId) == null) folder(itemId).deleteRecursively()
        else FILE_PARTS.forEach { File(folder(itemId), it).deleteRecursively() }
    }

    /**
     * Keeps the episode with its Jellyfin episode, for a video downloaded through Jellyfin, with
     * the post's files when [withFiles] is true; null keeps what was asked for before. [youtubeId]
     * marks TubeArchivist's copy of the YouTube video, with its show's [showName].
     */
    @Synchronized
    fun saveVideo(
        item: JrwiItem,
        episodeId: String,
        withFiles: Boolean? = null,
        youtubeId: String? = null,
        showName: String? = null,
    ) {
        videoDir.mkdirs()
        val file = File(videoDir, "${item.id}.json")
        val files = withFiles ?: readVideo(file)?.withFiles ?: false
        val text =
            json.encodeToString(
                JrwiSavedVideo.serializer(),
                JrwiSavedVideo(episodeId, item, files, youtubeId, showName),
            )
        file.writeText(text)
    }

    /** The kept episode of a downloaded video, by any of its post IDs. */
    fun savedVideo(postId: Long): JrwiSavedVideo? =
        readVideo(File(videoDir, "$postId.json"))
            ?: savedVideos().firstOrNull { it.item.video?.postId == postId }

    /**
     * The Jellyfin episodes whose video was downloaded with its JRWI episode kept, with or without
     * TubeArchivist's copies of YouTube videos.
     */
    fun savedVideoEpisodeIds(withTubeArchivist: Boolean = true): Set<String> =
        savedVideos()
            .filter { withTubeArchivist || it.youtubeId == null }
            .map { it.episodeId }
            .toSet()

    /** The kept episode of the Jellyfin episode [episodeId], when its video was downloaded. */
    fun savedVideoForEpisode(episodeId: String): JrwiSavedVideo? =
        savedVideos().firstOrNull { it.episodeId == episodeId }

    /** The video's download is gone; its files go too, unless the audio's download keeps them. */
    @Synchronized
    fun deleteVideo(itemId: Long) {
        val file = File(videoDir, "$itemId.json")
        deleteTranscript(readVideo(file)?.item?.video?.postId)
        file.delete()
        videoPostFile(itemId).delete()
        dropUnwantedFiles(itemId)
    }

    /** The archived videos downloaded through Jellyfin, each with its item. */
    fun savedVideos(): List<JrwiSavedVideo> =
        videoDir.listFiles()?.mapNotNull { readVideo(it) }.orEmpty()

    private fun readVideo(file: File): JrwiSavedVideo? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString(JrwiSavedVideo.serializer(), file.readText())
        } catch (e: Exception) {
            Timber.w(e, "Could not read the kept JRWI video ${file.name}")
            null
        }
    }

    private fun folder(itemId: Long) = File(dir, itemId.toString())

    // A name of its own for each path, so no path can reach outside the folder, with the extension
    // kept for what opens it
    private fun storedName(path: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
        val hash = digest.take(10).joinToString("") { "%02x".format(it) }
        val extension =
            path.substringAfterLast('/').substringAfterLast('.', "").takeIf {
                it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit)
            }
        return if (extension != null) "$hash.$extension" else hash
    }

    private fun readAll(): List<JrwiDownload> =
        dir.listFiles()
            ?.mapNotNull { folder ->
                folder.name.toLongOrNull()?.let { read(it, STATE, JrwiDownload.serializer()) }
            }
            ?.sortedByDescending { it.addedAt }
            .orEmpty()

    private fun <T> read(
        itemId: Long,
        name: String,
        serializer: KSerializer<T>,
    ): T? {
        val file = File(folder(itemId), name)
        if (!file.exists()) return null
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            Timber.w(e, "Could not read $name of JRWI download $itemId")
            null
        }
    }

    // Through a file of its own first, so a half-written file never replaces a whole one
    private fun write(itemId: Long, name: String, text: String) {
        val folder = folder(itemId)
        folder.mkdirs()
        val temp = File(folder, "$name.tmp")
        temp.writeText(text)
        if (!temp.renameTo(File(folder, name))) {
            File(folder, name).writeText(text)
            temp.delete()
        }
    }

    private companion object {
        const val STATE = "download.json"
        const val ITEM = "item.json"
        const val POST = "post.json"
        const val COMMENTS = "comments.json"
        const val FILES = "files.json"
        const val FILE_DIR = "files"
        const val PREVIEW_DIR = "previews"
        const val CACHE_DIR = "jrwi-files"
        const val CACHE_KEPT_MS = 7 * 24 * 60 * 60 * 1000L
        const val AUDIO = "audio"
        const val THUMBNAIL = "thumbnail"
        const val AUDIO_IMAGE = "audio_image"
        const val AUDIO_IMAGE_FROM = "audio_image_from"
        const val VIDEOS = "videos"
        const val VIDEO_POSTS = "video_posts"
        const val SHOWS = "shows"
        const val SHOW_SUFFIX = ".json"
        const val PICTURE_SUFFIX = ".picture"
        const val PICTURE_FROM_SUFFIX = ".picture_from"
        const val SHOW_ORDER = "order"
        const val TRANSCRIPTS = "transcripts"
        const val TRANSCRIPTS_READ_AS = "read_as"
        // What's kept of the post's files, which a video's download can keep without the audio
        val FILE_PARTS = listOf(FILES, FILE_DIR, PREVIEW_DIR)
    }
}

/** A show kept on the phone with its downloads, and its picture there when it was fetched. */
data class JrwiKeptShow(val show: JrwiShow, val picture: File?)
