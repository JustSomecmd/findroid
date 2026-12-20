package dev.jdtech.jellyfin.thumbs

import android.content.Context
import androidx.core.content.edit
import dev.jdtech.jellyfin.api.JellyfinApi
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/**
 * The signed-in Jellyfin account's profile picture, for the account button on the main tabs, kept
 * on the phone so it shows at once and offline. Read again from Jellyfin once per run of the app
 * for each account; a changed picture replaces the kept one, and an account without one shows the
 * plain icon.
 */
class JellyfinUserPicture(
    context: Context,
    private val jellyfinApi: JellyfinApi,
    private val appPreferences: AppPreferences,
) {
    private val dir = File(context.filesDir, "jellyfin_user_pictures")
    // Per account (server address and user): the kept file's name
    private val prefs = context.getSharedPreferences("jellyfin_user_pictures", Context.MODE_PRIVATE)
    private val checked = ConcurrentHashMap.newKeySet<String>()
    private val client by lazy { OkHttpClient() }

    private val _changes = MutableStateFlow(0)

    /** Goes up each time an account's kept picture changes. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private fun account(): String? {
        val base = jellyfinApi.api.baseUrl?.trimEnd('/') ?: return null
        val user = jellyfinApi.userId ?: return null
        return "$base|$user"
    }

    /** The signed-in account's kept picture as a `file:` address, or null for none. */
    fun saved(): String? {
        val name = account()?.let { prefs.getString(it, null) } ?: return null
        val file = File(dir, name)
        return if (file.isFile) file.toURI().toString() else null
    }

    /** Reads the signed-in account's picture from Jellyfin, once per run, unless offline. */
    suspend fun refresh() {
        val account = account() ?: return
        if (appPreferences.getValue(appPreferences.offlineMode)) return
        if (!checked.add(account)) return
        try {
            withContext(Dispatchers.IO) { update(account) }
        } catch (e: CancellationException) {
            checked.remove(account)
            throw e
        } catch (e: Exception) {
            checked.remove(account)
            Timber.d(e, "Could not read the Jellyfin account's picture")
        }
    }

    private fun update(account: String) {
        val base = account.substringBefore('|')
        val user = account.substringAfter('|')
        // A user's picture is served without signing in, as Jellyfin's own sign-in page shows it
        val request =
            Request.Builder()
                .url("$base/Users/$user/Images/Primary?maxWidth=$SIZE&maxHeight=$SIZE&quality=90")
                .build()
        val bytes =
            client.newCall(request).execute().use { response ->
                when {
                    // No picture for this account: the icon shows
                    response.code == 404 -> null
                    !response.isSuccessful -> throw IOException("HTTP ${response.code}")
                    else -> response.body.bytesAtMost().takeIf { it.isNotEmpty() }
                }
            }
        val keptName = prefs.getString(account, null)
        val kept = keptName?.let { File(dir, it) }?.takeIf { it.isFile }
        if (bytes == null) {
            if (keptName != null) {
                prefs.edit { remove(account) }
                kept?.delete()
                _changes.update { it + 1 }
            }
            return
        }
        if (kept != null && kept.readBytes().contentEquals(bytes)) return
        dir.mkdirs()
        // A new name each time, so the picture loader doesn't show its copy of the old one
        val name = "user-${System.currentTimeMillis()}"
        val part = File(dir, "$name.part")
        part.writeBytes(bytes)
        if (!part.renameTo(File(dir, name))) {
            part.delete()
            throw IOException("Could not keep the picture")
        }
        prefs.edit { putString(account, name) }
        kept?.delete()
        _changes.update { it + 1 }
    }

    private companion object {
        // Pixels across: the button is 40 dp, so this is sharp up to 4x
        const val SIZE = 160
    }
}
