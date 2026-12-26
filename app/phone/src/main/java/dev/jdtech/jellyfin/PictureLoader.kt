package dev.jdtech.jellyfin

import android.content.Context
import android.net.Uri
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.network.CacheStrategy
import coil3.network.ConnectivityChecker
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.Options
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.thumbs.KeptPictures
import dev.jdtech.jellyfin.thumbs.PictureClient
import dev.jdtech.jellyfin.utils.OfflineMode
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.concurrent.thread
import okio.Path.Companion.toOkioPath

/** Makes the loader that every picture in the app comes through. */
class PictureLoader
@Inject
constructor(
    private val appPreferences: AppPreferences,
    private val client: PictureClient,
    private val keptPictures: KeptPictures,
    private val jrwiApi: JrwiApi,
) {
    @OptIn(ExperimentalCoilApi::class)
    fun create(context: Context): ImageLoader {
        val cacheDir = context.cacheDir.resolve("image_cache")
        val cached = appPreferences.getValue(appPreferences.imageCache)
        // Turned off, what it had goes too
        if (!cached) thread { cacheDir.deleteRecursively() }
        return ImageLoader.Builder(context)
            .components {
                add(PhonePictures(context, keptPictures))
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { client.http },
                        cacheStrategy = { ArchiveCacheStrategy(jrwiApi) },
                        // Offline, whatever is still cached shows, however old
                        connectivityChecker = {
                            val network = ConnectivityChecker(it)
                            ConnectivityChecker { !OfflineMode.isOn(context) && network.isOnline() }
                        },
                        // A picture shown in two places at once is fetched once
                        concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                    )
                )
                add(SvgDecoder.Factory())
            }
            .diskCachePolicy(if (cached) CachePolicy.ENABLED else CachePolicy.DISABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(
                        appPreferences.getValue(appPreferences.imageCacheSize) * BYTES_PER_MB
                    )
                    .build()
            }
            .crossfade(true)
            .build()
    }

    private companion object {
        const val BYTES_PER_MB = 1024L * 1024
    }
}

/** Where a Jellyfin download's pictures are in the app's files, as it names them. */
const val PHONE_PICTURES = "/images/"

/**
 * Finds the pictures kept on the phone: those of a Jellyfin download, which it names by their place
 * in the app's files, or where else [KeptPictures] knows of one when it isn't there, and
 * [KeptPictures]' copy of one that's asked of a server, in offline mode or when the server doesn't
 * give it.
 */
private class PhonePictures(private val context: Context, private val kept: KeptPictures) :
    Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val data = chain.request.data
        // As text too, as a video in the play queue or its menu has it
        val place =
            when (data) {
                is Uri -> data.path.orEmpty().takeIf { data.scheme == null }
                is String -> data.takeIf { it.startsWith(PHONE_PICTURES) }
                else -> null
            }
        if (place != null) {
            var result = chain.from(File(context.filesDir, place))
            for (url in kept.elsewhere(place)) {
                if (result !is ErrorResult) break
                val copy = kept.file(url)
                if (copy != null) result = chain.from(copy)
                else if (!OfflineMode.isOn(context)) result = chain.from(url)
            }
            return result
        }
        val copy = (data as? String ?: (data as? Uri)?.toString())?.let(kept::file)
        if (copy == null) return chain.proceed()
        if (OfflineMode.isOn(context)) return chain.from(copy)
        val result = chain.proceed()
        return if (result is ErrorResult) chain.from(copy) else result
    }

    private suspend fun Interceptor.Chain.from(data: Any): ImageResult =
        withRequest(request.newBuilder().data(data).build()).proceed()
}

/**
 * The archive's pictures never change at their address, but the archiver doesn't say so, nor that
 * one is still the same when it's asked: it sends it whole again. Those come from the cache without
 * asking. For the rest the server says how long a picture can be used, or whether it's changed.
 */
@OptIn(ExperimentalCoilApi::class)
private class ArchiveCacheStrategy(private val jrwiApi: JrwiApi) : CacheStrategy {
    private val asServed = CacheControlCacheStrategy()

    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): CacheStrategy.ReadResult {
        val archive = jrwiApi.baseUrl?.let { networkRequest.url.startsWith(it) } == true
        val age = System.currentTimeMillis() - cacheResponse.responseMillis
        return if (archive && cacheResponse.code == OK && age < ARCHIVE_KEPT_MS) {
            CacheStrategy.ReadResult(cacheResponse)
        } else {
            asServed.read(cacheResponse, networkRequest, options)
        }
    }

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult =
        asServed.write(cacheResponse, networkRequest, networkResponse, options)

    private companion object {
        const val OK = 200
        val ARCHIVE_KEPT_MS = TimeUnit.DAYS.toMillis(30)
    }
}
