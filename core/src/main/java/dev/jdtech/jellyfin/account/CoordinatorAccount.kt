package dev.jdtech.jellyfin.account

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorEventType
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorSettings
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.JrwiShowColor
import dev.jdtech.jellyfin.coordinator.SharedSettings
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber

/** The groups of shared settings, each of which can be kept for this phone only. */
enum class SharedGroup(val keys: List<String>) {
    ACCENT(listOf(SharedSettings.ACCENT_COLOR)),
    PLAYER(
        listOf(
            SharedSettings.SEEK_BACK_MS,
            SharedSettings.SEEK_FORWARD_MS,
            SharedSettings.AUTOPLAY,
            SharedSettings.AUTOPLAY_JRWI,
            SharedSettings.ACCENT_CONTROLS,
            SharedSettings.CHAPTER_MARKERS,
            SharedSettings.OFFER_DELETE_DOWNLOADS,
        )
    ),
    SHOW_COLORS(emptyList()),
    LANGUAGES(
        listOf(
            SharedSettings.AUDIO_LANGUAGE,
            SharedSettings.SUBTITLE_LANGUAGE,
            SharedSettings.SPONSORBLOCK,
            SharedSettings.JELLYFIN_SEGMENTS,
        )
    );

    companion object {
        fun of(key: String): SharedGroup? =
            if (SharedSettings.jrwiShowId(key) != null) SHOW_COLORS
            else entries.firstOrNull { key in it.keys }
    }
}

/**
 * What the media coordinator keeps for the account (phase 5), on this phone: the shared settings,
 * followed both ways, the playlists being watched, read again when another device changes one, and
 * what other devices do to the playlists themselves.
 *
 * **Settings:** each shared setting's value as last agreed with the coordinator is kept beside the
 * phone's own, so a change made here is told apart from one taken from the coordinator. A change
 * made here is sent a moment later with the time it was made; the newer change wins on the
 * coordinator, key by key, so a change made offline and sent later doesn't undo a newer one made
 * elsewhere. The coordinator's are read when the app comes to the front and whenever another device
 * changes one. A group kept for this phone only is neither sent nor followed.
 *
 * **The first time** this phone meets a coordinator that already holds settings, nothing is sent or
 * taken until the user picks which to keep ([needsChoice]).
 */
