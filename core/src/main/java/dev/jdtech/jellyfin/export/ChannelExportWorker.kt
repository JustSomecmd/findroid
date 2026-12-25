package dev.jdtech.jellyfin.export

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.utils.OfflineMode
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import timber.log.Timber

/**
 * Runs the export [ChannelExports] holds. While the server can't be reached it waits and tries
 * again; everything written so far is kept, so each run goes on where the last one stopped.
 */
@HiltWorker
class ChannelExportWorker
@AssistedInject
constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val taApi: TaApi,
    private val exports: ChannelExports,
) : CoroutineWorker(appContext, params) {
    private val notificationManager = appContext.getSystemService(NotificationManager::class.java)
    private var foreground = true
    private var shownAt = 0L
    private var notifiedAt = 0L
    private var notifiedBytes = 0L
    private var speed: Double? = null

    override suspend fun doWork(): Result =
        // One that was just stopped may still be writing its last bytes
        running.withLock { run() }

    private suspend fun run(): Result {
        val job = exports.job ?: return Result.failure()
        val baseUrl = taApi.baseUrl
        val auth = taApi.authHeader
        if (baseUrl == null || auth == null) {
            return fail(appContext.getString(CoreR.string.channel_export_error_setup))
        }
        // Nothing is fetched in offline mode; it waits for it to be turned off
        if (OfflineMode.isOn(appContext)) return waitForServer()
        show(ExportProgress())
        return try {
            val exporter =
                ChannelExporter(
                    source = TaExportSource(client(), baseUrl, auth),
                    root = SafFolder.of(appContext, job.tree).folder(EXPORT_FOLDER),
                    workDir = File(appContext.noBackupFilesDir, "channel_export"),
                    destination = job.tree.toString(),
                    report = ::report,
                )
            val report = exporter.export(job.channelIds)
            exports.set(ExportState(ExportPhase.DONE, report = report))
            notifyEnd(
                appContext.getString(CoreR.string.channel_export_done),
                appContext.resources.getQuantityString(
                    CoreR.plurals.ta_video_count,
                    report.videos,
                    report.videos.toString(),
                ) + " · " + Formatter.formatShortFileSize(appContext, report.bytes),
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServerUnreachableException) {
            Timber.w(e, "TubeArchivist can't be reached, the export waits")
            waitForServer()
        } catch (e: ExportStorageException) {
            Timber.w(e, "The export's storage failed")
            fail(appContext.getString(storageError(e.problem)))
        } catch (e: TaHttpException) {
            Timber.w(e, "The export failed")
            fail(
                if (e.refused) appContext.getString(CoreR.string.channel_export_error_token)
                else e.message.orEmpty()
            )
        } catch (e: IOException) {
            Timber.w(e, "The export failed")
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun waitForServer(): Result {
        // Stopped by the user meanwhile, who may have started another
        if (isStopped) return Result.failure()
        exports.set(exports.state.value.copy(phase = ExportPhase.WAITING, speed = null))
        return Result.retry()
    }

    private fun fail(message: String): Result {
        if (isStopped) return Result.failure()
        exports.set(
            exports.state.value.copy(phase = ExportPhase.FAILED, speed = null, error = message)
        )
        notifyEnd(appContext.getString(CoreR.string.channel_export_failed), message)
        return Result.failure()
    }

    private suspend fun report(progress: ExportProgress) {
        val now = SystemClock.elapsedRealtime()
        if (now - notifiedAt >= NOTIFY_EVERY_MS) {
            if (notifiedAt > 0L && progress.bytesDone >= notifiedBytes) {
                val sample = (progress.bytesDone - notifiedBytes) * 1000.0 / (now - notifiedAt)
                speed = speed?.let { it * (1 - SMOOTHING) + sample * SMOOTHING } ?: sample
            }
            notifiedAt = now
            notifiedBytes = progress.bytesDone
            show(progress)
        }
        if (now - shownAt >= SHOW_EVERY_MS) {
            shownAt = now
            exports.progress(progress, speed?.toLong()?.takeIf { !progress.listing })
        }
    }

    // Notifications

    private suspend fun show(progress: ExportProgress) {
        if (!foreground) return
        // Runs as a foreground service so Android doesn't stop it after a few minutes. Android
        // refuses that from the background, and the export then goes on in shorter runs
        foreground =
            try {
                setForeground(foregroundInfo(progress))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                Timber.w(e, "Could not run the export in the foreground")
                false
            } catch (e: SecurityException) {
                Timber.w(e, "Could not run the export in the foreground")
                false
            }
    }

    private fun foregroundInfo(progress: ExportProgress): ForegroundInfo {
        ensureNotificationChannel()
        val percent =
            if (progress.bytesTotal > 0) {
                (progress.bytesDone * 100 / progress.bytesTotal).toInt().coerceIn(0, 100)
            } else 0
        val unknown = progress.listing || progress.bytesTotal <= 0
        val text =
            if (unknown) appContext.getString(CoreR.string.channel_export_listing)
            else {
                "${progress.videosDone} / ${progress.videosTotal} · " +
                    "${Formatter.formatShortFileSize(appContext, progress.bytesDone)} / " +
                    Formatter.formatShortFileSize(appContext, progress.bytesTotal)
            }
        val notification =
            NotificationCompat.Builder(appContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_download)
                .setContentTitle(
                    appContext.getString(CoreR.string.channel_export_running, progress.channelName)
                )
                .setContentText(text)
                .setProgress(100, percent, unknown)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setContentIntent(openAppIntent())
                .build()
        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            // Android 15 ends a dataSync service after six hours, which a channel can take longer
            // than; the other kind isn't on older versions
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun notifyEnd(title: String, text: String) {
        ensureNotificationChannel()
        val notification =
            NotificationCompat.Builder(appContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
        try {
            notificationManager.notify(NOTIFICATION_ID + 1, notification)
        } catch (e: SecurityException) {
            Timber.w(e, "Could not say that the export ended")
        }
    }

    private fun openAppIntent(): PendingIntent? =
        appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.let {
            PendingIntent.getActivity(appContext, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

    private fun ensureNotificationChannel() {
        notificationManager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                appContext.getString(CoreR.string.channel_export),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
    }

    private fun client(): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(OfflineMode.gate(appContext))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "channel_export"
        private const val NOTIFICATION_ID = 0x7A3E
        private const val NOTIFY_EVERY_MS = 1000L
        private const val SHOW_EVERY_MS = 250L
        private const val SMOOTHING = 0.3
        private val running = Mutex()

        /** What to say about [problem]. */
        fun storageError(problem: StorageProblem): Int =
            when (problem) {
                StorageProblem.GONE -> CoreR.string.channel_export_error_gone
                StorageProblem.FULL -> CoreR.string.channel_export_error_full
                StorageProblem.TOO_LARGE -> CoreR.string.channel_export_error_too_large
            }
    }
}
