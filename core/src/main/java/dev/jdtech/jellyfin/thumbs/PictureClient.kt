package dev.jdtech.jellyfin.thumbs

import android.content.Context
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.utils.OfflineMode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

/** How much of a picture has come in, of how much there is. */
data class PictureProgress(val bytes: Long, val total: Long)

/**
 * Fetches pictures from the servers: with TubeArchivist's and the JRWI archiver's tokens for their
 * own addresses, which don't give any without, and nothing at all in offline mode.
 */
class PictureClient(private val context: Context, private val appPreferences: AppPreferences) {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(OfflineMode.gate(context))
            .addInterceptor(::withToken)
            .addInterceptor(::patiently)
            .addInterceptor(::followed)
            .build()
    }

    private val _progress = MutableStateFlow<Map<String, PictureProgress>>(emptyMap())

    /** The large pictures coming in now, by address, for a page that waits for one. */
    val progress: StateFlow<Map<String, PictureProgress>> = _progress.asStateFlow()

    private fun withToken(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token =
            tokenFor(
                request.url,
                appPreferences.tubeArchivistUrl,
                appPreferences.tubeArchivistToken,
            ) ?: tokenFor(request.url, appPreferences.jrwiUrl, appPreferences.jrwiToken)
        return chain.proceed(
            if (token == null) request
            else request.newBuilder().header("Authorization", "Token $token").build()
        )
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

    /**
     * Waits longer for a page of a PDF, which the archiver draws as it's asked for, two at a time:
     * a heavy one after a few others takes longer than the 10 seconds a picture gets to begin.
     */
    private fun patiently(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val drawn = request.url.encodedPath.contains(DRAWN_PATH)
        return (if (drawn) chain.withReadTimeout(DRAWN_WAIT_SECONDS, TimeUnit.SECONDS) else chain)
            .proceed(request)
    }

    /** Tells [progress] of a large picture as it's read. */
    private fun followed(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val total = response.body.contentLength()
        if (!response.isSuccessful || total < LARGE_BYTES) return response
        val address = chain.request().url.toString()
        return response
            .newBuilder()
            .body(
                FollowedBody(response.body) { bytes ->
                    _progress.update {
                        if (bytes == null) it - address
                        else it + (address to PictureProgress(bytes, total))
                    }
                }
            )
            .build()
    }

    /**
     * [body], with how much of it was read given to [onRead] every so often, and null at its end.
     */
    private class FollowedBody(
        private val body: ResponseBody,
        private val onRead: (Long?) -> Unit,
    ) : ResponseBody() {
        private val followed: BufferedSource by lazy {
            object : ForwardingSource(body.source()) {
                    private var read = 0L
                    private var told = 0L

                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val count = super.read(sink, byteCount)
                        if (count > 0) read += count
                        if (read - told >= TELL_EVERY_BYTES) {
                            told = read
                            onRead(read)
                        }
                        return count
                    }

                    override fun close() {
                        onRead(null)
                        super.close()
                    }
                }
                .buffer()
        }

        override fun contentType(): MediaType? = body.contentType()

        override fun contentLength(): Long = body.contentLength()

        override fun source(): BufferedSource = followed
    }

    private companion object {
        // Smaller ones are in before there's anything to tell
        const val LARGE_BYTES = 1024L * 1024
        const val TELL_EVERY_BYTES = 128L * 1024
        const val DRAWN_PATH = "/api/preview/"
        const val DRAWN_WAIT_SECONDS = 60
    }
}
