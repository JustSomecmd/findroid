package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorProgress
import dev.jdtech.jellyfin.jrwi.JRWI_DEVICE_NAME
import dev.jdtech.jellyfin.jrwi.JrwiAudio
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiProgressSaved
import dev.jdtech.jellyfin.jrwi.JrwiSync
import dev.jdtech.jellyfin.jrwi.JrwiVideo
import java.io.IOException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

class PlaceSyncTest {
    private val servers = PretendServers()
    private val places = PlaceSync(servers)

    private val itemId = UUID.fromString("7f0b7a52-6a0e-4c1c-9b4e-0d6f3a1c2b01")
    private val video = Playing(key = "v", itemId = itemId, videoId = "abc", episode = null)
    private val movie = Playing(key = "m", itemId = itemId, videoId = null, episode = null)
    // Its audio starts 10 seconds into its video
    private val item =
        JrwiItem(
            id = 5,
            video = JrwiVideo(postId = 51),
            audio = JrwiAudio(postId = 52, url = "/audio"),
            sync = JrwiSync(offset = -10.0, checked = true),
        )
    private val episode = Playing(key = "e", itemId = itemId, videoId = null, episode = item)
    private val audio = Playing("a", itemId = null, videoId = null, episode = item, audio = true)

    private fun playingAt(seconds: Int) = Place(seconds * 1_000L, LENGTH, standing = false)

    private fun pausedAt(seconds: Int) = Place(seconds * 1_000L, LENGTH, standing = true)

    private fun leftAt(seconds: Int) = pausedAt(seconds).copy(leaving = true)

    private fun started(playing: Playing) = places.start(playing.key, playing.itemId)

