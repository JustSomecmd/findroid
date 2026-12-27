package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.account.ConfigBackup
import java.util.concurrent.TimeUnit

/** Sends the phone's configuration to the media coordinator, which keeps it as a file. */
@HiltWorker
class ConfigBackupWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val backup: ConfigBackup,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        when {
            backup.save() != ConfigBackup.Outcome.FAILED -> Result.success()
            runAttemptCount < MAX_ATTEMPTS -> Result.retry()
            // The next day's, or the next change, takes it along
            else -> Result.success()
        }

    companion object {
        private const val DAILY = "config_backup"
        private const val CHANGED = "config_backup_changed"
        private const val MAX_ATTEMPTS = 5
        private const val CHANGED_MINUTES = 5L

        private val connected =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Once a day, the first time soon after the app is there. */
        fun schedule(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<ConfigBackupWorker>(1, TimeUnit.DAYS)
                    .setConstraints(connected)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Some minutes from now, or from the last change when another follows. */
        fun soon(context: Context) {
            val request =
                OneTimeWorkRequestBuilder<ConfigBackupWorker>()
                    .setInitialDelay(CHANGED_MINUTES, TimeUnit.MINUTES)
                    .setConstraints(connected)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(CHANGED, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
