package dev.jdtech.jellyfin.film.presentation.tube

import dev.jdtech.jellyfin.tubearchivist.TaTopicNameTaken

/** What a page tells once something was done, or couldn't be. The screens turn it into text. */
sealed interface TaMessage {
    /** The videos taken out of a playlist as they were watched. */
    data class WatchedRemoved(val count: Int) : TaMessage

    data class MarkedWatched(val count: Int) : TaMessage

    data class MarkedUnwatched(val count: Int) : TaMessage

    data class MarkedSeen(val count: Int) : TaMessage

    data class MarkedUnseen(val count: Int) : TaMessage

    data class SavedToPlaylist(val playlist: String) : TaMessage

    data class MovedToTopic(val topic: String) : TaMessage

    data class TakenOutOfTopic(val topic: String) : TaMessage

    /** The VPN server was changed, and this is TubeArchivist's address now. */
    data class VpnNow(val address: String) : TaMessage

    /** What went wrong, as the server or the phone says it. */
    data class Error(val text: String) : TaMessage
}

/** Those that say the same each time. */
enum class TaNotice : TaMessage {
    MARKED_UNSEEN,
    MARKED_UNSEEN_HERE,
    SUBSCRIBE_STARTED,
    PLAYLIST_SUBSCRIBE_STARTED,
    ADDED_TO_QUEUE,
    TASK_STARTED,
    SAVED,
    REFRESH_STARTED,
    REDOWNLOAD_STARTED,
    DELETED,
    IGNORED,
    NOT_IGNORED,
    NOT_IN_JELLYFIN,
    PLAYLIST_CREATED,
    PLAYLIST_RENAMED,
    PLAYLIST_DELETED,
    PLAYLIST_COPIED,
    NONE_WATCHED,
    ALL_SEEN,
    SUBSCRIBED,
    UNSUBSCRIBED,
    NOT_DOWNLOADED,
    NOT_DOWNLOADED_IGNORED,
    SAVED_FOR_LATER,
    PLAYS_NEXT,
    QUEUED,
    UNQUEUED,
    NOTHING_PLAYABLE,
    ERRORS_CLEARED,
    TOPIC_NAME_TAKEN,
    CHANNEL_PINNED,
    CHANNEL_UNPINNED,
    /** Links were added, but which of the topic's they'd be couldn't be told. */
    ADDED_WITHOUT_TOPIC,
    VPN_SWITCHING,
    VPN_BUSY,
    VPN_SAME,
}

/** What to say when something failed. */
internal fun Throwable.asMessage(): TaMessage = TaMessage.Error(errorText())

/** The same for a change to the topics. */
internal fun Throwable.asTopicMessage(): TaMessage =
    if (this is TaTopicNameTaken) TaNotice.TOPIC_NAME_TAKEN else asMessage()
