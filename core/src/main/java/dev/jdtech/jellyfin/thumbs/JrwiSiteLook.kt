package dev.jdtech.jellyfin.thumbs

import android.content.Context
import androidx.core.content.edit
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The picture the JRWI site lays under its pages (its dice pattern), from the archiver's `GET
 * /api/site` (contract v0.39), kept on the phone so the JRWI pages have it at once and offline.
 * Asked again once per run of the app; the picture is read only when its address changes, as the
 * archiver gives a new picture a new address. It's shown while the archiver's own web app shows it
 * (`background_on`).
 */
class JrwiSiteLook(
    context: Context,
    private val jrwiApi: JrwiApi,
    private val appPreferences: AppPreferences,
) {
    /**
     * The kept picture: its `file:` address, its own size in pixels (0 when not known), and how the
     * site sizes it as CSS writes it (`contain` on JRWI's).
     */
    data class Pattern(val file: String, val width: Int, val height: Int, val size: String)

    private val dir = File(context.filesDir, "jrwi_site")
    private val prefs = context.getSharedPreferences("jrwi_site", Context.MODE_PRIVATE)
    private val asked = AtomicBoolean(false)

    private val _pattern = MutableStateFlow(kept())

    /** The pattern to show, or null for none. */
    val pattern: StateFlow<Pattern?> = _pattern.asStateFlow()

    private fun kept(): Pattern? {
        if (!prefs.getBoolean(KEY_ON, false)) return null
        val name = prefs.getString(KEY_FILE, null) ?: return null
        val file = File(dir, name).takeIf { it.isFile } ?: return null
        return Pattern(
            file = file.toURI().toString(),
            width = prefs.getInt(KEY_WIDTH, 0),
            height = prefs.getInt(KEY_HEIGHT, 0),
            size = prefs.getString(KEY_SIZE, null) ?: "auto",
        )
    }

    /**
     * Asks the archiver for its look, once per run, unless offline or the archiver doesn't have it.
     */
    suspend fun refresh() {
        if (!jrwiApi.isConfigured || appPreferences.getValue(appPreferences.offlineMode)) return
        if (!asked.compareAndSet(false, true)) return
        try {
            withContext(Dispatchers.IO) { update() }
        } catch (e: CancellationException) {
            asked.set(false)
            throw e
        } catch (e: Exception) {
            asked.set(false)
            Timber.d(e, "Could not read the JRWI site's look")
        }
    }

    private suspend fun update() {
        // An archiver from before 0.22.0 has no look to give; what's kept stays
        if (jrwiApi.has("site_look") != true) return
        val site = jrwiApi.getSite()
        val background = site.background
        if (background == null || !site.backgroundOn) {
            prefs.edit { putBoolean(KEY_ON, false) }
            _pattern.value = null
            return
        }
        if (background.url != prefs.getString(KEY_URL, null) || kept() == null) {
            val bytes =
                jrwiApi.openFile(background.url).use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    response.body.bytesAtMost()
                }
            if (bytes.isEmpty()) throw IOException("An empty picture")
            dir.mkdirs()
            val name = "background-${System.currentTimeMillis()}"
            val part = File(dir, "$name.part")
            part.writeBytes(bytes)
            if (!part.renameTo(File(dir, name))) {
                part.delete()
                throw IOException("Could not keep the picture")
            }
            val old = prefs.getString(KEY_FILE, null)
            prefs.edit {
                putString(KEY_FILE, name)
                putString(KEY_URL, background.url)
            }
            if (old != null && old != name) File(dir, old).delete()
        }
        prefs.edit {
            putBoolean(KEY_ON, true)
            putInt(KEY_WIDTH, background.width ?: 0)
            putInt(KEY_HEIGHT, background.height ?: 0)
            putString(KEY_SIZE, background.size)
        }
        _pattern.value = kept()
    }

    private companion object {
        const val KEY_ON = "on"
        const val KEY_FILE = "file"
        const val KEY_URL = "url"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_SIZE = "size"
    }
}