    /** What another player saved, told while this one stands still. */
    private suspend fun told(playing: Playing, vararg saves: Any): Int {
        var finished = 0
        return coroutineScope {
            val following =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    places.follow(current = { playing }, onFinished = { finished++ })
                }
            yield()
            saves.forEach {
                if (it is CoordinatorProgress) servers.coordinatorSaves.emit(it)
                else servers.archiveSaves.emit(it as JrwiProgressSaved)
            }
            yield()
            following.cancel()
            finished
        }
    }

    private fun other(seconds: Double, finished: Boolean = false) =
        CoordinatorProgress(
            youtubeId = "abc",
            position = seconds,
            finished = finished,
            player = "another",
        )

    // Who is told

    @Test
    fun `a TubeArchivist video goes to all that keep it`() = runBlocking {
        started(video)
        places.save(video, playingAt(30))
        assertEquals(
            setOf("coordinator 30.0", "tubearchivist abc 30.0", "jellyfin 30.0"),
            servers.told(),
        )
    }

    @Test
    fun `the coordinator writes to TubeArchivist itself`() = runBlocking {
        servers.coordinatorWrites = true
        started(video)
        places.save(video, playingAt(30))
        assertEquals(setOf("coordinator 30.0", "jellyfin 30.0"), servers.told())
    }

    @Test
    fun `an episode goes to the archive and not to the coordinator`() = runBlocking {
        started(episode)
        places.save(episode, playingAt(30))
        assertEquals(setOf("archive video 30.0", "jellyfin 30.0"), servers.told())
        started(audio)
        places.save(audio, playingAt(40))
        assertEquals(setOf("archive audio 40.0"), servers.told())
    }

    @Test
    fun `not before it's known what it is`() = runBlocking {
        val unknown = video.copy(videoId = null, known = false)
        started(unknown)
        places.save(unknown, playingAt(30))
        assertEquals(setOf("jellyfin 30.0"), servers.told())
    }

    @Test
    fun `kept for later when TubeArchivist is away`() = runBlocking {
        servers.away = true
        started(video)
        places.save(video, playingAt(30))
        assertEquals(setOf("later abc 30.0"), servers.told())
    }

    // The same place again

    @Test
    fun `standing still it's saved once`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30), toJellyfin = false)
        servers.told()
        places.save(video, pausedAt(30), toJellyfin = false)
        assertEquals(emptySet<String>(), servers.told())
        places.save(video, pausedAt(45), toJellyfin = false)
        assertEquals(setOf("coordinator 45.0", "tubearchivist abc 45.0"), servers.told())
    }

    @Test
    fun `again when it couldn't be saved`() = runBlocking {
        started(audio)
        servers.away = true
        places.save(audio, pausedAt(30))
        servers.away = false
        places.save(audio, pausedAt(30))
        assertEquals(setOf("archive audio 30.0"), servers.told())
    }

    @Test
    fun `its end is saved where it was paused already`() = runBlocking {
        started(audio)
        places.save(audio, pausedAt(600))
        servers.told()
        places.save(audio, leftAt(600).copy(finished = true))
        assertEquals(setOf("archive audio 600.0 finished"), servers.told())
        places.save(audio, leftAt(600))
        assertEquals(emptySet<String>(), servers.told())
    }

    // Another player's place

    @Test
    fun `an older place isn't saved over another player's`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        servers.told()
        told(video, other(200.0))
        places.save(video, pausedAt(31))
        assertEquals(emptySet<String>(), servers.told())
        // Left, only the play session ends, at the newer place
        places.save(video, leftAt(31))
        assertEquals(setOf("jellyfin 200.0 left"), servers.told())
    }

    @Test
    fun `one finished elsewhere ends at its end`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        servers.told()
        assertEquals(1, told(video, other(0.0, finished = true)))
        places.save(video, leftAt(30))
        assertEquals(setOf("jellyfin 600.0 left"), servers.told())
    }

    @Test
    fun `playing on, this player's place is the newest again`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        told(video, other(200.0))
        servers.told()
        places.playsOn()
        places.save(video, pausedAt(35))
        assertEquals(
            setOf("coordinator 35.0", "tubearchivist abc 35.0", "jellyfin 35.0"),
            servers.told(),
        )
    }

    @Test
    fun `its own saves, and those of something else, aren't another player's`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        servers.told()
        told(
            video,
            other(200.0).copy(player = places.playerId),
            other(200.0).copy(youtubeId = "def"),
        )
        places.save(video, pausedAt(40), toJellyfin = false)
        assertEquals(setOf("coordinator 40.0", "tubearchivist abc 40.0"), servers.told())
    }

    @Test
    fun `a mark by hand on this phone doesn't close what plays`() = runBlocking {
        started(audio)
        val marked = JrwiProgressSaved(itemId = 5, postId = 52, finished = true)
        assertEquals(0, told(audio, marked.copy(device = JRWI_DEVICE_NAME)))
        assertEquals(1, told(audio, marked.copy(device = "Another phone")))
    }

    @Test
    fun `the audio's place is the video's in the video's own time`() = runBlocking {
        started(episode)
        places.save(episode, pausedAt(30))
        servers.told()
        val saved = JrwiProgressSaved(itemId = 5, postId = 52, position = 200.0, player = "another")
        told(episode, saved)
        places.save(episode, leftAt(30))
        assertEquals(setOf("jellyfin 210.0 left"), servers.told())
    }

    // Coming back

    @Test
    fun `goes to where another player left it`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        servers.withCoordinator = other(200.0)
        assertEquals(Elsewhere(200_000, finished = false), places.lookElsewhere(video, 30_000))
    }

    @Test
    fun `stays when it's near, at the start, or its own`() = runBlocking {
        started(video)
        places.save(video, pausedAt(30))
        servers.withCoordinator = other(38.0)
        assertNull(places.lookElsewhere(video, 30_000))
        servers.withCoordinator = other(0.0)
        assertNull(places.lookElsewhere(video, 30_000))
        servers.withCoordinator = other(200.0).copy(player = places.playerId)
        assertNull(places.lookElsewhere(video, 30_000))
    }

    @Test
    fun `finished elsewhere counts once something was saved here`() = runBlocking {
        started(video)
        servers.withCoordinator = other(0.0, finished = true)
        // A finished video, just opened to be watched again
        assertNull(places.lookElsewhere(video, 0))
        places.save(video, pausedAt(30))
        assertEquals(true, places.lookElsewhere(video, 30_000)?.finished)
    }

    @Test
    fun `the archive decides for an episode`() = runBlocking {
        started(audio)
        places.save(audio, pausedAt(30))
        servers.withCoordinator = other(500.0)
        servers.inArchive = JrwiProgress(postId = 52, position = 200.0, player = "another")
        assertEquals(Elsewhere(200_000, finished = false), places.lookElsewhere(audio, 30_000))
    }

    @Test
    fun `without a coordinator TubeArchivist and Jellyfin are compared with`() = runBlocking {
        servers.hasCoordinator = false
        started(video)
        // Nothing saved from here yet, so there's nothing to compare with
        servers.inTubeArchivist = 200.0
        assertNull(places.lookElsewhere(video, 0))
        places.save(video, pausedAt(30))
        assertEquals(200_000L, places.lookElsewhere(video, 30_000)?.positionMs)
        started(movie)
        places.save(movie, pausedAt(30))
        servers.inJellyfin = 300.0
        assertEquals(300_000L, places.lookElsewhere(movie, 30_000)?.positionMs)
    }

    @Test
    fun `nothing when the servers don't answer`() = runBlocking {
        started(audio)
        places.save(audio, pausedAt(30))
        servers.away = true
        assertNull(places.lookElsewhere(audio, 30_000))
    }

    @Test
    fun `made anew it's another player`() {
        val before = places.playerId
        places.renew()
        assertNotEquals(before, places.playerId)
    }

    private companion object {
        const val LENGTH = 600_000L
    }
}

