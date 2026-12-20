package dev.jdtech.jellyfin.thumbs

import java.io.IOException
import okhttp3.ResponseBody

/** A picture larger than this is refused rather than read into memory. */
internal const val MAX_PICTURE_BYTES = 20L * 1024 * 1024

/** The body's bytes, or an IOException when there are more than [max]. */
internal fun ResponseBody.bytesAtMost(max: Long = MAX_PICTURE_BYTES): ByteArray {
    if (contentLength() > max) throw IOException("Too large: ${contentLength()} bytes")
    val source = source()
    // True when at least max + 1 bytes came in before the end
    if (source.request(max + 1)) throw IOException("Too large: over $max bytes")
    return source.readByteArray()
}
