package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import android.os.SystemClock
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelSize
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import timber.log.Timber

/**
 * How many subscribers TubeArchivist's channels have, as the media coordinator knows: YouTube's own
 * count, which it reads once a day (contract v0.21), where TubeArchivist's is from when it last
 * refreshed the channel. Kept on the phone, so they show at once and without a connection. Which of
 * the two the pages show is a setting ([AppPreferences.coordinatorSubscribers]).
 */
class TaSubscriberCounts(
    context: Context,
    private val coordinatorApi: CoordinatorApi,
    appPreferences: AppPreferences,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val kept = MutableStateFlow<Map<String, Long>?>(null)
    @Volatile private var readAt: Long? = null

    // The coordinator's address, while its counts are the ones to show
    private val source: Flow<String?> =
        combine(
                appPreferences.observe(appPreferences.coordinatorSubscribers),
                appPreferences.observe(appPreferences.coordinatorUrl),
            ) { wanted, url ->
                url?.takeIf { wanted && it.isNotBlank() }
            }
            .distinctUntilChanged()

    /**
     * The coordinator's counts, by channel ID, for the pages to show. A channel that isn't in them
     * has TubeArchivist's own, as every one has while the setting or no coordinator says so.
     */
    val counts: Flow<Map<String, Long>> =
        combine(source, kept) { source, kept -> kept.takeIf { source != null }.orEmpty() }
            .onStart { if (kept.value == null) kept.compareAndSet(null, read()) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    /** Keeps them up to date for as long as this runs, while they're the ones to show. */
    suspend fun follow() {
        source.collectLatest { source ->
            while (source != null) {
                val age = readAt?.let { SystemClock.elapsedRealtime() - it }
                if (age == null || age >= EVERY_MS) refresh()
                delay(EVERY_MS)
            }
        }
    }

    private suspend fun refresh() {
        try {
            if (!coordinatorApi.isConfigured) return
            if (!coordinatorApi.has(CoordinatorFeature.CHANNEL_SIZES)) return
            take(coordinatorApi.getChannelSizes(sort = "size", order = "desc").channels)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "The coordinator couldn't give the subscriber counts")
        }
    }

    /** Takes the counts from the coordinator's list of every channel, as whoever asked it got. */
    fun take(channels: List<CoordinatorChannelSize>) {
        val counts = buildMap {
            channels.forEach { c -> c.subscribers?.let { put(c.channelId, it) } }
        }
        readAt = SystemClock.elapsedRealtime()
        if (counts == kept.value) return
        kept.value = counts
        val edit = prefs.edit().clear()
        counts.forEach { (channelId, count) -> edit.putLong(channelId, count) }
        edit.apply()
    }

    private fun read(): Map<String, Long> = buildMap {
        prefs.all.forEach { (channelId, count) -> if (count is Long) put(channelId, count) }
    }

    private companion object {
        const val PREFS_NAME = "ta_subscriber_counts"
        const val EVERY_MS = 60 * 60_000L
    }
}
