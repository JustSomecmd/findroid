package dev.jdtech.jellyfin.film.presentation.jrwi

import dev.jdtech.jellyfin.film.presentation.tube.errorText

/**
 * What a JRWI page tells once something was done, or couldn't be, which the screens put in words.
 */
sealed interface JrwiMessage {
    /** What went wrong, as the archiver or the phone says it. */
    data class Error(val text: String) : JrwiMessage
}

/** Those that say the same each time. */
enum class JrwiNotice : JrwiMessage {
    SAVED,
    CHECK_STARTED,
    CHECK_RUNNING,
    NOT_IN_JELLYFIN,
    LINE_NOT_TIMED,
    STOPPING,
    NOTHING_RUNNING,
    REREAD_STARTED,
    PODCAST_READING,
}

/** What to say when something failed. */
internal fun Throwable.asJrwiMessage(): JrwiMessage = JrwiMessage.Error(errorText())
