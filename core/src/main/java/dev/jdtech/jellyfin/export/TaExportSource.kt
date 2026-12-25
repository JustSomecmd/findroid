package dev.jdtech.jellyfin.export

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** TubeArchivist answered with an error. */
class TaHttpException(val code: Int) : IOException("TubeArchivist answered with error $code") {
    /** It may answer when asked again. */
    val passing: Boolean
        get() = code == 408 || code == 429 || code >= 500

    /** The token isn't taken, so nothing else will work either. */
    val refused: Boolean
        get() = code == 401 || code == 403
}

/**
 * TubeArchivist as the export reads it: its answers as they come, with every field, rather than
 * only those the app knows.
 */
class TaExportSource(
    private val client: OkHttpClient,
    baseUrl: String,
    private val authHeader: String,
) {
    private val base: HttpUrl =
        "${baseUrl.trimEnd('/')}/".toHttpUrlOrNull()
            ?: throw IOException("Invalid TubeArchivist address")

    private val json = Json { isLenient = true }

    suspend fun json(path: String, vararg query: Pair<String, String>): JsonElement =
        withContext(Dispatchers.IO) {
            val url =
                (base.resolve(path) ?: throw IOException("Invalid address $path"))
                    .newBuilder()
                    .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
                    .build()
            client.newCall(request(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw TaHttpException(response.code)
                try {
                    json.parseToJsonElement(response.body.string())
                } catch (e: IllegalArgumentException) {
                    throw IOException("TubeArchivist's answer to $path can't be read", e)
                }
            }
        }

    /** Asks for the file at [path], as TubeArchivist gives it, with [headers]. */
    fun open(path: String, headers: Map<String, String>): Response {
        val url = base.resolve(path) ?: throw IOException("Invalid address $path")
        val request = request(url)
        // Compressed answers would make the offsets for going on meaningless
        request.header("Accept-Encoding", "identity")
        headers.forEach { (name, value) -> request.header(name, value) }
        return client.newCall(request.build()).execute()
    }

    private fun request(url: HttpUrl): Request.Builder {
        val request = Request.Builder().url(url)
        // The token is for TubeArchivist alone, should a picture be somewhere else
        if (url.host == base.host && url.port == base.port) {
            request.header("Authorization", authHeader)
        }
        return request
    }
}
