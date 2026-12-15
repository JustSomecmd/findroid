package dev.jdtech.jellyfin.utils

import java.util.UUID

/**
 * Takes a downloaded movie or episode off the device, as the player is asked to once it's played.
 */
interface DownloadRemover {
    /**
     * Deletes the download of [itemId] with everything kept with it, as removing it from its page
     * does. False when it isn't downloaded. Carries on when the caller goes away.
     */
    suspend fun deleteDownload(itemId: UUID): Boolean

    /** Whether [itemId] has a download on the device, finished or not. */
    suspend fun isDownloaded(itemId: UUID): Boolean

    /**
     * Forgets each finished download whose file was deleted from the device outside the app, so it
     * no longer shows as downloaded. A download on storage that isn't there now, such as a removed
     * memory card, is kept. Runs in the background; carries on when the caller goes away.
     */
    fun forgetMissingFiles()
}
