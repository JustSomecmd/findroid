package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.film.presentation.tube.within
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiCheckRun
import dev.jdtech.jellyfin.jrwi.JrwiEvent
import dev.jdtech.jellyfin.jrwi.JrwiEventType
import dev.jdtech.jellyfin.jrwi.JrwiFeature
import dev.jdtech.jellyfin.jrwi.JrwiPodcast
import dev.jdtech.jellyfin.jrwi.JrwiProblem
import dev.jdtech.jellyfin.jrwi.JrwiStatus
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import dev.jdtech.jellyfin.streams.ServerStreams
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

data class JrwiServerState(
    val status: JrwiStatus? = null,
    val problems: List<JrwiProblem> = emptyList(),
    /** The archiver can stop a running check (0.9.7), so Stop shows while one runs. */
    val canStop: Boolean = false,
    /** What happened on the archiver lately, newest first; null until read. */
    val events: List<JrwiEvent>? = null,
    /** The archiver can re-read its saved pages for the app, as its admin page does. */
    val canReread: Boolean = false,
    /** The archiver tells the app about the podcast feed it reads. */
    val hasPodcast: Boolean = false,
    val podcast: JrwiPodcast? = null,
    /** The last finished check from the archive's stats, for what it saved. */
    val lastRun: JrwiCheckRun? = null,
    val error: String? = null,
)

/**
 * The archiver itself: what it's doing, a check now, and for the Downloads server side the posts it
 * couldn't save, what happened lately and the podcast feed.
 */
