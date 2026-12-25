package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.jrwi.JrwiDetailsKeeper
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.progress.DownloadMarks
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.thumbs.KeptPictures
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.utils.OfflineMode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Keeps on the phone what the pages show around the downloads, so offline mode has it whether or
 * not it was opened before: TubeArchivist's playlists, what was watched elsewhere of the downloads,
 * the shows and posts of the JRWI ones, and the pictures of it all. It goes on trying when a server
 * couldn't be reached. In offline mode it leaves them, as the app asks for them again when it
 * starts without it.
 */
@HiltWorker
class KeepForOfflineWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val jrwiProgress: JrwiProgressSync,
    private val playlists: TaPlaylistRepository,
    private val marks: DownloadMarks,
    private val jrwiDetails: JrwiDetailsKeeper,
    private val pictures: KeptPictures,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (OfflineMode.isOn(applicationContext)) return Result.success()
        // What was watched here without a connection goes out before what was watched elsewhere is
        // read, and the pictures come last, as those of the rest are among them
        val done =
            listOf(
                    jrwiProgress.sendPending(),
                    playlists.keepForOffline(),
                    marks.update(),
                    jrwiDetails.update(),
                    pictures.update(),
                )
                .all { it }
        return when {
            done -> Result.success()
            runAttemptCount < MAX_ATTEMPTS -> Result.retry()
            else -> Result.failure()
        }
    }

    companion object {
        private const val WORK_NAME = "keep_for_offline"
        private const val MAX_ATTEMPTS = 10

        // A download is added in several steps, and a season's one after another
        private const val SETTLE_MS = 3_000L

        /** Has it all brought up to date now, and whenever the downloads or playlists change. */
        @OptIn(FlowPreview::class)
        fun follow(context: Context, jrwiDownloads: JrwiDownloads, scope: CoroutineScope) {
            scope.launch {
                merge(
                        MediaChanges.changes.filterIsInstance<MediaChanges.Downloads>().map {},
                        MediaChanges.playlists.map {},
                        jrwiDownloads.downloads
                            .map { list -> list.map { it.itemId to it.done } }
                            .distinctUntilChanged()
                            .map {},
                    )
                    .debounce(SETTLE_MS)
                    .collect { enqueue(context) }
            }
        }

        private fun enqueue(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<KeepForOfflineWorker>()
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            // One that runs starts over with what's there now, and what it fetched stays
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
