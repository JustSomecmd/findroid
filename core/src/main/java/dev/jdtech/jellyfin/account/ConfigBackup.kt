package dev.jdtech.jellyfin.account

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorClientConfig
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistOrder
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.work.ConfigBackupWorker
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import timber.log.Timber

/** The backup of this phone's settings, as the settings page shows it. */
data class ConfigBackupState(
    /** When the coordinator last had the settings as they were, in milliseconds; null for never. */
    val savedAt: Long? = null,
    val saving: Boolean = false,
    /** Why the last try didn't work, in the server's words. */
    val error: String? = null,
)

/**
 * This phone's configuration, kept as a file by the media coordinator (contract v0.23), so whatever
 * backs up the coordinator's folder has it too: every setting ([AppPreferences.settings]), the
 * shows' picked colours, the order picked for each playlist, and which servers the app is set up
 * for. Never a token or a password: after it's put back on a new phone, those are entered again.
 *
 * It's sent a few minutes after something in it changed, and once a day ([ConfigBackupWorker]). The
 * coordinator keeps a file only when it differs from the last.
 */
class ConfigBackup(
    private val context: Context,
    private val appPreferences: AppPreferences,
    private val coordinatorApi: CoordinatorApi,
    private val account: CoordinatorAccount,
    private val playlists: TaPlaylistRepository,
    private val database: ServerDatabaseDao,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val showColors =
        context.getSharedPreferences(ShowColorPicks.PREFS, Context.MODE_PRIVATE)
    private val saving = Mutex()

    private val _state = MutableStateFlow(ConfigBackupState(savedAt = savedAt()))
    val state: StateFlow<ConfigBackupState> = _state.asStateFlow()

    // Kept here, as the preferences only hold a weak reference to their listeners
    private val settingChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in followed) saveSoon()
    }
    private val colorChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        saveSoon()
    }

    private val followed =
        (appPreferences.settings + listOf(appPreferences.tubeArchivistUrl, appPreferences.jrwiUrl))
            .map { it.backendName }
            .toSet()

    /** Has a change sent some minutes after it was made, for as long as [scope] lives. */
    fun follow(scope: CoroutineScope) {
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(settingChanged)
        showColors.registerOnSharedPreferenceChangeListener(colorChanged)
        scope.launch {
            merge(playlists.orderPicked, account.deviceOnly.drop(1).map {}).collect { saveSoon() }
        }
        ConfigBackupWorker.schedule(context)
    }

    /**
     * A coordinator was set up, or another one: it gets the configuration some minutes from now.
     */
    fun coordinatorChanged() {
        refresh()
        saveSoon()
    }

    private fun saveSoon() {
        if (coordinatorApi.isConfigured) ConfigBackupWorker.soon(context)
    }

    /** What trying to send the configuration came to. */
    enum class Outcome {
        SAVED,
        /** There's no coordinator for it, or none that keeps configurations. */
        NOT_KEPT,
        FAILED,
    }

    /** Sends the configuration as it is now. */
    suspend fun save(): Outcome {
        if (!coordinatorApi.isConfigured || !coordinatorApi.isOnline) return Outcome.NOT_KEPT
        val features = coordinatorApi.features()
        if (CoordinatorFeature.CLIENT_CONFIGS !in features) {
            if (features.isNotEmpty()) return Outcome.NOT_KEPT
            // None at all is one that can't be reached
            _state.update { it.copy(error = NO_ANSWER) }
            return Outcome.FAILED
        }
        return saving.withLock { send() }
    }

    private suspend fun send(): Outcome {
        _state.update { it.copy(saving = true, error = null) }
        return try {
            val config = withContext(Dispatchers.IO) { config() }
            coordinatorApi.saveClientConfig(APP, version(), FORMAT, config)
            val now = System.currentTimeMillis()
            prefs.edit {
                putString(FROM, coordinatorApi.baseUrl)
                putLong(AT, now)
            }
            _state.value = ConfigBackupState(savedAt = now)
            Outcome.SAVED
        } catch (e: CancellationException) {
            _state.update { it.copy(saving = false) }
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator couldn't keep the configuration")
            _state.update { it.copy(saving = false, error = e.localizedMessage ?: e.toString()) }
            Outcome.FAILED
        }
    }

    /** When it was last saved, by the coordinator that's set up now. */
    fun refresh() = _state.update { it.copy(savedAt = savedAt(), error = null) }

    private fun savedAt(): Long? =
        prefs.getLong(AT, 0L).takeIf {
            it > 0 && prefs.getString(FROM, null) == coordinatorApi.baseUrl
        }

    /** Every configuration of this app that's kept, of any phone, newest first. */
    suspend fun kept(): List<CoordinatorClientConfig> =
        coordinatorApi.getClientConfigs().filter { it.app == APP }

    /**
     * Puts the configuration [id] back on this phone. What the user's other devices share stays as
     * they have it, and so do servers this phone is set up for already: only the address of one it
     * isn't is filled in.
     */
    suspend fun restore(id: String) {
        val kept = coordinatorApi.getClientConfig(id)
        val config = kept.config
        if (config == null || (kept.format ?: FORMAT) > FORMAT) throw IOException(NOT_READABLE)
        withContext(Dispatchers.IO) {
            // Kept for the phone only there, so here too, before it's known what's shared
            config[DEVICE_ONLY].strings().forEach { name ->
                SharedGroup.entries
                    .firstOrNull { it.name == name && it !in account.deviceOnly.value }
                    ?.let { account.setDeviceOnly(it, true) }
            }
            val shared = SharedGroup.entries.filter { account.isShared(it) }
            val sharedSettings = shared.flatMap { account.settingsIn(it) }.toSet()
            (config[SETTINGS] as? JsonObject)?.let { settings ->
                appPreferences.settings
                    .filter { it !in sharedSettings }
                    .forEach { setting -> settings[setting.backendName]?.let { set(setting, it) } }
            }
            if (SharedGroup.SHOW_COLORS !in shared) {
                config[SHOW_COLORS].objects()?.let(::setShowColors)
            }
            config[PLAYLIST_ORDERS].objects()?.let(::setPlaylistOrders)
            (config[SERVERS] as? JsonObject)?.let { servers ->
                fillIn(appPreferences.tubeArchivistUrl, servers.text(TUBEARCHIVIST))
                fillIn(appPreferences.jrwiUrl, servers.text(ARCHIVER))
            }
        }
    }

    // What's sent. Lists are in a fixed order, so the same configuration is the same text, and
    // what the user or a server named is never a key: the coordinator takes a key with "token" or
    // "secret" in it for one, wherever that word comes from

    private suspend fun config(): JsonObject = buildJsonObject {
        put(
            SETTINGS,
            buildJsonObject { appPreferences.settings.forEach { put(it.backendName, json(it)) } },
        )
        put(DEVICE_ONLY, strings(account.deviceOnly.value.map { it.name }.sorted()))
        put(SHOW_COLORS, pickedColors())
        put(
            PLAYLIST_ORDERS,
            buildJsonArray {
                playlists.orders().toSortedMap().forEach { (playlist, order) ->
                    add(
                        buildJsonObject {
                            put(PLAYLIST, JsonPrimitive(playlist))
                            put(ORDER, JsonPrimitive(order.name))
                        }
                    )
                }
            },
        )
        put(SERVERS, servers())
    }

    private fun json(setting: Preference<Any?>): JsonElement =
        when (val value = appPreferences.getValue(setting)) {
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is String -> JsonPrimitive(value)
            is Set<*> -> strings(value.map { it.toString() }.sorted())
            else -> JsonNull
        }

    private fun set(setting: Preference<Any?>, kept: JsonElement) {
        val text = kept as? JsonPrimitive
        val value: Any? =
            when (setting.defaultValue) {
                is Boolean -> text?.booleanOrNull
                is Int -> text?.intOrNull
                is Long -> text?.longOrNull
                is Float -> text?.floatOrNull
                is Set<*> -> (kept as? JsonArray)?.strings()?.toSet()
                else -> text?.contentOrNull
            }
        // One that can't be read stays as it is; having none is a choice only where that's allowed
        if (value == null && (setting.defaultValue != null || kept !is JsonNull)) return
        if (value != appPreferences.getValue(setting)) appPreferences.setValue(setting, value)
    }

    private fun setPlaylistOrders(kept: List<JsonObject>) {
        val picked =
            kept
                .mapNotNull { order -> order.text(PLAYLIST)?.let { it to order.text(ORDER) } }
                .toMap()
        (playlists.orders().keys + picked.keys).forEach { playlist ->
            playlists.setOrder(playlist, TaPlaylistOrder.fromName(picked[playlist]))
        }
    }

    private fun pickedColors(): JsonArray = buildJsonArray {
        showColors.all.keys
            .mapNotNull { it.substringBeforeLast('.', "").takeIf(String::isNotEmpty) }
            .toSortedSet()
            .forEach { show ->
                add(
                    buildJsonObject {
                        put(SHOW, JsonPrimitive(show))
                        color(MAIN, show + ShowColorPicks.MAIN)
                        color(ACCENT, show + ShowColorPicks.ACCENT)
                    }
                )
            }
    }

    private fun JsonObjectBuilder.color(name: String, key: String) {
        if (showColors.contains(key)) {
            put(name, JsonPrimitive("#%06X".format(showColors.getInt(key, 0) and RGB)))
        }
    }

    private fun setShowColors(colors: List<JsonObject>) {
        val picked = buildMap {
            colors.forEach { color ->
                val show = color.text(SHOW) ?: return@forEach
                color.color(MAIN)?.let { put(show + ShowColorPicks.MAIN, it) }
                color.color(ACCENT)?.let { put(show + ShowColorPicks.ACCENT, it) }
            }
        }
        showColors.edit {
            showColors.all.keys.filter { it !in picked }.forEach(::remove)
            picked.forEach { (key, color) -> putInt(key, color) }
        }
    }

    private fun JsonObject.color(name: String): Int? =
        text(name)?.let { hex -> runCatching { hex.toColorInt() or Color.BLACK }.getOrNull() }

    private suspend fun servers(): JsonObject = buildJsonObject {
        appPreferences.getValue(appPreferences.tubeArchivistUrl)?.let {
            put(TUBEARCHIVIST, JsonPrimitive(it.withoutLogin()))
        }
        appPreferences.getValue(appPreferences.jrwiUrl)?.let {
            put(ARCHIVER, JsonPrimitive(it.withoutLogin()))
        }
        put(
            JELLYFIN,
            buildJsonArray {
                database
                    .getServersWithAddresses()
                    .sortedBy { it.server.id }
                    .forEach { server ->
                        add(
                            buildJsonObject {
                                put("name", JsonPrimitive(server.server.name))
                                put(
                                    "addresses",
                                    strings(
                                        server.addresses.map { it.address.withoutLogin() }.sorted()
                                    ),
                                )
                                put(
                                    "users",
                                    strings(
                                        database.getUsers(server.server.id).map { it.name }.sorted()
                                    ),
                                )
                            }
                        )
                    }
            },
        )
    }

    // An address the phone has none for yet. The token is still to be entered
    private fun fillIn(preference: Preference<String?>, address: String?) {
        if (address.isNullOrBlank()) return
        if (appPreferences.getValue(preference).isNullOrBlank()) {
            appPreferences.setValue(preference, address)
        }
    }

    private fun version(): String? =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName

    private fun strings(values: List<String>) = JsonArray(values.map { JsonPrimitive(it) })

    private fun JsonElement?.strings(): List<String> =
        (this as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private fun JsonElement?.objects(): List<JsonObject>? =
        (this as? JsonArray)?.mapNotNull { it as? JsonObject }

    private fun JsonObject.text(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull

    // Without the name and password some put in an address, http://name:password@server
    private fun String.withoutLogin(): String = replace(LOGIN, "$1")

    private companion object {
        /** The app's name to the coordinator, and the version of what [config] is laid out as. */
        const val APP = "tubedroid"
        const val FORMAT = 1

        const val PREFS = "config_backup"
        const val FROM = "from"
        const val AT = "at"

        const val SETTINGS = "settings"
        const val DEVICE_ONLY = "this_phone_only"
        const val SHOW_COLORS = "show_colors"
        const val SHOW = "show"
        const val MAIN = "main"
        const val ACCENT = "accent"
        const val PLAYLIST_ORDERS = "playlist_orders"
        const val PLAYLIST = "playlist"
        const val ORDER = "order"
        const val SERVERS = "servers"
        const val TUBEARCHIVIST = "tubearchivist"
        const val ARCHIVER = "jrwi_archiver"
        const val JELLYFIN = "jellyfin"

        const val RGB = 0xFFFFFF
        const val NO_ANSWER = "The coordinator doesn't answer"
        const val NOT_READABLE = "This backup is from a newer version of the app"
        val LOGIN = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/]*@")
    }
}
