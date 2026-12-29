package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.streams.ServerStreams
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * Parts of TubeArchivist videos marked by hand to be skipped, beside SponsorBlock's own, which
 * TubeArchivist can't take. The media coordinator keeps them (`segments`), for every device. The
 * phone keeps those of its downloads too, and what was changed here until the coordinator knows.
 */
class TaMarkedSegments(
    context: Context,
    private val coordinatorApi: CoordinatorApi,
    private val taOfflineStore: TaOfflineStore,
    streams: ServerStreams,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()

    private val kept = MutableStateFlow(load())

    // The videos that play now, whose segments stay kept meanwhile
    private val watched = ConcurrentHashMap.newKeySet<String>()

    private val _canMark = MutableStateFlow(prefs.getBoolean(KEY_CAN_MARK, false))

    /** Whether there's a coordinator that keeps them, as far as is known without a connection. */
    val canMark: StateFlow<Boolean> = _canMark.asStateFlow()

    /** The videos whose segments changed, on this device or another. */
    private val changedVideos: Flow<String> =
        streams.coordinator.mapNotNull {
            (it as? CoordinatorUpdate.Event)?.event?.segmentsChange?.youtubeId
        }

    // Whether the downloads' were read since the app started
    private var synced = false

    /** The segments marked in [videoId], by where they start, and again as that changes. */
    fun of(videoId: String): Flow<List<CoordinatorSegment>> = channelFlow {
        watched += videoId
        try {
            launch { kept.map { it.of(videoId) }.distinctUntilChanged().collect { send(it) } }
            read(videoId)
            awaitCancellation()
        } finally {
            watched -= videoId
        }
    }

    /**
     * Keeps up with what's marked on other devices, for as long as this runs: while the app is
     * open, as the coordinator's stream isn't held for this alone. What happened meanwhile comes
     * once it is again.
     */
    suspend fun follow(): Unit = coroutineScope {
        launch { if (!synced || kept.value.changes.isNotEmpty()) sync() }
        changedVideos.collect { videoId ->
            if (videoId in watched || taOfflineStore.savedVideo(videoId) != null) read(videoId)
        }
    }

    /** Marks [segment] in [videoId], or changes the one with its ID: here at once. */
    fun save(videoId: String, segment: CoordinatorSegment) =
        change(KeptSegments.Change(videoId, segment.id, segment))

    fun delete(videoId: String, segmentId: String) =
        change(KeptSegments.Change(videoId, segmentId, segment = null))

    private fun change(change: KeptSegments.Change) {
        update { it.changed(change) }
        scope.launch { asked("send a segment", ::sendChanges) }
    }

    /** Sends what was changed without a connection, and reads the segments of every download. */
    private suspend fun sync() =
        asked("read the segments of the downloads") {
            sendChanges()
            val downloads = taOfflineStore.savedVideoIds()
            val found =
                if (downloads.isEmpty()) emptyMap() else coordinatorApi.getSegments(downloads)
            update { it.read(downloads, found).only(downloads + watched) }
            synced = true
        }

    private suspend fun read(videoId: String) =
        asked("read the segments of $videoId") {
            sendChanges()
            val found = coordinatorApi.getSegments(videoId)
            update { it.read(listOf(videoId), mapOf(videoId to found)) }
        }

    private suspend fun sendChanges() = sending.withLock {
        for (change in kept.value.changes) {
            try {
                val segment = change.segment
                if (segment == null) coordinatorApi.deleteSegment(change.videoId, change.id)
                else coordinatorApi.saveSegment(change.videoId, segment)
            } catch (e: CoordinatorApiException) {
                // One it won't ever take isn't in the way of the others
                if (e.code !in REFUSED) throw e
                Timber.w(e, "The coordinator doesn't take a segment")
                update { it.dropped(change) }
                continue
            }
            update { it.sent(change) }
        }
    }

    /** Does [ask] when there's a coordinator that keeps segments. What's kept stays otherwise. */
    private suspend fun asked(what: String, ask: suspend () -> Unit) =
        withContext(Dispatchers.IO) {
            try {
                val features = if (coordinatorApi.isConfigured) coordinatorApi.features() else null
                // None at all is one that can't be reached, which says nothing
                if (features?.isEmpty() == true) return@withContext
                val can = features != null && CoordinatorFeature.SEGMENTS in features
                if (can != _canMark.value) {
                    _canMark.value = can
                    prefs.edit().putBoolean(KEY_CAN_MARK, can).apply()
                }
                if (can) ask()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not $what")
            }
        }

    private fun update(change: (KeptSegments) -> KeptSegments) {
        synchronized(this) {
            val now = change(kept.value)
            if (now == kept.value) return
            kept.value = now
            prefs
                .edit()
                .putString(KEY_KEPT, json.encodeToString(KeptSegments.serializer(), now))
                .apply()
        }
    }

    private fun load(): KeptSegments =
        try {
            prefs.getString(KEY_KEPT, null)?.let {
                json.decodeFromString(KeptSegments.serializer(), it)
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not read the kept segments")
            null
        } ?: KeptSegments()

    private companion object {
        const val PREFS_NAME = "ta_marked_segments"
        const val KEY_KEPT = "kept"
        const val KEY_CAN_MARK = "can_mark"
        // Not as it should be, too many, or an ID it can't be under
        val REFUSED = setOf(400, 404, 409, 413, 422)
    }
}

/**
 * The segments of [videos] as the coordinator had them, and the [changes] made on this phone that
 * it doesn't know of yet, the first one first.
 */
@Serializable
internal data class KeptSegments(
    val videos: Map<String, List<CoordinatorSegment>> = emptyMap(),
    val changes: List<Change> = emptyList(),
) {
    /** The segment [id] of [videoId] as it is now, or null for one that was taken away. */
    @Serializable
    data class Change(val videoId: String, val id: String, val segment: CoordinatorSegment?)

    /** Those of [videoId], with what was changed here, by where they start. */
    fun of(videoId: String): List<CoordinatorSegment> {
        val here = changes.filter { it.videoId == videoId }
        val ids = here.map { it.id }.toSet()
        return (videos[videoId].orEmpty().filter { it.id !in ids } +
                here.mapNotNull { it.segment })
            .sortedBy { it.start }
    }

    /** One change for a segment is enough: the last. */
    fun changed(change: Change): KeptSegments =
        copy(changes = changes.filterNot { it.isOf(change) } + change)

    /** The coordinator has [change] now, unless the segment changed again meanwhile. */
    fun sent(change: Change): KeptSegments {
        val others = videos[change.videoId].orEmpty().filter { it.id != change.id }
        return dropped(change).with(change.videoId, others + listOfNotNull(change.segment))
    }

    fun dropped(change: Change): KeptSegments = copy(changes = changes - change)

    /** What the coordinator has of [videoIds]: [found], and none of the others. */
    fun read(
        videoIds: Collection<String>,
        found: Map<String, List<CoordinatorSegment>>,
    ): KeptSegments = videoIds.fold(this) { kept, id -> kept.with(id, found[id].orEmpty()) }

    /** Without the videos that aren't among [videoIds]. */
    fun only(videoIds: Collection<String>): KeptSegments =
        copy(videos = videos.filterKeys(videoIds.toSet()::contains))

    private fun with(videoId: String, segments: List<CoordinatorSegment>): KeptSegments =
        copy(
            videos =
                if (segments.isEmpty()) videos - videoId
                else videos + (videoId to segments.sortedBy { it.start })
        )

    private fun Change.isOf(other: Change) = videoId == other.videoId && id == other.id
}
