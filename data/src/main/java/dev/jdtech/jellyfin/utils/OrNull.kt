package dev.jdtech.jellyfin.utils

import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * What [block] gives, or null when it fails, which is logged: "Could not [what]". A job that's
 * cancelled stops, as it should, rather than going on with null.
 */
inline fun <T> orNull(what: () -> String, block: () -> T): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "Could not ${what()}")
        null
    }
