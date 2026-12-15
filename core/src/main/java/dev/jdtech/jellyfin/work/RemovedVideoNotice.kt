package dev.jdtech.jellyfin.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.jdtech.jellyfin.coordinator.CoordinatorRemovedVideo
import dev.jdtech.jellyfin.core.R as CoreR

/**
 * The notification that the media coordinator found a TubeArchivist video gone from YouTube
 * (`video_removed`), one per video, grouped when several come together. A tap opens the video's
 * page. The videos told of are kept, as the stream and a push can bring the same one.
 */
object RemovedVideoNotice {
    /** On the app's launch intent: the YouTube ID of the video whose page to open. */
    const val EXTRA_OPEN_TA_VIDEO = "dev.jdtech.jellyfin.OPEN_TA_VIDEO"

    private const val PREFS_NAME = "ta_removed_notice"
    private const val KEY_TOLD = "told"
    private const val CHANNEL_ID = "ta_removed_videos"
    private const val GROUP = "ta_removed_videos"
    private const val SUMMARY_ID = 4220
    private const val MAX_TOLD = 200

    /** Shows the notification for [video], unless it was told of already. */
    fun show(context: Context, video: CoordinatorRemovedVideo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val told = prefs.getString(KEY_TOLD, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        if (video.youtubeId in told) return
        prefs
            .edit()
            .putString(KEY_TOLD, (listOf(video.youtubeId) + told).take(MAX_TOLD).joinToString(","))
            .apply()
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(CoreR.string.ta_removed_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        val title = video.title?.takeIf { it.isNotBlank() } ?: video.youtubeId
        val text =
            video.channel
                ?.takeIf { it.isNotBlank() }
                ?.let { context.getString(CoreR.string.ta_removed_text, title, it) } ?: title
        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_youtube)
                .setContentTitle(context.getString(CoreR.string.ta_removed_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setGroup(GROUP)
                .setContentIntent(openVideoIntent(context, video.youtubeId))
                .build()
        manager.notify(video.youtubeId.hashCode(), notification)
        // Several at once fold under one, as Android groups them
        val summary =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_youtube)
                .setContentTitle(context.getString(CoreR.string.ta_removed_title))
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
        manager.notify(SUMMARY_ID, summary)
    }

    private fun openVideoIntent(context: Context, youtubeId: String): PendingIntent? {
        val intent =
            context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        intent.putExtra(EXTRA_OPEN_TA_VIDEO, youtubeId)
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            youtubeId.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
