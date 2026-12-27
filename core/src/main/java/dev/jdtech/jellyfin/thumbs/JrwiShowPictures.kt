package dev.jdtech.jellyfin.thumbs

import android.content.Context
import androidx.core.content.edit
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Each JRWI show's picture, kept on the phone, so the Shows tab and a show's page always have it at
 * once, offline too. The archiver's copy is read again in the background once per run of the app
 * (and whenever the show's picture moves to another address), and only when it differs is the kept
 * one swapped for it, which [changes] tells of.
 */
class JrwiShowPictures(
    context: Context,
    private val jrwiApi: JrwiApi,
    private val appPreferences: AppPreferences,
) {
    private val dir = File(context.filesDir, "jrwi_show_pictures")
    // Per show: the kept file's name, and the archiver's address it came from
    private val prefs = context.getSharedPreferences("jrwi_show_pictures", Context.MODE_PRIVATE)
    // Show and address pairs read this run, so each is read once
    private val checked = ConcurrentHashMap.newKeySet<String>()
    // A Shows tab asks for every show at once; a few are read at a time
    private val reading = Semaphore(3)

    private val _changes = MutableStateFlow(0)

    /** Goes up each time a kept picture is swapped for a new one. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** The kept picture of show [showId] as a `file:` address, or null when none is kept yet. */
    fun saved(showId: String): String? {
        val name = prefs.getString(fileKey(showId), null) ?: return null
        val file = File(dir, name)
        return if (file.isFile) file.toURI().toString() else null
    }

    /** The kept picture of show [showId], as [saved], when it's the one from [path]. */
    fun savedFrom(showId: String, path: String): String? =
        if (prefs.getString(pathKey(showId), null) == path) saved(showId) else null

    /**
     * Reads the show's picture at [path] from the archiver, unless it was read this run, and keeps
     * it when it differs from the kept one. Nothing is sent offline or without an archiver.
     */
    suspend fun refresh(showId: String, path: String) {
        if (!jrwiApi.isConfigured || appPreferences.getValue(appPreferences.offlineMode)) return
        val key = "$showId\n$path"
        if (!checked.add(key)) return
        try {
            reading.withPermit { withContext(Dispatchers.IO) { update(showId, path) } }
        } catch (e: CancellationException) {
            checked.remove(key)
            throw e
        } catch (e: Exception) {
            // Tried again the next time the picture is shown
            checked.remove(key)
            Timber.d(e, "Could not read show %s's picture", showId)
        }
    }

    private fun update(showId: String, path: String) {
        val bytes =
            jrwiApi.openFile(path).use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.bytesAtMost()
            }
        if (bytes.isEmpty()) throw IOException("An empty picture")
        val keptName = prefs.getString(fileKey(showId), null)
        val kept = keptName?.let { File(dir, it) }?.takeIf { it.isFile }
        if (kept != null && kept.readBytes().contentEquals(bytes)) {
            // The same picture, perhaps at another address
            prefs.edit { putString(pathKey(showId), path) }
            return
        }
        dir.mkdirs()
        // A new name each time, so the picture loader doesn't show its copy of the old one
        val name = "${safeName(showId)}-${System.currentTimeMillis()}"
        val part = File(dir, "$name.part")
        part.writeBytes(bytes)
        val file = File(dir, name)
        if (!part.renameTo(file)) {
            part.delete()
            throw IOException("Could not keep the picture")
        }
        prefs.edit {
            putString(fileKey(showId), name)
            putString(pathKey(showId), path)
        }
        kept?.delete()
        _changes.update { it + 1 }
    }

    private fun fileKey(showId: String) = "file:$showId"

    private fun pathKey(showId: String) = "path:$showId"

    private fun safeName(showId: String) = showId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(60)
}
