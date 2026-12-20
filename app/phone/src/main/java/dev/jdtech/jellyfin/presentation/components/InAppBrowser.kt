package dev.jdtech.jellyfin.presentation.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.utils.OfflineMode

/**
 * Opens a web page inside the app, as Gmail opens links: a Custom Tab of the phone's own browser,
 * with its sign-ins, over the page it was opened from and closed back to it. Pages of YouTube stay
 * with the YouTube app, mail addresses with the mail app, and a phone whose browser has no Custom
 * Tabs opens the page in the browser itself.
 */
fun openInApp(context: Context, url: String) {
    val uri = url.toUri()
    // Only web and mail addresses are handed on, whatever page they came from
    if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto")) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        return
    }
    val host = uri.host?.lowercase().orEmpty()
    val outside =
        uri.scheme?.lowercase() !in setOf("http", "https") ||
            YOUTUBE_HOSTS.any { host == it || host.endsWith(".$it") }
    // The servers' own pages aren't opened in offline mode
    if (!outside && OfflineMode.isOn(context)) {
        Toast.makeText(context, CoreR.string.offline_mode_not_fetched, Toast.LENGTH_LONG).show()
        return
    }
    if (!outside) {
        try {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setColorScheme(CustomTabsIntent.COLOR_SCHEME_SYSTEM)
                .build()
                .launchUrl(context, uri)
            return
        } catch (_: ActivityNotFoundException) {
            // No browser takes Custom Tabs: the browser itself, below
        } catch (_: SecurityException) {}
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}

private val YOUTUBE_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")
