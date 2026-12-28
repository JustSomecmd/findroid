package dev.jdtech.jellyfin.player.local.domain

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.jrwi.JrwiDownloader
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.progress.DownloadFinished
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.utils.DownloadRemover
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * Something downloaded that has played to its end, or most of the way, whose download the popup
 * offers to delete: a video in Jellyfin ([jellyfinItemId]), a TubeArchivist video or a JRWI
 * episode's, or a JRWI episode's audio ([jrwiAudioItemId], the archiver's item). [jrwi] gives it
 * JRWI's purple rather than the app's accent. [page] is the page a tap on the popup opens, found
 * when it's asked about.
 */
@Serializable
data class PlayedDownload(
    val title: String,
    val jrwi: Boolean,
    val jellyfinItemId: String? = null,
    val jrwiAudioItemId: Long? = null,
    val page: PlayedDownloadPage? = null,
) {
    val key: String
        get() = jellyfinItemId ?: audioKey(jrwiAudioItemId)
}

private fun audioKey(itemId: Long?): String = "jrwi-audio-$itemId"

/**
 * The page of something played, as its title in the player opens it: the TubeArchivist video
 * [taVideoId], the JRWI post [jrwiPostId], or else the Jellyfin [jellyfinItemId], an [episode] or a
 * movie. A JRWI episode on TubeArchivist has both, until [PlayedDownloads.page] picks one.
 */
@Serializable
data class PlayedDownloadPage(
    val taVideoId: String? = null,
    val jrwiPostId: Long? = null,
    val jellyfinItemId: String? = null,
    val episode: Boolean = false,
)

/**
 * The downloads that have played and wait for an answer to whether they're deleted, newest first.
 * The popup that asks shows over the whole app while any wait, in the players too, and they're kept
 * until answered, through the app closing. Asked for only while the setting is on; turning it off
 * forgets those waiting.
 */
@Singleton
class PlayedDownloads
@Inject
constructor(
    @ApplicationContext context: Context,
    private val downloadRemover: DownloadRemover,
    private val jrwiDownloader: JrwiDownloader,
    private val jrwiDownloads: JrwiDownloads,
    private val taOfflineStore: TaOfflineStore,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
    sleepQuiet: SleepQuiet,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(PlayedDownload.serializer())

    private val _waiting = MutableStateFlow(read())

    /** Those to ask about now: none while whoever set a sleep timer may be asleep. */
    val waiting: StateFlow<List<PlayedDownload>> =
        combine(_waiting, sleepQuiet.quiet) { offers, quiet ->
                if (quiet) emptyList() else offers
            }
            .stateIn(scope, SharingStarted.Eagerly, _waiting.value)

    private val _deleted = MutableSharedFlow<PlayedDownload>(extraBufferCapacity = 8)

    /** Each download deleted from the popup, so a player that still has it can stream it. */
    val deleted: SharedFlow<PlayedDownload> = _deleted.asSharedFlow()

    // Kept, as the preferences only hold listeners weakly
    private val settingListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == appPreferences.playerOfferDeleteDownloads.backendName) {
            if (enabled()) askFromNow() else set(emptyList())
        }
    }

    // When each was last asked about, in milliseconds, by key, so finishing it is asked about once
    private var asked: Map<String, Long> = readAsked()

    init {
        // What was finished elsewhere before this was first used isn't asked about
        if (!prefs.contains(KEY_SINCE)) askFromNow()
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(settingListener)
        if (!enabled()) set(emptyList()) else dropGone()
    }

    private fun enabled(): Boolean =
        appPreferences.getValue(appPreferences.playerOfferDeleteDownloads)

    /**
     * The Jellyfin video [itemId], [title], has played: offered when it's downloaded. [jrwiItemId]
     * is the archiver's item when it's known to be a JRWI episode's, or null to tell from what's
     * kept with its download.
     */
    fun playedVideo(
        itemId: UUID,
        title: String,
        jrwiItemId: Long? = null,
        finishedAt: Long = System.currentTimeMillis(),
    ) {
        if (!enabled()) return
        scope.launch {
            val downloaded =
                try {
                    downloadRemover.isDownloaded(itemId)
                } catch (e: Exception) {
                    Timber.w(e, "Could not tell whether $itemId is downloaded")
                    false
                }
            if (!downloaded) return@launch
            val jrwiId =
                jrwiItemId
                    ?: withContext(Dispatchers.IO) {
                        jrwiDownloads.savedVideoForEpisode(itemId.toString())?.item?.id
                    }
            add(
                PlayedDownload(
                    title,
                    jrwi = jrwiId != null,
                    jellyfinItemId = itemId.toString(),
                    page = withContext(Dispatchers.IO) { videoPage(itemId, jrwiId) },
                ),
                finishedAt,
            )
        }
    }

    private fun askFromNow() {
        prefs.edit().putLong(KEY_SINCE, System.currentTimeMillis()).apply()
    }

    /**
     * A download was finished on another device: offered as if it had played here, unless that was
     * before it was downloaded or it was asked about since.
     */
    fun finishedElsewhere(finished: DownloadFinished) {
        if (!enabled()) return
        val videoId = finished.videoItemId
        val audioId = finished.jrwiAudioId
        val key = videoId?.toString() ?: audioId?.let(::audioKey) ?: return
        val from = maxOf(finished.downloadedAt, prefs.getLong(KEY_SINCE, 0), asked[key] ?: 0)
        if (finished.finishedAt <= from) return
        if (videoId != null) {
            playedVideo(videoId, finished.title, finished.jrwiItemId, finished.finishedAt)
        } else if (audioId != null) {
            playedJrwiAudio(audioId, finished.title, finished.finishedAt)
        }
    }

    /**
     * The audio of the JRWI episode [itemId], [title], has played: offered when it's downloaded.
     */
    fun playedJrwiAudio(
        itemId: Long,
        title: String,
        finishedAt: Long = System.currentTimeMillis(),
    ) {
        if (!enabled()) return
        if (jrwiDownloads.get(itemId)?.done != true) return
        add(
            PlayedDownload(
                title,
                jrwi = true,
                jrwiAudioItemId = itemId,
                page = audioPage(itemId),
            ),
            finishedAt,
        )
    }

    /**
     * The page [offer] opens, or null when it can't be told: found again for one asked about before
     * the popup opened pages, while its download is still there.
     */
    suspend fun page(offer: PlayedDownload): PlayedDownloadPage? {
        val page = offer.page ?: findPage(offer) ?: return null
        if (page.taVideoId == null || page.jrwiPostId == null) return page
        // On both: as the setting has the players' titles
        return if (appPreferences.getValue(appPreferences.playerJrwiTitles)) {
            page.copy(taVideoId = null)
        } else page.copy(jrwiPostId = null)
    }

    private suspend fun findPage(offer: PlayedDownload): PlayedDownloadPage? {
        val jellyfinId = offer.jellyfinItemId
        val audioId = offer.jrwiAudioItemId
        return withContext(Dispatchers.IO) {
            when {
                jellyfinId != null ->
                    runCatching { UUID.fromString(jellyfinId) }
                        .getOrNull()
                        ?.let {
                            videoPage(it, jrwiDownloads.savedVideoForEpisode(jellyfinId)?.item?.id)
                        }
                audioId != null -> audioPage(audioId)
                else -> null
            }
        }
    }

    // As the player's title: TubeArchivist's video and the JRWI episode [jrwiItemId], whichever it
    // is or both, else Jellyfin's episode or movie
    private suspend fun videoPage(itemId: UUID, jrwiItemId: Long?): PlayedDownloadPage? {
        val videoId = taOfflineStore.videoIdForItem(itemId)
        if (videoId != null || jrwiItemId != null) {
            return PlayedDownloadPage(taVideoId = videoId, jrwiPostId = jrwiItemId)
        }
        val id = itemId.toString()
        return when {
            runCatching { database.getEpisode(itemId) }.isSuccess ->
                PlayedDownloadPage(jellyfinItemId = id, episode = true)
            runCatching { database.getMovie(itemId) }.isSuccess ->
                PlayedDownloadPage(jellyfinItemId = id)
            else -> null
        }
    }

    // The audio's post, as Downloads opens it
    private fun audioPage(itemId: Long): PlayedDownloadPage? =
        jrwiDownloads.get(itemId)?.let { PlayedDownloadPage(jrwiPostId = it.pagePostId) }

    private fun add(offer: PlayedDownload, finishedAt: Long) {
        if (!enabled()) return
        // The servers can note the same finish a little later than the phone does
        val at = maxOf(finishedAt, System.currentTimeMillis()) + ASKED_SLACK_MS
        asked =
            (asked - offer.key + (offer.key to at)).entries.toList().takeLast(MAX_ASKED).associate {
                it.key to it.value
            }
        prefs.edit().putString(KEY_ASKED, json.encodeToString(askedSerializer, asked)).apply()
        set(listOf(offer) + _waiting.value.filter { it.key != offer.key })
    }

    /** The one with [key] that wasn't answered yet, asked about now or not. */
    fun find(key: String): PlayedDownload? = _waiting.value.firstOrNull { it.key == key }

    /**
     * The Jellyfin video [videoItemId], or the audio of the JRWI episode [jrwiAudioItemId], hasn't
     * played after all: nothing is asked about it until it has.
     */
    fun notPlayed(videoItemId: UUID? = null, jrwiAudioItemId: Long? = null) {
        val key = videoItemId?.toString() ?: jrwiAudioItemId?.let(::audioKey) ?: return
        keep(find(key) ?: return)
        asked = asked - key
        prefs.edit().putString(KEY_ASKED, json.encodeToString(askedSerializer, asked)).apply()
    }

    /** Keeps the download, and stops asking about it. */
    fun keep(offer: PlayedDownload) {
        set(_waiting.value.filter { it.key != offer.key })
    }

    /** Deletes the download, with what's kept with it, and stops asking about it. */
    fun delete(offer: PlayedDownload) {
        keep(offer)
        scope.launch {
            val deleted =
                withContext(NonCancellable + Dispatchers.IO) {
                    try {
                        val jellyfinId = offer.jellyfinItemId
                        val audioId = offer.jrwiAudioItemId
                        when {
                            jellyfinId != null -> {
                                val gone =
                                    downloadRemover.deleteDownload(UUID.fromString(jellyfinId))
                                if (gone) {
                                    // A JRWI episode's video takes its kept episode with it
                                    jrwiDownloads.savedVideoForEpisode(jellyfinId)?.let {
                                        jrwiDownloader.forgetVideo(it.item.id)
                                    }
                                }
                                gone
                            }
                            audioId != null -> {
                                jrwiDownloader.remove(audioId)
                                true
                            }
                            else -> false
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Could not delete the played download ${offer.key}")
                        false
                    }
                }
            if (deleted) _deleted.tryEmit(offer)
        }
    }

    /** Forgets those whose download was deleted some other way, such as from its page. */
    fun dropGone() {
        val offers = _waiting.value
        if (offers.isEmpty()) return
        scope.launch {
            val gone =
                offers
                    .filter { offer ->
                        val jellyfinId = offer.jellyfinItemId
                        val audioId = offer.jrwiAudioItemId
                        try {
                            when {
                                jellyfinId != null ->
                                    !downloadRemover.isDownloaded(UUID.fromString(jellyfinId))
                                audioId != null -> jrwiDownloads.get(audioId) == null
                                else -> true
                            }
                        } catch (e: Exception) {
                            false
                        }
                    }
                    .map { it.key }
                    .toSet()
            if (gone.isNotEmpty()) set(_waiting.value.filter { it.key !in gone })
        }
    }

    private fun set(offers: List<PlayedDownload>) {
        _waiting.update { offers }
        prefs.edit().putString(KEY, json.encodeToString(listSerializer, offers)).apply()
    }

    private fun read(): List<PlayedDownload> =
        try {
            prefs.getString(KEY, null)?.let { json.decodeFromString(listSerializer, it) }.orEmpty()
        } catch (e: Exception) {
            Timber.w(e, "Could not read the played downloads")
            emptyList()
        }

    private fun readAsked(): Map<String, Long> =
        try {
            prefs
                .getString(KEY_ASKED, null)
                ?.let { json.decodeFromString(askedSerializer, it) }
                .orEmpty()
        } catch (e: Exception) {
            Timber.w(e, "Could not read which played downloads were asked about")
            emptyMap()
        }

    private companion object {
        const val PREFS = "played_downloads"
        const val KEY = "waiting"
        const val KEY_ASKED = "asked"
        const val KEY_SINCE = "since"
        const val MAX_ASKED = 300
        const val ASKED_SLACK_MS = 60_000L
        val askedSerializer = MapSerializer(String.serializer(), Long.serializer())
    }
}
