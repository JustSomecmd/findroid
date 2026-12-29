package dev.jdtech.jellyfin

import android.app.Application
import android.content.SharedPreferences
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.google.android.material.color.DynamicColors
import dagger.hilt.android.HiltAndroidApp
import dev.jdtech.jellyfin.account.ConfigBackup
import dev.jdtech.jellyfin.account.CoordinatorAccount
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiHandOvers
import dev.jdtech.jellyfin.held.HeldEvents
import dev.jdtech.jellyfin.held.HoldingsReport
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.local.domain.FinishedElsewhere
import dev.jdtech.jellyfin.player.local.domain.SleepQuiet
import dev.jdtech.jellyfin.push.CoordinatorPush
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaMarkedSegments
import dev.jdtech.jellyfin.tubearchivist.TaSubscriberCounts
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import dev.jdtech.jellyfin.utils.DownloadRemover
import dev.jdtech.jellyfin.work.KeepForOfflineWorker
import dev.jdtech.jellyfin.work.LiveNotifier
import dev.jdtech.jellyfin.work.NewItemsWorker
import dev.jdtech.jellyfin.work.SyncWorker
import dev.jdtech.jellyfin.work.TaBotCheckWorker
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltAndroidApp
class BaseApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var appPreferences: AppPreferences

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var pictureLoader: PictureLoader

    @Inject lateinit var jrwiDownloads: JrwiDownloads

    @Inject lateinit var liveNotifier: LiveNotifier

    @Inject lateinit var coordinatorPush: CoordinatorPush

    @Inject lateinit var downloadRemover: DownloadRemover

    @Inject lateinit var coordinatorAccount: CoordinatorAccount
    @Inject lateinit var configBackup: ConfigBackup
    @Inject lateinit var holdingsReport: HoldingsReport
    @Inject lateinit var subscriberCounts: TaSubscriberCounts
    @Inject lateinit var topics: TaTopics
    @Inject lateinit var markedSegments: TaMarkedSegments
    @Inject lateinit var finishedElsewhere: FinishedElsewhere
    @Inject lateinit var playedDownloadOverApps: PlayedDownloadOverApps
    @Inject lateinit var sleepQuiet: SleepQuiet
    @Inject lateinit var jrwiHandOvers: JrwiHandOvers
    @Inject lateinit var jrwiTranscripts: JrwiTranscripts

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val mode =
                when (appPreferences.getValue(appPreferences.theme)) {
                    "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            AppCompatDelegate.setDefaultNightMode(mode)
        }

        if (appPreferences.getValue(appPreferences.dynamicColors)) {
            DynamicColors.applyToActivitiesIfAvailable(this)
        }

        val workManager = WorkManager.getInstance(applicationContext)

        // Notifications from the media coordinator as they happen, while the app is in front;
        // while it isn't, they come by UnifiedPush
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            var pushChecked = false
            ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                sleepQuiet.back()
                // Once a run, when opened (not when started for a push message)
                if (!pushChecked) {
                    pushChecked = true
                    coordinatorPush.start()
                }
                // A download whose file was deleted outside the app stops showing as downloaded
                downloadRemover.forgetMissingFiles()
                // The account's shared settings and playlist places, from the same stream
                launch { coordinatorAccount.run() }
                // What's downloaded, for the coordinator to tell of changes to it (phase 6)
                launch { holdingsReport.run() }
                // Channels' subscriber counts, which the coordinator reads from YouTube
                launch { subscriberCounts.follow() }
                // The topics Channels sorts videos under, which the coordinator keeps
                launch { topics.follow() }
                // What was marked by hand to skip, on this phone and others
                launch { markedSegments.follow() }
                // Whether to delete downloads finished on another device
                launch { finishedElsewhere.run() }
                // Transcripts kept by a version of the app that read less of them
                launch { jrwiTranscripts.readAgainAfterUpdate() }
                liveNotifier.run()
            }
        }
        ProcessLifecycleOwner.get().lifecycleScope.launch { finishedElsewhere.follow() }
        playedDownloadOverApps.start(this)
        // Changes to downloaded copies, from the stream or a push, for as long as the app runs
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            HeldEvents.events.collect { event ->
                event.heldHandOver?.let { jrwiHandOvers.handedOver(listOf(it.itemId)) }
                event.heldTranscripts?.let { jrwiTranscripts.checkItems(it.itemIds) }
            }
        }

        // What the pages show around the downloads, for offline mode
        KeepForOfflineWorker.follow(
            this,
            jrwiDownloads,
            ProcessLifecycleOwner.get().lifecycleScope,
        )

        // This phone's settings, kept as a file by the media coordinator
        configBackup.follow(ProcessLifecycleOwner.get().lifecycleScope)

        scheduleUserDataSync(workManager)
        scheduleNewItemsCheck(workManager)
        scheduleTaBotCheck(workManager)
        // Turning the setting on or off takes effect right away
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(
            newItemsSettingListener
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        pictureLoader.create(context)

    private fun scheduleUserDataSync(workManager: WorkManager) {
        val constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        val syncWorkRequest =
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).build()

        workManager.enqueueUniqueWork(
            uniqueWorkName = "syncUserData",
            existingWorkPolicy = ExistingWorkPolicy.KEEP,
            request = syncWorkRequest,
        )
    }

    // Kept here, as the preferences only hold a weak reference to their listeners
    private val newItemsSettingListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == appPreferences.newItemNotifications.backendName) {
                scheduleNewItemsCheck(WorkManager.getInstance(applicationContext))
            }
            if (key == appPreferences.tubeArchivistBotNotifications.backendName) {
                scheduleTaBotCheck(WorkManager.getInstance(applicationContext))
            }
        }

    /** Checks the server for new episodes and movies every 15 minutes while the setting is on. */
    private fun scheduleNewItemsCheck(workManager: WorkManager) {
        if (!appPreferences.getValue(appPreferences.newItemNotifications)) {
            workManager.cancelUniqueWork(NewItemsWorker.WORK_NAME)
            return
        }
        val request =
            PeriodicWorkRequestBuilder<NewItemsWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
        workManager.enqueueUniquePeriodicWork(
            NewItemsWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * Checks TubeArchivist every 15 minutes for tasks that YouTube's bot detection stopped, while
     * the setting is on. Without TubeArchivist set up each check ends right away.
     */
    private fun scheduleTaBotCheck(workManager: WorkManager) {
        if (!appPreferences.getValue(appPreferences.tubeArchivistBotNotifications)) {
            workManager.cancelUniqueWork(TaBotCheckWorker.WORK_NAME)
            return
        }
        val request =
            PeriodicWorkRequestBuilder<TaBotCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
        workManager.enqueueUniquePeriodicWork(
            TaBotCheckWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
