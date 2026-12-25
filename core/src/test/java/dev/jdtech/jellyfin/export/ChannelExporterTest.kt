package dev.jdtech.jellyfin.export

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer

class ChannelExporterTest {
    private lateinit var server: MockWebServer
    private lateinit var ta: FakeTubeArchivist
    private lateinit var out: File
    private lateinit var work: File
    private var tooLargeFrom = Long.MAX_VALUE

    @BeforeTest
    fun start() {
        server = MockWebServer()
        ta = FakeTubeArchivist()
        server.dispatcher = ta
        server.start()
        out = Files.createTempDirectory("export").toFile()
        work = Files.createTempDirectory("work").toFile()
    }

    @AfterTest
    fun stop() {
        server.close()
        out.deleteRecursively()
        work.deleteRecursively()
    }

    private fun export(vararg channels: String = arrayOf(CHANNEL)): ExportReport = runBlocking {
        ChannelExporter(
                source = TaExportSource(OkHttpClient(), server.url("/").toString(), "Token secret"),
                root = FileFolder(out),
                workDir = work,
                destination = "test",
                retryDelayMs = 1L,
                report = {},
            )
            .export(channels.toList())
    }

    private fun json(path: String) = Json.parseToJsonElement(File(out, path).readText())

    private val index
        get() = json("index.json").jsonObject["channels"]!!.jsonArray.single().jsonObject

    private fun file(path: String) = File(out, "channels/$CHANNEL/$path")

    @Test
    fun everythingOfAChannelIsWritten() {
        val report = export()

        assertEquals(emptyList(), report.gaps)
        assertEquals(5, report.videos)
        assertEquals("true", index["complete"].toString())
        assertEquals(5, index["videos"]!!.jsonPrimitive.int)

        val channel = json("channels/$CHANNEL/channel.json").jsonObject
        assertEquals("A channel", channel["channel_name"]!!.jsonPrimitive.contentOrNull)
        val art = channel["export"]!!.jsonObject
        assertEquals("banner.jpg", art["banner"]!!.jsonPrimitive.contentOrNull)
        assertEquals(null, art["tvart"]!!.jsonPrimitive.contentOrNull)
        assertTrue(file("banner.jpg").length() > 0)

        val videos = json("channels/$CHANNEL/videos.json").jsonArray.map { it.jsonObject }
        assertEquals(
            ta.videos.keys.toList(),
            videos.map { it["youtube_id"]!!.jsonPrimitive.content },
        )
        val first = videos.first()
        // Every field as TubeArchivist gave it
        assertEquals("2020-01-01", first["published"]!!.jsonPrimitive.content)
        assertEquals("1000", first["stats"]!!.jsonObject["view_count"].toString())
        assertFalse("channel" in first)
        for (video in videos) {
            val id = video["youtube_id"]!!.jsonPrimitive.content
            val export = video["export"]!!.jsonObject
            assertEquals("videos/$id/video.mp4", export["media"]!!.jsonPrimitive.content)
            assertTrue(
                ta.videos.getValue(id).contentEquals(file("videos/$id/video.mp4").readBytes())
            )
            assertTrue(file(export["thumbnail"]!!.jsonPrimitive.content).length() > 0)
            val subtitle = export["subtitles"]!!.jsonArray.single().jsonObject
            assertEquals(
                "videos/$id/subtitle.en.user.vtt",
                subtitle["file"]!!.jsonPrimitive.content,
            )
            assertTrue(file(subtitle["file"]!!.jsonPrimitive.content).exists())
        }
        val details = json("channels/$CHANNEL/videos/${videos[0].id()}/video.json").jsonObject
        assertTrue("channel" in details)
        assertEquals(1, details["export"]!!.jsonObject["similar"]!!.jsonArray.size)

        // The channel's own playlist, a custom one with a video of it, and one a video names
        val playlists = json("channels/$CHANNEL/playlists.json").jsonArray.map { it.jsonObject }
        assertEquals(
            setOf("PLown", "custom1", "PLother"),
            playlists.map { it["playlist_id"]!!.jsonPrimitive.content }.toSet(),
        )
        assertEquals(1, json("channels/$CHANNEL/queue.json").jsonArray.size)
        assertTrue(File(out, "README.txt").readText().contains("youtube_id"))
        assertTrue(out.walk().none { it.name.endsWith(PART_SUFFIX) })
        assertTrue(ta.requests.none { "comment" in it.url.encodedPath })
        assertTrue(ta.requests.all { it.headers["Authorization"] == "Token secret" })
    }

