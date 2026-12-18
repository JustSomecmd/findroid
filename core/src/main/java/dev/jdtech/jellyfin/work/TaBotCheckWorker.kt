package dev.jdtech.jellyfin.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.push.CoordinatorPush
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaTaskResult
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * Looks at the results TubeArchivist keeps of its background tasks, and sends a notification when
 * YouTube's bot detection stopped one, such as the download queue. TubeArchivist itself only shows
 * this for about 20 seconds in its web interface. Runs every 15 minutes, the shortest interval
 * Android allows for background work. The server keeps task results for a day.
 *
 * Failures from before the first check aren't announced, so turning this on doesn't bring up old
 * news.
 */
@HiltWorker
class TaBotCheckWorker
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters,
    private val taApi: TaApi,
    private val appPreferences: AppPreferences,
    private val coordinatorPush: CoordinatorPush,
    private val coordinatorApi: CoordinatorApi,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        if (
            !appPreferences.getValue(appPreferences.tubeArchivistBotNotifications) ||
                appPreferences.getValue(appPreferences.offlineMode)
        ) {
            return Result.success()
        }
        // The coordinator watches TubeArchivist's tasks and pushes a stop as it happens
        if (
            coordinatorPush.isActive &&
                coordinatorApi.has(CoordinatorFeature.TA_BLOCKED, fresh = true)
        ) {
            return Result.success()
        }
        val base = taApi.baseUrl ?: return Result.success()
        if (!taApi.isConfigured) return Result.success()

        // Failures from before the first check for this server are old news. Kept before asking
        // the server, as it answers with an error while it has no task results at all
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val sinceKey = "$base:since"
        val firstCheck = !prefs.contains(sinceKey)
        if (firstCheck) prefs.edit().putLong(sinceKey, System.currentTimeMillis()).apply()
        val since = prefs.getLong(sinceKey, 0L)

        val results =
            try {
                taApi.getTaskResults()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No results yet, no admin rights or offline. The next check tries again
                Timber.w(e, "Could not check TubeArchivist task results")
                return Result.success()
            }

        val seen = TaBotNotice.seen(context, base)
        val botFailures = results.filter { it.taskId.isNotEmpty() && it.isBotDetection() }
        TaBotNotice.remember(context, base, botFailures.map { it.taskId })

        val new = botFailures.filter { result ->
            result.taskId !in seen &&
                (TaBotNotice.finishedAt(result.dateDone)?.let { it >= since } ?: !firstCheck)
        }
        // The latest failure names its task
        val latest = new.maxByOrNull { TaBotNotice.finishedAt(it.dateDone) ?: 0L }
        if (latest != null) {
            TaBotNotice.show(
                context,
                TaBotNotice.taskLabel(context, latest.name),
                TaBotNotice.finishedAt(latest.dateDone),
            )
        }
        return Result.success()
    }

    private fun TaTaskResult.isBotDetection(): Boolean {
        val text = listOfNotNull(result, traceback).joinToString("\n")
        return BOT_MESSAGES.any { text.contains(it, ignoreCase = true) }
    }

    companion object {
        const val WORK_NAME = "ta_bot_check"
        private const val PREFS_NAME = TaBotNotice.PREFS_NAME
        // TubeArchivist stops a task with "YouTube bot detection, abort!" when yt-dlp reports
        // YouTube's "Sign in to confirm you're not a bot"
        private val BOT_MESSAGES = listOf("bot detection", "not a bot")
    }
}

/**
 * The notification that YouTube's bot detection stopped a TubeArchivist task, and the tasks already
 * told of, shared by the check every 15 minutes and the coordinator's `ta_blocked` events while the
 * app is in the foreground, so a stop is told once.
 */
object TaBotNotice {
    internal const val PREFS_NAME = "ta_bot_check"
    private const val CHANNEL_ID = "ta_bot_detection"
    private const val NOTIFICATION_ID = 4210
    private const val MAX_SEEN = 200

    /** The task IDs told of for this server, newest first. */
    fun seen(context: Context, key: String): List<String> =
        prefs(context).getString(key, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    /** Remembers task IDs as told of, keeping the newest [MAX_SEEN]. */
    fun remember(context: Context, key: String, taskIds: List<String>) {
        val ids = (taskIds + seen(context, key)).distinct().take(MAX_SEEN)
        prefs(context).edit().putString(key, ids.joinToString(",")).apply()
    }

    /** A task's name in words, as TubeArchivist names it in `name`. */
    fun taskLabel(context: Context, name: String?): String =
        context.getString(
            when (name) {
                "download_pending" -> CoreR.string.ta_bot_task_download
                "update_subscribed" -> CoreR.string.ta_bot_task_rescan
                "extract_download" -> CoreR.string.ta_bot_task_add
                "check_reindex" -> CoreR.string.ta_bot_task_reindex
                "subscribe_to" -> CoreR.string.ta_bot_task_subscribe
                else -> CoreR.string.ta_bot_task_other
            }
        )

    /** When a task finished, in milliseconds; Celery writes UTC with or without the offset. */
    fun finishedAt(text: String?): Long? {
        text ?: return null
        return try {
            OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** One notification, which a newer stop replaces, naming the task [label]. */
    fun show(context: Context, label: String, finishedAt: Long?) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(CoreR.string.ta_bot_channel),
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        val text = context.getString(CoreR.string.ta_bot_text, label)
        val builder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_bot_alert)
                .setContentTitle(context.getString(CoreR.string.ta_bot_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openAppIntent(context))
        finishedAt?.let { builder.setWhen(it).setShowWhen(true) }
        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }

    private fun openAppIntent(context: Context): PendingIntent? {
        val intent =
            context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
