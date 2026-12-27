package dev.jdtech.jellyfin.audio

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiDownload
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.openImage
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Gets a JRWI episode's audio ready for the audio player: from the phone, or the archiver. */
internal class JrwiAudioLoader(
    private val scope: CoroutineScope,
    private val jrwiApi: JrwiApi,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
) {
    /** Ready to play, from [startMs]. */
    class Loaded(
        val item: JrwiItem,
        val mediaItem: MediaItem,
        val startMs: Long,
        val showName: String?,
        /** An archiver path, or the phone's copy. */
        val picture: String?,
        val fromPhone: Boolean,
    )

    /**
     * The audio whose post is [postId], from [startAt] when given, or else where it was left unless
     * [fromStart]. Null when there's none; throws when neither the archiver nor the phone has it.
     */
    suspend fun load(postId: Long, fromStart: Boolean, startAt: Long?): Loaded? {
        val download = jrwiDownloads.forAudio(postId)
        val item =
            try {
                jrwiApi.getItem(postId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Without a connection, what was kept with the download
                Timber.w(e, "Could not load JRWI audio $postId, trying the phone's copy")
                download?.let { jrwiDownloads.savedItem(it.itemId) } ?: throw e
            }
        val audio = item.audio ?: return null
        val file = download?.let { jrwiDownloads.audioFile(it.itemId) }?.takeIf { it.exists() }
        val url =
            file?.let { Uri.fromFile(it).toString() }
                ?: jrwiApi.fileUrlWithToken(audio.url)
                ?: return null
        val showName = jrwiProgress.showNameOrNull(item.show) ?: download?.showName
        val online = audio.image ?: item.thumbnail
        val kept = download?.let { pictureOnPhone(it, audio.image) }?.let { Uri.fromFile(it) }
        val mediaItem =
            MediaItem.Builder()
                .setMediaId("jrwi-audio-${audio.postId}")
                .setUri(url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.title)
                        .setArtist(showName)
                        .setAlbumTitle(ALBUM)
                        // Without the token: the session shares this address with other apps' media
                        // controls, and its picture loader adds the token in the app
                        .setArtworkUri(kept ?: jrwiApi.fileUrl(online)?.toUri())
                        .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                        .build()
                )
                .build()
        return Loaded(
            item = item,
            mediaItem = mediaItem,
            startMs = startAt ?: if (fromStart) 0L else leftAt(item),
            showName = showName,
            picture = kept?.toString() ?: online,
            fromPhone = file != null,
        )
    }

    private suspend fun leftAt(item: JrwiItem): Long {
        val progress = jrwiProgress.progress(item, audio = true)?.takeIf { !it.finished }
        return ((progress?.position ?: 0.0) * 1000).toLong()
    }

    /**
     * The picture kept with [download]: the show's [picture] for audio players where the archive
     * has one (v0.37), as the site's pictures for audio posts are small, else the post's. A
     * download made before that was kept, or before the picture changed, keeps it now when the
     * archiver answers.
     */
    private suspend fun pictureOnPhone(download: JrwiDownload, picture: String?): File? {
        if (picture != null) {
            // Waited for briefly, so a slow connection doesn't hold the audio up; it's kept for
            // next time if it comes later
            val keeping =
                scope.async(Dispatchers.IO) {
                    try {
                        jrwiDownloads.keepAudioImage(download.itemId, picture) {
                            jrwiApi.openImage(it)
                        }
                    } catch (e: IOException) {
                        Timber.w(e, "Could not keep the audio picture of ${download.itemId}")
                        false
                    }
                }
            withTimeoutOrNull(PICTURE_WAIT_MS) { keeping.await() }
        }
        return jrwiDownloads.audioImageFile(download.itemId)
            ?: jrwiDownloads.thumbnailFile(download.itemId).takeIf { it.exists() }
    }

    private companion object {
        const val ALBUM = "JRWI"
        const val PICTURE_WAIT_MS = 2_000L
    }
}