    @Test
    fun exportingAgainDownloadsOnlyWhatChanged() {
        export()
        ta.requests.clear()
        ta.put("video000002", size = 4_321)
        export()

        assertEquals(
            listOf("/media/stream/$CHANNEL/video000002.mp4"),
            ta.requests.map { it.url.encodedPath }.filter { "/stream/" in it },
        )
        assertEquals(4_321, file("videos/video000002/video.mp4").length())
        assertEquals("true", index["complete"].toString())
    }

    @Test
    fun aFileThatIsCutOffGoesOnWhereItStopped() {
        ta.cutOnce += "video000003"
        val report = export()

        assertEquals(emptyList(), report.gaps)
        val asked =
            ta.requests.filter {
                "/stream/" in it.url.encodedPath && "video000003" in it.url.encodedPath
            }
        assertEquals(2, asked.size)
        assertTrue(asked[1].headers["Range"].orEmpty().startsWith("bytes="))
        assertTrue(
            ta.videos
                .getValue("video000003")
                .contentEquals(file("videos/video000003/video.mp4").readBytes())
        )
    }

    @Test
    fun aVideoThatIsMissingLeavesAGap() {
        ta.missing += "video000001"
        val report = export()

        assertEquals(listOf("video000001"), report.gaps.map { it.videoId })
        assertEquals(4, report.videos)
        assertFalse(index["complete"]!!.jsonPrimitive.boolean)
        assertEquals(1, index["problems"]!!.jsonArray.size)
        val details = json("channels/$CHANNEL/videos/video000001/video.json").jsonObject
        assertEquals(null, details["export"]!!.jsonObject["media"]!!.jsonPrimitive.contentOrNull)

        // And is there once the server has it
        ta.missing.clear()
        assertEquals(emptyList(), export().gaps)
        assertTrue(index["complete"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun aFileTooLargeForTheStorageLeavesAGap() {
        ta.put("video000004", size = 700_000)
        tooLargeFrom = 500_000
        val report = export()

        assertEquals(listOf("video000004"), report.gaps.map { it.videoId })
        assertFalse(file("videos/video000004/video.mp4.part").exists())
    }

    @Test
    fun aServerThatIsGoneIsToldApartAndTheExportGoesOnLater() {
        ta.downFrom = "video000002"
        assertFailsWith<ServerUnreachableException> { export() }
        assertFalse(index["complete"]!!.jsonPrimitive.boolean)

        ta.downFrom = null
        ta.down = false
        ta.requests.clear()
        assertEquals(emptyList(), export().gaps)
        assertTrue(
            ta.requests.none { it.url.encodedPath.endsWith("stream/$CHANNEL/video000000.mp4") }
        )
        assertTrue(index["complete"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun aRefusedTokenEndsTheExport() {
        ta.refuse = true
        assertTrue(assertFailsWith<TaHttpException> { export() }.refused)
    }

    @Test
    fun otherChannelsStayInTheIndex() {
        export()
        val saved = File(out, "index.json")
        saved.writeText(saved.readText().replace(CHANNEL, "UCanother"))
        export()
        assertEquals(2, json("index.json").jsonObject["channels"]!!.jsonArray.size)
    }

    private fun JsonObject.id() = this["youtube_id"]!!.jsonPrimitive.content

    /** Answers as TubeArchivist does, two to a page. */
    private class FakeTubeArchivist : Dispatcher() {
        val videos = LinkedHashMap<String, ByteArray>()
        val requests: MutableList<RecordedRequest> =
            java.util.Collections.synchronizedList(mutableListOf())
        val missing = HashSet<String>()
        val cutOnce = HashSet<String>()
        var refuse = false
        var downFrom: String? = null
        var down = false

        init {
            repeat(5) { put("video00000$it", 300_000 + it) }
        }

        fun put(id: String, size: Int) {
            videos[id] = ByteArray(size) { (it * 31 + size).toByte() }
        }

        private fun channel() = buildJsonObject {
            put("channel_id", CHANNEL)
            put("channel_name", "A channel")
            put("channel_banner_url", "/media/thumb/channel/$CHANNEL/banner.jpg")
            put("channel_thumb_url", "/media/thumb/channel/$CHANNEL/thumb.jpg")
            put("channel_tvart_url", null as String?)
        }

        private fun video(id: String) = buildJsonObject {
            put("youtube_id", id)
            put("title", "Title of $id")
            put("published", "202${id.last()}-01-01")
            put("media_size", videos.getValue(id).size)
            put("media_url", "/media/stream/$CHANNEL/$id.mp4")
            put("vid_thumb_url", "/media/thumb/video/$id.jpg")
            put("vid_last_refresh", "2026-12-01")
            put("channel", channel())
            put("stats", buildJsonObject { put("view_count", 1000) })
            put("playlist", buildJsonArray { add(JsonPrimitive("PLother")) })
            put(
                "subtitles",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("lang", "en")
                            put("source", "user")
                            put("name", "English")
                            put("media_url", "/media/subtitle/$CHANNEL/$id.en.vtt")
                        }
                    )
                },
            )
        }

        private fun playlist(id: String, entry: String) = buildJsonObject {
            put("playlist_id", id)
            put("playlist_name", id)
            put("playlist_thumbnail", "/media/thumb/playlist/$id.jpg")
            put(
                "playlist_entries",
                buildJsonArray { add(buildJsonObject { put("youtube_id", entry) }) },
            )
        }

        private fun page(items: List<JsonObject>, request: RecordedRequest): MockResponse {
            val page = request.url.queryParameter("page")?.toInt() ?: 1
            val last = (items.size + 1) / 2
            return answer(
                buildJsonObject {
                    put(
                        "data",
                        buildJsonArray { items.drop((page - 1) * 2).take(2).forEach { add(it) } },
                    )
                    put(
                        "paginate",
                        buildJsonObject {
                            put("current_page", page)
                            // False on the last page, as the server has it
                            if (page < last) put("last_page", last) else put("last_page", false)
                            put("max_hits", false)
                            put("total_hits", items.size)
                        },
                    )
                }
                    .toString()
            )
        }

        private fun answer(body: String) = MockResponse(body = body)

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath
            requests += request
            if (downFrom?.let { it in path && "/stream/" in path } == true) down = true
            if (down) return MockResponse(code = 502)
            if (refuse) return MockResponse(code = 403)
            val id = path.substringAfterLast('/').substringBefore('.')
            return when {
                path == "/api/ping/" -> answer("""{"response":"pong","version":"v0.6.1"}""")
                path == "/api/channel/$CHANNEL/" -> answer(channel().toString())
                path == "/api/channel/$CHANNEL/aggs/" -> answer("""{"total_items":{"value":5}}""")
                path == "/api/channel/$CHANNEL/nav/" -> answer("""{"has_videos":true}""")
                path == "/api/video/" -> page(videos.keys.map { video(it) }, request)
                path.endsWith("/similar/") ->
                    answer("[" + video(videos.keys.first()).toString() + "]")
                path == "/api/playlist/" ->
                    page(
                        if (request.url.queryParameter("type") == "custom") {
                            listOf(
                                playlist("custom1", "video000001"),
                                playlist("custom2", "elsewhere00"),
                            )
                        } else listOf(playlist("PLown", "video000000")),
                        request,
                    )
                path.startsWith("/api/playlist/") ->
                    answer(playlist("PLother", "video000000").toString())
                path == "/api/download/" ->
                    page(
                        listOf(
                            buildJsonObject {
                                put("youtube_id", "waiting0001")
                                put("channel_id", CHANNEL)
                                put("status", "pending")
                            }
                        ),
                        request,
                    )
                path.startsWith("/media/stream/") -> media(id, request)
                path.startsWith("/media/") -> answer("a picture or subtitles")
                else -> MockResponse(code = 404)
            }
        }

        private fun media(id: String, request: RecordedRequest): MockResponse {
            if (id in missing) return MockResponse(code = 404)
            val bytes = videos.getValue(id)
            val from =
                request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            val response =
                MockResponse.Builder()
                    .code(if (from > 0) 206 else 200)
                    .body(Buffer().write(bytes, from, bytes.size - from))
            if (from > 0) {
                response.addHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
            }
            if (cutOnce.remove(id)) {
                response.onResponseBody(SocketEffect.CloseSocket())
            }
            return response.build()
        }
    }

    private inner class FileFolder(private val dir: File) : ExportFolder {
        private fun at(name: String) = File(dir, name)

        override fun size(name: String): Long? = at(name).takeIf { it.isFile }?.length()

        override fun folder(name: String): ExportFolder = FileFolder(at(name).also { it.mkdirs() })

        override fun read(name: String): InputStream? = at(name).takeIf { it.isFile }?.inputStream()

        override fun write(name: String, from: Long): ExportOutput {
            val file = FileOutputStream(at(name), from > 0)
            var size = from
            return object : ExportOutput() {
                override val freeBytes = 1_000_000_000L

                override fun sync() = file.fd.sync()

                override fun write(b: Int) = write(byteArrayOf(b.toByte()))

                override fun write(b: ByteArray, off: Int, len: Int) {
                    size += len
                    if (size > tooLargeFrom) throw ExportStorageException(StorageProblem.TOO_LARGE)
                    file.write(b, off, len)
                }

                override fun close() = file.close()
            }
        }

        override fun rename(from: String, to: String) {
            at(to).delete()
            check(at(from).renameTo(at(to)))
        }

        override fun delete(name: String) {
            at(name).delete()
        }
    }

    private companion object {
        const val CHANNEL = "UCaaaaaaaaaaaaaaaaaaaaaa"
    }
}
