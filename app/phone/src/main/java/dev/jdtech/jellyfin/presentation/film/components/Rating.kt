package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings

/** Jellyfin's rating of a movie, show or episode, out of ten, behind a star. */
@Composable
fun Rating(rating: Float) {
    Row(verticalAlignment = Alignment.Bottom) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_star),
            contentDescription = null,
            tint = Color(0xFFF2C94C),
        )
        Spacer(Modifier.width(MaterialTheme.spacings.extraSmall))
        Text(text = "%.1f".format(rating), style = MaterialTheme.typography.bodyMedium)
    }
}
