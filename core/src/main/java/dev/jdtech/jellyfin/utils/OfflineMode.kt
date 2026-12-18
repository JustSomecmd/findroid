package dev.jdtech.jellyfin.utils

import android.content.Context
import dev.jdtech.jellyfin.net.OfflineModeException
import okhttp3.Interceptor

/**
 * The app's offline mode, read where nothing is injected (the image loader, the download clients,
 * workers), and a gate for their HTTP clients: while it's on, no request is sent to any server.
 * TubeArchivist's, the archiver's and the coordinator's clients have the same gate of their own.
 */
object OfflineMode {
    // The same preference AppPreferences.offlineMode reads
    private const val KEY = "pref_offline_mode"

    fun isOn(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
            .getBoolean(KEY, false)

    /** Refuses every request, before it's sent, while offline mode is on. */
    fun gate(context: Context): Interceptor {
        val app = context.applicationContext
        return Interceptor { chain ->
            if (isOn(app)) throw OfflineModeException()
            chain.proceed(chain.request())
        }
    }
}