/** Notes what it's told, and answers as it's set to. */
private class PretendServers : PlaceServers {
    var hasCoordinator = true
    var coordinatorWrites = false
    /** None of them can be reached. */
    var away = false
    var withCoordinator: CoordinatorProgress? = null
    var inArchive: JrwiProgress? = null
    var inTubeArchivist: Double? = null
    var inJellyfin: Double? = null

    private val told = mutableSetOf<String>()

    /** What was saved since this was last asked. */
    fun told(): Set<String> = told.toSet().also { told.clear() }

    private fun tell(what: String) {
        if (away) throw IOException("away")
        told += what
    }

    override val coordinatorSaves = MutableSharedFlow<CoordinatorProgress>()
    override val archiveSaves = MutableSharedFlow<JrwiProgressSaved>()

    override suspend fun saveInArchive(
        item: JrwiItem,
        audio: Boolean,
        place: Place,
        player: String,
    ) =
        tell(
            "archive ${if (audio) "audio" else "video"} ${place.seconds}" +
                if (place.finished) " finished" else ""
        )

    override suspend fun inArchive(item: JrwiItem, audio: Boolean): JrwiProgress? =
        if (away) throw IOException("away") else inArchive

    override suspend fun saveWithCoordinator(
        playing: Playing,
        place: Place,
        player: String,
    ): Boolean {
        if (!hasCoordinator || away) return false
        tell("coordinator ${place.seconds}")
        return true
    }

    override suspend fun withCoordinator(playing: Playing): CoordinatorProgress? =
        withCoordinator.takeIf {
            hasCoordinator && !away
        }

    override suspend fun appWrites(): Boolean = !coordinatorWrites

    override val hasTubeArchivist = true

    override suspend fun saveInTubeArchivist(
        playing: Playing,
        videoId: String,
        place: Place,
        player: String,
    ) = tell("tubearchivist $videoId ${place.seconds}")

    override suspend fun inTubeArchivist(videoId: String): Double? = inTubeArchivist

    override fun sendLater(videoId: String, place: Place) {
        told += "later $videoId ${place.seconds}"
    }

    override suspend fun saveInJellyfin(
        playing: Playing,
        itemId: UUID,
        place: Place,
        positionMs: Long,
        player: String,
    ) = tell("jellyfin ${positionMs / 1000.0}" + if (place.leaving) " left" else "")

    override suspend fun inJellyfin(itemId: UUID): Double? = inJellyfin

    override fun watchedMarks(player: () -> String): WatchedMarks =
        object : WatchedMarks {
            override fun start(itemId: UUID, played: Boolean) = Unit

            override fun taVideo(itemId: UUID, videoId: String) = Unit

            override suspend fun beforeSave(itemId: UUID, positionMs: Long, durationMs: Long?) =
                Unit
        }
}