class CoordinatorAccount(
    context: Context,
    private val appPreferences: AppPreferences,
    private val coordinatorApi: CoordinatorApi,
    private val streams: ServerStreams,
    private val playlistSessions: TaPlaylistSessions,
    private val playlists: TaPlaylistRepository,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val showColors =
        context.getSharedPreferences(ShowColorPicks.PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var scanning: Job? = null

    private val _needsChoice = MutableStateFlow(false)

    /** Whether the user has to pick between this phone's settings and the coordinator's. */
    val needsChoice: StateFlow<Boolean> = _needsChoice.asStateFlow()

    private val _deviceOnly = MutableStateFlow(readDeviceOnly())

    /** The groups kept for this phone only. */
    val deviceOnly: StateFlow<Set<SharedGroup>> = _deviceOnly.asStateFlow()

    // Kept here, as the preferences only hold a weak reference to their listeners
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> scanSoon() }

    init {
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(changed)
        showColors.registerOnSharedPreferenceChangeListener(changed)
    }

    /** Follows the coordinator while the app is in front: its settings now, then its events. */
    suspend fun run() {
        scope.launch {
            pull()
            playlistSessions.sync()
        }
        streams.coordinator.collect { update ->
            val event = (update as? CoordinatorUpdate.Event)?.event ?: return@collect
            when (event.type) {
                CoordinatorEventType.SETTINGS_CHANGED -> scope.launch { pull() }
                CoordinatorEventType.PLAYLIST_SESSION_CHANGED ->
                    scope.launch { playlistSessions.sync() }
                CoordinatorEventType.PLAYLIST_CHANGED ->
                    event.playlistChange?.let { scope.launch { playlists.follow(it) } }
            }
        }
    }

    /** Reads the coordinator's settings again, as when a new coordinator is connected. */
    fun refresh() {
        scope.launch { pull() }
    }

    /** The user's pick the first time: this phone's settings go to the coordinator. */
    fun sendThisPhone() {
        scope.launch {
            lock.withLock {
                val address = address() ?: return@withLock
                val now = now()
                prefs.edit {
                    clearSync()
                    localKeys()
                        .filter { !isDeviceOnly(it) }
                        .forEach { putString(CHANGED + it, now) }
                    putBoolean(CHOSEN + address, true)
                }
                _needsChoice.value = false
            }
            push()
        }
    }

    /** The user's pick the first time: the coordinator's settings come to this phone. */
    fun takeCoordinators() {
        scope.launch {
            lock.withLock {
                val address = address() ?: return@withLock
                prefs.edit {
                    clearSync()
                    putBoolean(CHOSEN + address, true)
                }
                _needsChoice.value = false
            }
            pull()
        }
    }

    /** Keeps [group] for this phone only, or shares it again, sending this phone's values. */
    fun setDeviceOnly(group: SharedGroup, only: Boolean) {
        val groups = if (only) _deviceOnly.value + group else _deviceOnly.value - group
        _deviceOnly.value = groups
        scope.launch {
            lock.withLock {
                prefs.edit {
                    putStringSet(DEVICE_ONLY, groups.map { it.name }.toSet())
                    if (!only) {
                        val now = now()
                        localKeys()
                            .filter { SharedGroup.of(it) == group }
                            .forEach { putString(CHANGED + it, now) }
                    }
                }
            }
            if (!only) push()
        }
    }

    /**
     * Whether [group] is as the user's other devices have it: agreed on with the coordinator that's
     * set up, and not kept for this phone only.
     */
    fun isShared(group: SharedGroup): Boolean =
        coordinatorApi.isConfigured &&
            address()?.let { prefs.getBoolean(CHOSEN + it, false) } == true &&
            group !in _deviceOnly.value

    /** This phone's settings that are in [group]; the shows' colours are in [ShowColorPicks]. */
    fun settingsIn(group: SharedGroup): List<Preference<*>> {
        val p = appPreferences
        return when (group) {
            SharedGroup.ACCENT -> listOf(p.accentColor)
            SharedGroup.PLAYER ->
                listOf(
                    p.playerSeekBackInc,
                    p.playerSeekForwardInc,
                    p.playerAutoplay,
                    p.playerAutoplayJrwi,
                    p.playerAccentControls,
                    p.playerChapterMarkers,
                    p.playerOfferDeleteDownloads,
                )
            SharedGroup.SHOW_COLORS -> emptyList()
            SharedGroup.LANGUAGES ->
                listOf(
                    p.preferredAudioLanguage,
                    p.preferredSubtitleLanguage,
                    p.tubeArchivistSponsorBlock,
                    p.playerMediaSegmentsAutoSkip,
                    p.playerMediaSegmentsSkipButton,
                )
        }
    }

    private suspend fun pull() {
        if (!ready()) {
            // Not asked about a coordinator that's gone
            if (!coordinatorApi.isConfigured) _needsChoice.value = false
            return
        }
        val held = ask("the shared settings") { coordinatorApi.getSettings() } ?: return
        val address = address() ?: return
        lock.withLock {
            if (!prefs.getBoolean(CHOSEN + address, false)) {
                // A coordinator that holds nothing yet simply takes this phone's
                if (held.updated.isEmpty()) {
                    val now = now()
                    prefs.edit {
                        clearSync()
                        localKeys()
                            .filter { !isDeviceOnly(it) }
                            .forEach { putString(CHANGED + it, now) }
                        putBoolean(CHOSEN + address, true)
                    }
                } else {
                    _needsChoice.value = true
                    return
                }
            } else {
                take(held, held.updated.keys)
            }
            // Keys the coordinator has never had are sent from here
            val now = now()
            prefs.edit {
                localKeys()
                    .filter { it !in held.updated && !isDeviceOnly(it) && !has(CHANGED + it) }
                    .filter { read(it) != null }
                    .forEach { putString(CHANGED + it, now) }
            }
        }
        push()
    }

    private suspend fun push() {
        if (!ready()) return
        val pending = lock.withLock {
            prefs.all.keys
                .filter { it.startsWith(CHANGED) }
                .map { it.removePrefix(CHANGED) }
                .filter { !isDeviceOnly(it) }
                .associateWith { (read(it) ?: JsonNull) to prefs.getString(CHANGED + it, null) }
        }
        if (pending.isEmpty()) return
        val answer =
            ask("the changed settings") {
                coordinatorApi.changeSettings(
                    settings = pending.mapValues { it.value.first },
                    updated =
                        pending.mapNotNull { (key, v) -> v.second?.let { key to it } }.toMap(),
                )
            } ?: return
        lock.withLock {
            prefs.edit {
                answer.applied.forEach { key ->
                    val sent = pending[key]?.first ?: return@forEach
                    // Changed again while it was sent: that change goes next
                    if (read(key) == sent.orNull()) remove(CHANGED + key)
                    putString(SENT + key, sent.toString())
                }
            }
            // Older than what the coordinator holds: its value comes here
            take(answer, answer.kept, force = true)
        }
    }

    // Takes the coordinator's values of [keys], unless this phone changed one later
    private fun take(held: CoordinatorSettings, keys: Collection<String>, force: Boolean = false) {
        prefs.edit {
            keys.forEach { key ->
                if (SharedGroup.of(key) == null || isDeviceOnly(key)) return@forEach
                val theirs = held.updated[key]
                val mine = prefs.getString(CHANGED + key, null)
                if (!force && mine != null && newer(mine, theirs)) return@forEach
                val value = held.settings[key]?.orNull()
                // Noted as agreed before it's written, so the change it makes isn't sent back
                putString(SENT + key, (value ?: JsonNull).toString())
                remove(CHANGED + key)
                if (read(key) != value) write(key, value)
            }
        }
    }

    private fun scanSoon() {
        if (scanning?.isActive == true) return
        scanning = scope.launch {
            delay(SCAN_DELAY_MS)
            if (scan()) push()
        }
    }

    // Notes the time of each change made on this phone since the last agreement
    private suspend fun scan(): Boolean {
        if (!coordinatorApi.isConfigured) return false
        val address = address() ?: return false
        return lock.withLock {
            if (!prefs.getBoolean(CHOSEN + address, false)) return@withLock false
            val now = now()
            var any = false
            prefs.edit {
                val keys =
                    localKeys() +
                        prefs.all.keys.filter { it.startsWith(SENT) }.map { it.removePrefix(SENT) }
                keys.toSet().forEach { key ->
                    if (isDeviceOnly(key) || has(CHANGED + key)) return@forEach
                    val agreed = prefs.getString(SENT + key, null)?.let(::parse)?.orNull()
                    if (agreed != read(key)) {
                        putString(CHANGED + key, now)
                        any = true
                    }
                }
            }
            any
        }
    }

    // The keys this phone has a value for: the fixed ones, and each show with a picked colour
    private fun localKeys(): List<String> =
        SharedSettings.KEYS +
            showColors.all.keys
                .mapNotNull { it.substringBeforeLast('.', "").takeIf(String::isNotEmpty) }
                .distinct()
                .map(SharedSettings::jrwiShowColorKey)

    private fun read(key: String): JsonElement? {
        SharedSettings.jrwiShowId(key)?.let { show ->
            val color =
                JrwiShowColor(
                    hex(show + ShowColorPicks.MAIN),
                    hex(show + ShowColorPicks.ACCENT),
                )
            return SharedSettings.value(color).orNull()
        }
        return when (key) {
            SharedSettings.ACCENT_COLOR -> text(appPreferences.accentColor)
            SharedSettings.SEEK_BACK_MS -> number(appPreferences.playerSeekBackInc)
            SharedSettings.SEEK_FORWARD_MS -> number(appPreferences.playerSeekForwardInc)
            SharedSettings.AUTOPLAY -> flag(appPreferences.playerAutoplay)
            SharedSettings.AUTOPLAY_JRWI -> flag(appPreferences.playerAutoplayJrwi)
            SharedSettings.ACCENT_CONTROLS -> flag(appPreferences.playerAccentControls)
            SharedSettings.CHAPTER_MARKERS -> flag(appPreferences.playerChapterMarkers)
            SharedSettings.OFFER_DELETE_DOWNLOADS -> flag(appPreferences.playerOfferDeleteDownloads)
            SharedSettings.AUDIO_LANGUAGE -> text(appPreferences.preferredAudioLanguage)
            SharedSettings.SUBTITLE_LANGUAGE -> text(appPreferences.preferredSubtitleLanguage)
            SharedSettings.SPONSORBLOCK -> text(appPreferences.tubeArchivistSponsorBlock)
            SharedSettings.JELLYFIN_SEGMENTS ->
                JsonPrimitive(
                    when {
                        appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkip) ->
                            SharedSettings.SKIP_AUTO
                        appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButton) ->
                            SharedSettings.SKIP_BUTTON
                        else -> SharedSettings.SKIP_OFF
                    }
                )
            else -> null
        }
    }

    // Writes the coordinator's [value] here; null, a key taken away, puts back the default
    private fun write(key: String, value: JsonElement?) {
        SharedSettings.jrwiShowId(key)?.let { show ->
            val color = SharedSettings.showColor(value) ?: JrwiShowColor()
            showColors.edit {
                putOrRemove(show + ShowColorPicks.MAIN, color.main)
                putOrRemove(show + ShowColorPicks.ACCENT, color.accent)
            }
            return
        }
        val p = appPreferences
        when (key) {
            SharedSettings.ACCENT_COLOR ->
                p.setValue(
                    p.accentColor,
                    SharedSettings.string(value) ?: p.accentColor.defaultValue,
                )
            SharedSettings.SEEK_BACK_MS -> setNumber(p.playerSeekBackInc, value)
            SharedSettings.SEEK_FORWARD_MS -> setNumber(p.playerSeekForwardInc, value)
            SharedSettings.AUTOPLAY -> setFlag(p.playerAutoplay, value)
            SharedSettings.AUTOPLAY_JRWI -> setFlag(p.playerAutoplayJrwi, value)
            SharedSettings.ACCENT_CONTROLS -> setFlag(p.playerAccentControls, value)
            SharedSettings.CHAPTER_MARKERS -> setFlag(p.playerChapterMarkers, value)
            SharedSettings.OFFER_DELETE_DOWNLOADS -> setFlag(p.playerOfferDeleteDownloads, value)
            SharedSettings.AUDIO_LANGUAGE ->
                p.setValue(p.preferredAudioLanguage, SharedSettings.string(value))
            SharedSettings.SUBTITLE_LANGUAGE ->
                p.setValue(p.preferredSubtitleLanguage, SharedSettings.string(value))
            SharedSettings.SPONSORBLOCK ->
                p.setValue(
                    p.tubeArchivistSponsorBlock,
                    SharedSettings.string(value)?.takeIf { it in SKIP_MODES }
                        ?: p.tubeArchivistSponsorBlock.defaultValue,
                )
            SharedSettings.JELLYFIN_SEGMENTS -> {
                val mode = SharedSettings.string(value)?.takeIf { it in SKIP_MODES }
                if (mode == null) {
                    p.setValue(
                        p.playerMediaSegmentsAutoSkip,
                        p.playerMediaSegmentsAutoSkip.defaultValue,
                    )
                    p.setValue(
                        p.playerMediaSegmentsSkipButton,
                        p.playerMediaSegmentsSkipButton.defaultValue,
                    )
                } else {
                    p.setValue(p.playerMediaSegmentsAutoSkip, mode == SharedSettings.SKIP_AUTO)
                    p.setValue(p.playerMediaSegmentsSkipButton, mode != SharedSettings.SKIP_OFF)
                }
            }
        }
    }

    private fun text(preference: Preference<String?>): JsonElement? =
        appPreferences.getValue(preference)?.let(::JsonPrimitive)

    private fun number(preference: Preference<Long>): JsonElement =
        JsonPrimitive(appPreferences.getValue(preference))

    private fun flag(preference: Preference<Boolean>): JsonElement =
        JsonPrimitive(appPreferences.getValue(preference))

    private fun setNumber(preference: Preference<Long>, value: JsonElement?) =
        appPreferences.setValue(
            preference,
            SharedSettings.long(value)?.takeIf { it in SEEK_RANGE } ?: preference.defaultValue,
        )

    private fun setFlag(preference: Preference<Boolean>, value: JsonElement?) =
        appPreferences.setValue(
            preference,
            SharedSettings.boolean(value) ?: preference.defaultValue,
        )

    private fun hex(key: String): String? =
        if (showColors.contains(key)) "#%06X".format(showColors.getInt(key, 0) and 0xFFFFFF)
        else null

    private fun SharedPreferences.Editor.putOrRemove(key: String, hex: String?) {
        val argb = hex?.removePrefix("#")?.toIntOrNull(16)
        if (argb == null) remove(key) else putInt(key, argb or OPAQUE)
    }

    private fun SharedPreferences.Editor.clearSync() {
        prefs.all.keys.filter { it.startsWith(SENT) || it.startsWith(CHANGED) }.forEach(::remove)
    }

    private fun has(key: String) = prefs.contains(key)

    private fun isDeviceOnly(key: String): Boolean =
        SharedGroup.of(key)?.let { it in _deviceOnly.value } ?: true

    private fun readDeviceOnly(): Set<SharedGroup> =
        prefs
            .getStringSet(DEVICE_ONLY, emptySet())
            .orEmpty()
            .mapNotNull { name -> SharedGroup.entries.firstOrNull { it.name == name } }
            .toSet()

    private suspend fun ready(): Boolean =
        coordinatorApi.isConfigured &&
            !appPreferences.getValue(appPreferences.offlineMode) &&
            ask("its features") { coordinatorApi.has(CoordinatorFeature.SETTINGS) } == true

    private fun address(): String? = coordinatorApi.baseUrl

    private suspend fun <T> ask(what: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator couldn't take or give $what")
            null
        }

    private companion object {
        const val PREFS = "coordinator_account"
        const val SENT = "sent."
        const val CHANGED = "changed."
        const val CHOSEN = "chosen."
        const val DEVICE_ONLY = "device_only"
        const val SCAN_DELAY_MS = 1_500L
        const val OPAQUE = 0xFF shl 24
        val SEEK_RANGE = 1_000L..300_000L
        val SKIP_MODES =
            setOf(SharedSettings.SKIP_BUTTON, SharedSettings.SKIP_AUTO, SharedSettings.SKIP_OFF)
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

        fun now(): String = OffsetDateTime.now(ZoneOffset.UTC).format(TIME)

        // Whether [mine] was made after [theirs]; a time that can't be read counts as older
        fun newer(mine: String, theirs: String?): Boolean {
            if (theirs == null) return true
            return try {
                OffsetDateTime.parse(mine).isAfter(OffsetDateTime.parse(theirs))
            } catch (e: DateTimeParseException) {
                false
            }
        }

        fun parse(text: String): JsonElement? =
            try {
                Json.parseToJsonElement(text)
            } catch (e: Exception) {
                null
            }

        fun JsonElement.orNull(): JsonElement? = takeIf { it !is JsonNull }
    }
}
