package dev.jdtech.jellyfin.presentation.utils

import android.content.Context
import android.widget.Toast
import androidx.core.net.toUri
import dev.jdtech.jellyfin.presentation.components.openInApp

/**
 * Opens an address in the browser, or whatever app handles it. Only web and mail addresses: a link
 * in a post's text can be anything, and no other kind is handed on.
 */
fun openUrl(context: Context, url: String?) {
    if (url == null) return
    if (!canOpen(url)) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
        return
    }
    // Inside the app, as Gmail opens links; YouTube's in its app
    openInApp(context, url)
}

/** Whether [url] is a web or mail address, the only kinds [openUrl] hands on. */
fun canOpen(url: String): Boolean = url.toUri().scheme?.lowercase() in OPENABLE_SCHEMES

private val OPENABLE_SCHEMES = setOf("http", "https", "mailto")
