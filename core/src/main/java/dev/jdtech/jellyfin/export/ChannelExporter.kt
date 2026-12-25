package dev.jdtech.jellyfin.export

import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** How far an export is. */
data class ExportProgress(
    val channelName: String = "",
    /** Counted from 1. */
    val channel: Int = 0,
    val channels: Int = 0,
    /** The channel's videos are still being listed, so the totals aren't known yet. */
    val listing: Boolean = false,
    /** The title of the video it's at. */
    val title: String = "",
    val videosDone: Int = 0,
    val videosTotal: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
)

/** Something that couldn't be exported, while the rest went on. */
data class ExportGap(
    val channelId: String,
    val videoId: String?,
    val title: String,
    /** Such as the video's file, or its thumbnail. */
    val what: String,
    val reason: String,
)

data class ExportReport(val videos: Int, val bytes: Long, val gaps: List<ExportGap>)

/** TubeArchivist can't be reached any more; the export can go on once it can. */
class ServerUnreachableException(cause: Throwable) : IOException(cause.message, cause)

/**
 * Writes channels from TubeArchivist ([source]) to a folder ([root]), as [EXPORT_README] lays it
 * out, for another app to show without the server. What's in the folder already is kept: a video
 * whose file hasn't changed isn't downloaded again, and one that was cut off goes on where it
 * stopped. So exporting again brings an export up to date, or finishes it. Videos that are gone
 * from the server stay in the export's folders.
 *
 * [workDir] keeps the lists while they're worked through, as a channel can have more than fits in
 * memory, and which file was being downloaded to [destination].
 */
