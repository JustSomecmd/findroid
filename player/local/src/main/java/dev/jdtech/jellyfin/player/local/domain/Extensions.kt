package dev.jdtech.jellyfin.player.local.domain

import android.os.Build
import androidx.media3.common.Tracks
import java.util.Locale

/** What each track is called: its own name, its language and its format, as far as it has them. */
fun List<Tracks.Group>.getTrackNames(): List<String> = map { group ->
    val format = group.mediaTrackGroup.getFormat(0)
    val language =
        format.language?.let {
            val code = it.split("-").last()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                Locale.of(code).displayLanguage
            } else {
                @Suppress("DEPRECATION") Locale(code).displayLanguage
            }
        }
    listOfNotNull(format.label, language, format.codecs).joinToString(separator = " - ")
}
