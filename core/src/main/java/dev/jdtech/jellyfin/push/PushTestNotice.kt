package dev.jdtech.jellyfin.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.jdtech.jellyfin.core.R as CoreR

/** The notification for the coordinator's test push, sent from Settings. */
object PushTestNotice {
    private const val CHANNEL_ID = "coordinator_push"
    private const val NOTIFICATION_ID = 4230

    fun show(context: Context) {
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
                context.getString(CoreR.string.coordinator_push_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        val builder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_check)
                .setContentTitle(context.getString(CoreR.string.coordinator_push_test_title))
                .setContentText(context.getString(CoreR.string.coordinator_push_test_text))
                .setAutoCancel(true)
        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }
}