class ChannelExporter(
    private val source: TaExportSource,
    private val root: ExportFolder,
    private val workDir: File,
    private val destination: String,
    private val retryDelayMs: Long = 2_000L,
    private val report: suspend (ExportProgress) -> Unit,
) {
    private val json = Json
    private val pretty = Json { prettyPrint = true }
    private val gaps = mutableListOf<ExportGap>()
    private var progress = ExportProgress()

    private class Listed(val file: File, val ids: Set<String>, val playlists: Set<String>)

    /**
     * Exports the channels. Throws a [ServerUnreachableException] when it can go on later, and
     * anything else when it can't.
     */
    suspend fun export(channelIds: List<String>): ExportReport =
        try {
            exportAll(channelIds)
        } catch (e: ServerUnreachableException) {
            throw e
        } catch (e: IOException) {
            if (e !is TaHttpException || e.passing) checkServer(e)
            throw e
        }

    private suspend fun exportAll(channelIds: List<String>): ExportReport =
        withContext(Dispatchers.IO) {
            workDir.mkdirs()
            val version = source.json(PING).jsonObjectOrNull?.text("version")
            root.writeText("README.txt", EXPORT_README)
            hideFromGallery()

            // Listed first, so the progress knows what's ahead
            progress = progress.copy(channels = channelIds.size, listing = true)
            val listed = LinkedHashMap<String, Pair<JsonObject, Listed>>()
            channelIds.forEachIndexed { index, id ->
                val channel =
                    optional(id, null, id, "channel") { ask("api/channel/$id/") }.jsonObjectOrNull
                if (channel != null) {
                    step(channel = index + 1, channelName = channel.text("channel_name").orEmpty())
                    listed[id] = channel to listVideos(id)
                }
            }
            val customPlaylists = pages("api/playlist/", "type" to "custom")

            var videos = 0
            var bytes = 0L
            progress = progress.copy(listing = false)
            listed.entries.forEachIndexed { index, (id, found) ->
                val (channel, list) = found
                val name = channel.text("channel_name").orEmpty()
                step(channel = index + 1, channelName = name, title = "")
                val gapsBefore = gaps.size
                writeIndex(version, id, name, exported = false, 0, 0L, emptyList())
                val (count, size) = exportChannel(id, channel, list, customPlaylists)
                videos += count
                bytes += size
                val own = gaps.drop(gapsBefore)
                writeIndex(version, id, name, exported = true, count, size, own)
                list.file.delete()
            }
            ExportReport(videos, bytes, gaps.toList())
        }

    private suspend fun step(
        channel: Int = progress.channel,
        channelName: String = progress.channelName,
        title: String = progress.title,
    ) {
        progress = progress.copy(channel = channel, channelName = channelName, title = title)
        report(progress)
    }

    /** Has the phone's gallery leave out thousands of thumbnails and videos. */
    private fun hideFromGallery() {
        try {
            if (root.size(NO_MEDIA) == null) root.write(NO_MEDIA).close()
        } catch (_: ExportStorageException) {
            // Only for looks; storage that's gone says so at the next file
        }
    }

    // Listing

    /**
     * Every video of the channel, oldest first, a line each in a file. TubeArchivist gives at most
     * 10,000 for one question, so a channel with more is asked for from both ends, and by type.
     */
    private suspend fun listVideos(channelId: String): Listed {
        val file = File(workDir, "$channelId.jsonl")
        val ids = LinkedHashSet<String>()
        val playlists = LinkedHashSet<String>()
        file.bufferedWriter().use { out ->
            suspend fun read(order: String, type: String?): Boolean {
                val query =
                    listOfNotNull(
                        "channel" to channelId,
                        "sort" to "published",
                        "order" to order,
                        type?.let { "type" to it },
                    )
                return eachPage("api/video/", query) { video ->
                    val id = video.text("youtube_id") ?: return@eachPage
                    if (!ids.add(id)) return@eachPage
                    video.array("playlist").mapNotNullTo(playlists) { it.textOrNull }
                    out.writeLine(video)
                    progress =
                        progress.copy(
                            videosTotal = progress.videosTotal + 1,
                            bytesTotal = progress.bytesTotal + (video.long("media_size") ?: 0L),
                        )
                    report(progress)
                }
            }
            val cut = read("asc", null)
            if (cut) {
                read("desc", null)
                VIDEO_TYPES.forEach { type -> if (read("asc", type)) read("desc", type) }
            }
        }
        return Listed(file, ids, playlists)
    }

    /**
     * Calls [each] with everything on every page of a list. True when TubeArchivist has more than
     * it gives.
     */
    private suspend fun eachPage(
        path: String,
        query: List<Pair<String, String>>,
        each: suspend (JsonObject) -> Unit,
    ): Boolean {
        var page = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            val answer =
                try {
                    ask(path, *query.toTypedArray(), "page" to page.toString())
                } catch (e: TaHttpException) {
                    // Older versions answer an empty list so
                    if (e.code == NOT_FOUND) return false
                    throw e
                }
            // An empty list can come without its pages
            val body = answer.jsonObjectOrNull ?: return false
            body.array("data").forEach { item -> item.jsonObjectOrNull?.let { each(it) } }
            val paginate = body["paginate"].jsonObjectOrNull ?: return false
            // False on the last page
            val last = (paginate["last_page"] as? JsonPrimitive)?.intOrNull ?: 0
            if (page >= last) {
                return (paginate["max_hits"] as? JsonPrimitive)?.booleanOrNull == true ||
                    (paginate.long("total_hits") ?: 0L) >= MOST_HITS
            }
            page++
        }
    }

    private suspend fun pages(path: String, vararg query: Pair<String, String>): List<JsonObject> =
        buildList {
            eachPage(path, query.toList()) { add(it) }
        }

    // A channel

    /** Exports one channel: how many videos have their file, and those files' size. */
    private suspend fun exportChannel(
        id: String,
        channel: JsonObject,
        list: Listed,
        customPlaylists: List<JsonObject>,
    ): Pair<Int, Long> {
        val folder = root.folder(CHANNELS).folder(id)
        writeChannel(id, folder, channel, list)
        writePlaylists(id, folder, list, customPlaylists)
        writeQueue(id, folder)

        val videosFolder = folder.folder(VIDEOS)
        var count = 0
        var bytes = 0L
        // Every video's details, without what's the same for all, for videos.json
        val slim = File(workDir, "$id-done.jsonl")
        slim.bufferedWriter().use { out ->
            list.file.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val video = json.parseToJsonElement(line).jsonObjectOrNull ?: continue
                    step(title = video.text("title").orEmpty())
                    val doneBefore = progress.bytesDone
                    val written = exportVideo(id, videosFolder, video)
                    val export = written["export"].jsonObjectOrNull
                    export?.long("media_bytes")?.let {
                        count++
                        bytes += it
                    }
                    out.writeLine(
                        JsonObject(
                            written - "channel" +
                                ("export" to JsonObject(export.orEmpty() - "similar"))
                        )
                    )
                    progress =
                        progress.copy(
                            videosDone = progress.videosDone + 1,
                            bytesDone = doneBefore + (video.long("media_size") ?: 0L),
                        )
                    report(progress)
                }
            }
        }
        folder.writeWhole("videos.json") { stream ->
            val out = stream.writer()
            out.write("[\n")
            slim.bufferedReader().useLines { lines ->
                lines.forEachIndexed { index, line ->
                    if (index > 0) out.write(",\n")
                    out.write(line)
                }
            }
            out.write("\n]\n")
            out.flush()
        }
        slim.delete()
        return count to bytes
    }

    private suspend fun writeChannel(
        id: String,
        folder: ExportFolder,
        channel: JsonObject,
        list: Listed,
    ) {
        val name = channel.text("channel_name").orEmpty()
        val aggs = optional(id, null, name, "totals") { ask("api/channel/$id/aggs/") }
        val nav = optional(id, null, name, "tabs") { ask("api/channel/$id/nav/") }
        val counted = aggs.jsonObjectOrNull?.get("total_items").jsonObjectOrNull?.long("value")
        if (counted != null && list.ids.size < counted) {
            gap(id, null, name, "videos", "$counted on the server, ${list.ids.size} listed")
        }
        val pictures =
            listOf("banner", "thumb", "tvart").associateWith { kind ->
                picture(id, null, name, folder, "", kind, channel.text("channel_${kind}_url"))
            }
        folder.writeText(
            "channel.json",
            pretty(
                channel.exporting {
                    pictures.forEach { (kind, file) -> put(kind, file) }
                    put("aggs", aggs ?: JsonNull)
                    put("nav", nav ?: JsonNull)
                }
            ),
        )
    }

    /** The channel's own playlists, and any other that has a video of it, such as custom ones. */
    private suspend fun writePlaylists(
        id: String,
        folder: ExportFolder,
        list: Listed,
        customPlaylists: List<JsonObject>,
    ) {
        val playlists = LinkedHashMap<String, JsonObject>()
        fun add(playlist: JsonObject) {
            playlist.text("playlist_id")?.let { playlists.putIfAbsent(it, playlist) }
        }
        pages("api/playlist/", "channel" to id).forEach(::add)
        customPlaylists
            .filter { playlist ->
                playlist.array("playlist_entries").any {
                    it.jsonObjectOrNull?.text("youtube_id") in list.ids
                }
            }
            .forEach(::add)
        for (playlistId in list.playlists - playlists.keys) {
            try {
                ask("api/playlist/$playlistId/").jsonObjectOrNull?.let(::add)
            } catch (e: TaHttpException) {
                // Deleted, with the video still saying it's in it
                if (e.code != NOT_FOUND) throw e
            }
        }
        val pictures = folder.folder(PLAYLISTS)
        val written = playlists.map { (playlistId, playlist) ->
            val title = playlist.text("playlist_name").orEmpty()
            val url = playlist.text("playlist_thumbnail")
            val file = picture(id, null, title, pictures, "$PLAYLISTS/", playlistId, url)
            playlist.exporting { put("thumbnail", file) }
        }
        folder.writeText("playlists.json", pretty(JsonArray(written)))
    }

    private suspend fun writeQueue(id: String, folder: ExportFolder) {
        val waiting =
            try {
                pages("api/download/", "channel" to id)
                    // A version that can't pick a channel gives every channel's
                    .filter { it.text("channel_id") == id }
            } catch (e: TaHttpException) {
                // Only admins may see the queue
                gap(id, null, "", "download queue", e.message.orEmpty())
                return
            }
        val pictures = folder.folder(QUEUE)
        val written = waiting.map { video ->
            val videoId = video.text("youtube_id").orEmpty()
            val file =
                video.text("vid_thumb_url")?.let {
                    picture(
                        id,
                        null,
                        video.text("title").orEmpty(),
                        pictures,
                        "$QUEUE/",
                        videoId,
                        it,
                    )
                }
            video.exporting { put("thumbnail", file) }
        }
        folder.writeText("queue.json", pretty(JsonArray(written)))
    }

    // A video

    /** Writes one video's folder, its details last, and gives those. */
    private suspend fun exportVideo(
        channelId: String,
        videos: ExportFolder,
        video: JsonObject,
    ): JsonObject {
        val id = video.text("youtube_id").orEmpty()
        val title = video.text("title").orEmpty()
        val folder = videos.folder(id)
        val path = "$VIDEOS/$id/"
        val saved =
            folder.read(DETAILS)?.use {
                try {
                    json.parseToJsonElement(it.readBytes().decodeToString()).jsonObjectOrNull
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        val savedExport = saved?.get("export").jsonObjectOrNull
        val sameFile = saved != null && saved["media_size"] == video["media_size"]
        val sameDetails =
            sameFile &&
                saved["vid_last_refresh"] == video["vid_last_refresh"] &&
                saved["subtitles"] == video["subtitles"]

        val mediaName = "video." + extension(video.text("media_url"), "mp4")
        val savedBytes = savedExport?.long("media_bytes")
        val have = folder.size(mediaName)
        val mediaBytes =
            when {
                // Downloaded before, and the server's is still the same
                have != null && sameFile && have == savedBytes -> have
                // Downloaded, but stopped before its details were written
                have != null && saved == null && have == video.long("media_size") -> have
                else ->
                    optional(channelId, id, title, "video") {
                        download(video.text("media_url"), folder, mediaName, "$channelId/$id") {
                            done ->
                            report(progress.copy(bytesDone = progress.bytesDone + done))
                        }
                    }
            }
        // What was missing last time is asked for again
        val savedWhole =
            savedExport?.get("thumbnail").textOrNull != null &&
                savedExport.orEmpty().let(::JsonObject).array("subtitles").all {
                    it.jsonObjectOrNull?.text("file") != null
                }
        val export =
            if (sameDetails && savedWhole) {
                JsonObject(
                    savedExport!! +
                        mapOf(
                            "media" to
                                JsonPrimitive((path + mediaName).takeIf { mediaBytes != null }),
                            "media_bytes" to JsonPrimitive(mediaBytes),
                        )
                )
            } else {
                val thumbnail =
                    picture(
                        channelId,
                        id,
                        title,
                        folder,
                        path,
                        "thumb",
                        video.text("vid_thumb_url"),
                    )
                val subtitles = subtitles(channelId, id, title, folder, path, video)
                val similar = optional(channelId, id, title, "similar videos") { similar(id) }
                buildJsonObject {
                    put("media", (path + mediaName).takeIf { mediaBytes != null })
                    put("media_bytes", mediaBytes)
                    put("thumbnail", thumbnail)
                    put("subtitles", subtitles)
                    put("similar", similar ?: JsonArray(emptyList()))
                }
            }
        val written = JsonObject(video + ("export" to export))
        if (written != saved) folder.writeText(DETAILS, pretty(written))
        return written
    }

    private suspend fun subtitles(
        channelId: String,
        videoId: String,
        title: String,
        folder: ExportFolder,
        path: String,
        video: JsonObject,
    ): JsonArray {
        val names = HashSet<String>()
        return buildJsonArray {
            for (subtitle in video.array("subtitles").mapNotNull { it.jsonObjectOrNull }) {
                val lang = subtitle.text("lang").orEmpty()
                val from = subtitle.text("source").orEmpty()
                val url = subtitle.text("media_url")
                val plain = "subtitle.${safe(lang)}.${safe(from)}"
                // Numbered, should two be told apart by neither
                val name =
                    generateSequence(1) { it + 1 }
                        .map { if (it == 1) plain else "$plain.$it" }
                        .first(names::add) + "." + extension(url, "vtt")
                val bytes =
                    optional(channelId, videoId, title, "subtitles ($lang)") {
                        download(url, folder, name)
                    }
                add(
                    buildJsonObject {
                        put("lang", lang)
                        put("name", subtitle.text("name"))
                        put("source", from)
                        put("file", (path + name).takeIf { bytes != null })
                    }
                )
            }
        }
    }

    private suspend fun similar(videoId: String): JsonArray =
        JsonArray(
            (ask("api/video/$videoId/similar/") as? JsonArray).orEmpty().mapNotNull { item ->
                val video = item.jsonObjectOrNull ?: return@mapNotNull null
                val channel = video["channel"].jsonObjectOrNull
                buildJsonObject {
                    put("youtube_id", video.text("youtube_id"))
                    put("title", video.text("title"))
                    put("channel_id", channel?.text("channel_id"))
                    put("channel_name", channel?.text("channel_name"))
                    put("published", video.text("published"))
                    put(
                        "duration",
                        (video["player"].jsonObjectOrNull?.get("duration") as? JsonPrimitive)
                            ?.doubleOrNull,
                    )
                }
            }
        )

    // Files

    /** Downloads a picture as [name], and gives its path from the channel's folder. */
    private suspend fun picture(
        channelId: String,
        videoId: String?,
        title: String,
        folder: ExportFolder,
        path: String,
        name: String,
        url: String?,
    ): String? {
        if (url == null) return null
        val file = "${safe(name)}.${extension(url, "jpg")}"
        val bytes =
            optional(channelId, videoId, title, "picture ($name)") { download(url, folder, file) }
        return (path + file).takeIf { bytes != null }
    }

    /**
     * Downloads [url] to [name] in [folder], and gives its size. With a [key] a file that was cut
     * off in an earlier export goes on where it stopped.
     */
    private suspend fun download(
        url: String?,
        folder: ExportFolder,
        name: String,
        key: String? = null,
        onProgress: suspend (done: Long) -> Unit = {},
    ): Long {
        if (url.isNullOrBlank()) throw TaHttpException(NOT_FOUND)
        val part = name + PART_SUFFIX
        // What tells the server's file apart from another one: how it names it, and its size
        var known = key?.let(::readResume)
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val have = if (known != null) folder.size(part) ?: 0L else 0L
            val failure =
                try {
                    val size =
                        fetch(url, folder, part, have, known, onProgress) {
                            known = it
                            if (key != null) writeResume(key, it)
                        }
                    folder.rename(part, name)
                    if (key != null) resumeFile.delete()
                    return size
                } catch (e: ExportStorageException) {
                    if (e.problem == StorageProblem.TOO_LARGE) {
                        folder.delete(part)
                        resumeFile.delete()
                    }
                    throw e
                } catch (e: TaHttpException) {
                    if (!e.passing) throw e
                    e
                } catch (_: ChangedException) {
                    // Another file than the first bytes came from: from the start again
                    known = null
                    IOException("The file changed on the server")
                } catch (e: IOException) {
                    e
                }
            if (known != null && (folder.size(part) ?: 0L) > have) failures = 0 else failures++
            if (failures >= MOST_FAILURES) throw failure
            delay(retryDelayMs * maxOf(1, failures))
        }
    }

    private class ChangedException : IOException()

    /** The server's file: its size, and its ETag or date when the server gives one. */
    private class Known(val size: Long, val validator: String?)

    private suspend fun fetch(
        url: String,
        folder: ExportFolder,
        part: String,
        have: Long,
        known: Known?,
        onProgress: suspend (done: Long) -> Unit,
        onKnown: (Known?) -> Unit,
    ): Long {
        if (known != null && have == known.size) return have
        val headers = buildMap {
            if (have > 0) {
                put("Range", "bytes=$have-")
                known?.validator?.let { put("If-Range", it) }
            }
        }
        source.open(url, headers).use { response ->
            if (response.code == RANGE_NOT_SATISFIABLE) throw ChangedException()
            if (!response.isSuccessful) throw TaHttpException(response.code)
            val length = response.body.contentLength().takeIf { it >= 0 }
            val range =
                if (response.code == PARTIAL_CONTENT) {
                    CONTENT_RANGE.find(response.header("Content-Range").orEmpty())?.groupValues
                } else null
            val start = range?.get(1)?.toLongOrNull() ?: 0L
            val total = if (range != null) range[2].toLongOrNull() else length
            if (range != null && (start != have || total == null || total != known?.size)) {
                throw ChangedException()
            }
            if (range == null) {
                val validator =
                    response.header("ETag")?.takeIf { !it.startsWith("W/") }
                        ?: response.header("Last-Modified")
                onKnown(total?.let { Known(it, validator) })
            }
            folder.write(part, from = start).use { out ->
                val free = out.freeBytes
                if (total != null && free != null && total - start > free) {
                    throw ExportStorageException(StorageProblem.FULL)
                }
                var done = start
                val buffer = ByteArray(BUFFER_SIZE)
                response.body.byteStream().use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        onProgress(done)
                    }
                }
                if (total != null && done < total) throw IOException("The connection was cut off")
                out.sync()
                return done
            }
        }
    }

    // One file at a time is downloaded that's large enough to go on with
    private val resumeFile
        get() = File(workDir, "resume.json")

    private fun readResume(key: String): Known? =
        try {
            json
                .parseToJsonElement(resumeFile.readText())
                .jsonObjectOrNull
                ?.takeIf { it.text("destination") == destination && it.text("key") == key }
                ?.let { saved -> saved.long("size")?.let { Known(it, saved.text("validator")) } }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun writeResume(key: String, known: Known?) {
        if (known == null) {
            resumeFile.delete()
            return
        }
        val saved = buildJsonObject {
            put("destination", destination)
            put("key", key)
            put("size", known.size)
            put("validator", known.validator)
        }
        resumeFile.writeText(saved.toString())
    }

    // What goes wrong

    /** An answer of the API, asked for again when it doesn't come. */
    private suspend fun ask(path: String, vararg query: Pair<String, String>): JsonElement {
        var failures = 0
        while (true) {
            try {
                return source.json(path, *query)
            } catch (e: IOException) {
                if (e is TaHttpException && !e.passing) throw e
                if (++failures >= MOST_FAILURES) throw e
                delay(retryDelayMs * failures)
            }
        }
    }

    /**
     * What [block] gives, or null with a gap noted when TubeArchivist can't give it. Passed on when
     * nothing else would work either: the token isn't taken, the server is gone, or the storage.
     */
    private suspend fun <T> optional(
        channelId: String,
        videoId: String?,
        title: String,
        what: String,
        block: suspend () -> T,
    ): T? =
        try {
            block()
        } catch (e: ExportStorageException) {
            if (e.problem != StorageProblem.TOO_LARGE) throw e
            gap(channelId, videoId, title, what, "Too large for this storage (FAT32 takes 4 GB)")
            null
        } catch (e: TaHttpException) {
            if (e.refused) throw e
            if (e.passing) checkServer(e)
            gap(
                channelId,
                videoId,
                title,
                what,
                if (e.code == NOT_FOUND) "Not on the server" else e.message.orEmpty(),
            )
            null
        } catch (e: IOException) {
            checkServer(e)
            gap(channelId, videoId, title, what, e.message ?: e.javaClass.simpleName)
            null
        }

    /** Tells one file that can't be had from a server that can't be reached. */
    private suspend fun checkServer(failure: IOException) {
        try {
            source.json(PING)
        } catch (_: IOException) {
            throw ServerUnreachableException(failure)
        }
    }

    private fun gap(
        channelId: String,
        videoId: String?,
        title: String,
        what: String,
        reason: String,
    ) {
        gaps += ExportGap(channelId, videoId, title, what, reason)
    }

    // The index

    /** Writes the channel's entry in index.json, leaving the other channels' as they are. */
    private fun writeIndex(
        version: String?,
        id: String,
        name: String,
        exported: Boolean,
        videos: Int,
        bytes: Long,
        problems: List<ExportGap>,
    ) {
        val saved =
            root.read(INDEX)?.use {
                try {
                    json.parseToJsonElement(it.readBytes().decodeToString()).jsonObjectOrNull
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        val channels = saved?.array("channels").orEmpty().mapNotNull { it.jsonObjectOrNull }
        val before = channels.firstOrNull { it.text("channel_id") == id }
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        val entry = buildJsonObject {
            put("channel_id", id)
            put("channel_name", name)
            put("path", "$CHANNELS/$id")
            if (exported) {
                put("exported", now)
                put("complete", problems.isEmpty())
                put("videos", videos)
                put("bytes", bytes)
            } else {
                put("exported", before?.get("exported") ?: JsonNull)
                put("complete", false)
                put("videos", before?.get("videos") ?: JsonPrimitive(0))
                put("bytes", before?.get("bytes") ?: JsonPrimitive(0))
            }
            put(
                "problems",
                buildJsonArray {
                    problems.forEach { problem ->
                        add(
                            buildJsonObject {
                                put("youtube_id", problem.videoId)
                                put("title", problem.title)
                                put("what", problem.what)
                                put("reason", problem.reason)
                            }
                        )
                    }
                },
            )
        }
        val all =
            if (before != null) channels.map { if (it === before) entry else it }
            else channels + entry
        val index = buildJsonObject {
            put("format", EXPORT_FORMAT)
            put("version", EXPORT_VERSION)
            put("ta_version", version)
            put("updated", now)
            put("channels", JsonArray(all))
        }
        root.writeText(INDEX, pretty(index))
    }

    // JSON

    private fun pretty(element: JsonElement): String =
        pretty.encodeToString(JsonElement.serializer(), element) + "\n"

    private fun JsonObject.exporting(build: JsonObjectBuilder.() -> Unit) =
        JsonObject(this + ("export" to buildJsonObject(build)))

    private fun BufferedWriter.writeLine(element: JsonElement) {
        write(element.toString())
        write("\n")
    }

    private companion object {
        const val PING = "api/ping/"
        const val INDEX = "index.json"
        const val DETAILS = "video.json"
        const val CHANNELS = "channels"
        const val VIDEOS = "videos"
        const val PLAYLISTS = "playlists"
        const val QUEUE = "queue"
        const val NO_MEDIA = ".nomedia"

        val VIDEO_TYPES = listOf("videos", "streams", "shorts")

        /** The most results TubeArchivist gives for one question, over all its pages. */
        const val MOST_HITS = 10_000L

        const val PARTIAL_CONTENT = 206
        const val NOT_FOUND = 404
        const val RANGE_NOT_SATISFIABLE = 416
        const val MOST_FAILURES = 4
        const val BUFFER_SIZE = 256 * 1024
        val CONTENT_RANGE = Regex("""bytes\s+(\d+)-\d+/(\d+|\*)""")

        private val JsonElement?.jsonObjectOrNull: JsonObject?
            get() = this as? JsonObject

        private val JsonElement?.textOrNull: String?
            get() = (this as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.text(key: String): String? = this[key].textOrNull

        private fun JsonObject.long(key: String): Long? =
            (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

        private fun JsonObject.array(key: String): List<JsonElement> =
            (this[key] as? JsonArray).orEmpty()

        /** The ending of the file at [url], or [other] when it has none. */
        private fun extension(url: String?, other: String): String =
            url?.substringBefore('?')
                ?.substringAfterLast('/')
                ?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
                ?.substringAfterLast('.', "")
                ?.takeIf { it.length in 1..5 && it.all { char -> char.isLetterOrDigit() } }
                ?.lowercase() ?: other

        /** [name] with only what every file system takes in a name. */
        private fun safe(name: String): String =
            name.map { if (it.isLetterOrDigit() || it in "-_") it else '_' }.joinToString("")
    }
}