@HiltViewModel
class JrwiServerViewModel
@Inject
constructor(private val jrwiApi: JrwiApi, private val streams: ServerStreams) : ViewModel() {
    private val _state = MutableStateFlow(JrwiServerState())
    val state = _state.asStateFlow()

    private val _messages = Channel<JrwiMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun load() {
        viewModelScope.launch { refresh() }
    }

    // When the last check had finished as the details were read: the problems, the recent events
    // and the podcast feed, which the Downloads server side shows and which only change with a
    // check
    private var detailsRead = false
    private var detailsCheck: String? = null

    /**
     * Reads the status again, for a page that keeps it up to date. With [details], the posts it
     * couldn't fully save, the recent events and the podcast feed too: the first time, after a
     * check has finished since, or with [force]. False when the archiver couldn't be asked. With
     * [quick] it's given up on after a few seconds without an answer.
     */
    suspend fun refresh(
        force: Boolean = false,
        details: Boolean = false,
        quick: Boolean = false,
    ): Boolean {
        try {
            val status =
                if (quick) viewModelScope.within(QUICK_READ_MILLIS) { jrwiApi.getStatus() }
                else jrwiApi.getStatus()
            val finished = status.lastCheckFinished
            val canStop = jrwiApi.has(JrwiFeature.STOP) == true
            val canReread = jrwiApi.has(JrwiFeature.REPARSE) == true
            val hasPodcast = jrwiApi.has(JrwiFeature.PODCAST) == true
            _state.update {
                it.copy(
                    status = status,
                    canStop = canStop,
                    canReread = canReread,
                    hasPodcast = hasPodcast,
                    error = null,
                )
            }
            if (details && (force || !detailsRead || finished != detailsCheck)) {
                detailsRead = true
                detailsCheck = finished
                loadDetails(hasPodcast)
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.errorText()) }
            return false
        }
    }

    /**
     * Follows the archiver's stream while the page shows (v0.34): its status as a check or the
     * background moves, and with [details] the events that change the problems and what happened
     * lately, rather than asking every few seconds. Returns without it (an archiver with no
     * stream), or once it has been lost for a minute, for the page to ask as before. The page reads
     * the archiver itself as it opens: a stream that something else holds already only tells of
     * what changes from then on.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun followStream(details: Boolean) {
        if (jrwiApi.has(JrwiFeature.STREAM) != true) return
        coroutineScope {
            val following = launch { streams.archiver.collect { follow(it, details) } }
            val held =
                withTimeoutOrNull(STREAM_START_WAIT_MILLIS) { streams.archiverLive.first { it } }
            if (held != null) {
                // Until it's been lost a while
                streams.archiverLive
                    .mapLatest { live ->
                        if (!live) delay(STREAM_LOST_MILLIS)
                        !live
                    }
                    .first { it }
            }
            following.cancel()
        }
    }

    private suspend fun follow(update: JrwiUpdate, details: Boolean) {
        when (update) {
            // Connected (again): what was missed is read
            is JrwiUpdate.Ready -> refresh(details = details)
            is JrwiUpdate.Status -> {
                _state.update { it.copy(status = update.status, error = null) }
                // A check finished: the details follow it
                if (details && update.status.lastCheckFinished != detailsCheck) {
                    refresh(details = true)
                }
            }
            is JrwiUpdate.Event ->
                if (details && update.event.type in DETAIL_EVENTS) {
                    refresh(force = true, details = true)
                }
            else -> Unit
        }
    }

    /** Starts a check for new posts, or of the whole feed with [full]. */
    fun check(full: Boolean = false) {
        viewModelScope.launch {
            try {
                val started = jrwiApi.startCheck(full)
                _messages.send(
                    if (started) JrwiNotice.CHECK_STARTED else JrwiNotice.CHECK_RUNNING
                )
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asJrwiMessage())
            }
        }
    }

    /**
     * The posts the archiver couldn't fully save, the events of the last week, newest first, the
     * podcast feed when the archiver has it, and the last finished check, all asked at once.
     */
    private suspend fun loadDetails(hasPodcast: Boolean) = coroutineScope {
        val since =
            OffsetDateTime.now(ZoneOffset.UTC)
                .minusDays(EVENT_DAYS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val problemsRead = async { orNull("problems") { jrwiApi.getProblems() } }
        val eventsRead = async {
            orNull("events") {
                jrwiApi.getEvents(since = since).sortedByDescending { it.at }.take(MAX_EVENTS)
            }
        }
        val podcastRead = async {
            if (hasPodcast) orNull("podcast feed") { jrwiApi.getPodcast() } else null
        }
        val runRead = async {
            if (jrwiApi.has(JrwiFeature.STATS) == false) null
            else orNull("stats") { jrwiApi.getStats().checks.firstOrNull { it.finished != null } }
        }
        val problems = problemsRead.await()
        val events = eventsRead.await()
        val podcast = podcastRead.await()
        val lastRun = runRead.await()
        _state.update {
            it.copy(
                problems = problems ?: it.problems,
                events = events ?: it.events,
                podcast = podcast ?: it.podcast,
                lastRun = lastRun ?: it.lastRun,
            )
        }
    }

    /** What [block] reads, or null when the archiver couldn't give it. */
    private suspend fun <T> orNull(what: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "No %s from the archiver", what)
            null
        }

    /**
     * Has the archiver re-read its saved pages with its current rules, as its admin page's Re-read
     * saved pages does.
     */
    fun reread() {
        viewModelScope.launch {
            try {
                val started = jrwiApi.startReparse()
                _messages.send(
                    if (started) JrwiNotice.REREAD_STARTED else JrwiNotice.CHECK_RUNNING
                )
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asJrwiMessage())
            }
        }
    }

    /** Has the archiver read the podcast feed now, then shows what it found. */
    fun readPodcast() {
        viewModelScope.launch {
            try {
                jrwiApi.readPodcast()
                _messages.send(JrwiNotice.PODCAST_READING)
                // It reads the feed in the background; what it found shows a moment later
                delay(PODCAST_READ_WAIT_MILLIS)
                refresh(force = true, details = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asJrwiMessage())
            }
        }
    }

    /**
     * Stops the check that's running, as the admin page's Stop does; the next check carries on from
     * where it got to.
     */
    fun stop() {
        viewModelScope.launch {
            try {
                val stopping = jrwiApi.stopCheck()
                _messages.send(
                    if (stopping) JrwiNotice.STOPPING else JrwiNotice.NOTHING_RUNNING
                )
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asJrwiMessage())
            }
        }
    }

    private companion object {
        // The events shown: those of the last week, at most this many
        const val EVENT_DAYS = 7L
        const val MAX_EVENTS = 30
        const val QUICK_READ_MILLIS = 8_000L
        const val PODCAST_READ_WAIT_MILLIS = 3_000L
        // Waited for the archiver's stream to be held before asking as before
        const val STREAM_START_WAIT_MILLIS = 15_000L
        // Lost this long, the page asks as before
        const val STREAM_LOST_MILLIS = 60_000L
        // Events that change the problems, what happened lately or the podcast feed
        val DETAIL_EVENTS =
            setOf(
                JrwiEventType.NEW_ITEM,
                JrwiEventType.CHECK_FAILED,
                JrwiEventType.LOGIN_FAILED,
                JrwiEventType.VIDEO_HANDED_OVER,
            )
    }
}
