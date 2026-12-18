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
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.google.android.material.color.DynamicColors
import dagger.hilt.android.HiltAndroidApp
import dev.jdtech.jellyfin.account.CoordinatorAccount
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiHandOvers
import dev.jdtech.jellyfin.held.HeldEvents
import dev.jdtech.jellyfin.held.HoldingsReport
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.push.CoordinatorPush
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.utils.DownloadRemover
import dev.jdtech.jellyfin.utils.OfflineMode
import dev.jdtech.jellyfin.work.JrwiDownloadWorker
import dev.jdtech.jellyfin.work.LiveNotifier
import dev.jdtech.jellyfin.work.NewItemsWorker
import dev.jdtech.jellyfin.work.SyncWorker
import dev.jdtech.jellyfin.work.TaBotCheckWorker
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import timber.log.Timber

@HiltAndroidApp
class BaseApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var appPreferences: AppPreferences

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var jrwiDownloads: JrwiDownloads

    @Inject lateinit var liveNotifier: LiveNotifier

    @Inject lateinit var coordinatorPush: CoordinatorPush

    @Inject lateinit var downloadRemover: DownloadRemover

    @Inject lateinit var coordinatorAccount: CoordinatorAccount
    @Inject lateinit var holdingsReport: HoldingsReport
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
                liveNotifier.run()
            }
        }
        // Changes to downloaded copies, from the stream or a push, for as long as the app runs
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            HeldEvents.events.collect { event ->
                event.heldHandOver?.let { jrwiHandOvers.handedOver(listOf(it.itemId)) }
                event.heldTranscripts?.let { jrwiTranscripts.checkItems(it.itemIds) }
            }
        }

        scheduleUserDataSync(workManager)
        scheduleNewItemsCheck(workManager)
        scheduleTaBotCheck(workManager)
        // JRWI downloads waiting from before they had a queue go one at a time too
        JrwiDownloadWorker.moveToQueue(applicationContext, jrwiDownloads)
        // Turning the setting on or off takes effect right away
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(
            newItemsSettingListener
        )
    }

    @OptIn(ExperimentalCoilApi::class, ExperimentalTime::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { imageClient },
                        cacheStrategy = { CacheControlCacheStrategy() },
                    )
                )
                add(SvgDecoder.Factory())
            }
            .diskCachePolicy(
                if (appPreferences.getValue(appPreferences.imageCache)) CachePolicy.ENABLED
                else CachePolicy.DISABLED
            )
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(
                        appPreferences.getValue(appPreferences.imageCacheSize) * 1024L * 1024
                    )
                    .build()
            }
            .crossfade(true)
            .build()
    }

    // Images from TubeArchivist and the JRWI archiver need their API tokens
    private val imageClient by lazy {
        OkHttpClient.Builder()
            // Offline, only what's cached or on the phone shows
            .addInterceptor(OfflineMode.gate(this))
            .addInterceptor { chain ->
                val request = chain.request()
                val token =
                    tokenFor(
                        request.url,
                        appPreferences.tubeArchivistUrl,
                        appPreferences.tubeArchivistToken,
                    ) ?: tokenFor(request.url, appPreferences.jrwiUrl, appPreferences.jrwiToken)
                if (token != null) {
                    chain.proceed(
                        request.newBuilder().header("Authorization", "Token $token").build()
                    )
                } else {
                    chain.proceed(request)
                }
            }
            .build()
    }

    /** The token set for the server at [url]'s address, if it's that server. */
    private fun tokenFor(
        url: HttpUrl,
        address: Preference<String?>,
        token: Preference<String?>,
    ): String? {
        val base = appPreferences.getValue(address)?.trim()?.toHttpUrlOrNull() ?: return null
        val value =
            appPreferences.getValue(token)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val sameServer = url.host == base.host && url.port == base.port && url.scheme == base.scheme
        return value.takeIf { sameServer }
    }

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
