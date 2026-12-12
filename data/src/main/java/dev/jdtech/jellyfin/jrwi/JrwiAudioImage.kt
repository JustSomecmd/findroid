package dev.jdtech.jellyfin.jrwi

import java.io.InputStream

/**
 * The archived picture at [path], to keep on the phone: its bytes, or null when the archiver didn't
 * give it. Blocks; the caller closes the stream.
 */
fun JrwiApi.openImage(path: String): InputStream? {
    val response = openFile(path)
    if (!response.isSuccessful) {
        response.close()
        return null
    }
    return response.body.byteStream()
}
