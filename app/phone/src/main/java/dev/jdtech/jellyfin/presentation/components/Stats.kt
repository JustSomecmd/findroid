package dev.jdtech.jellyfin.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.util.Locale

// What both servers' numbers are drawn with, on Home's server side of either tab

/**
 * An archive's main numbers, at the top of its page as [MediaHero] is on Home's own side:
 * [overline] names the archive, [headline] says how much is in it, [details] go under that, and the
 * bar is the share that was watched, with the time [left]. In the picture's place is the accent,
 * with the archive's [icon] large and faint in it.
 */
@Composable
fun StatsHero(
    @DrawableRes icon: Int,
    overline: String,
    headline: String,
    details: List<String>,
    watchedShare: Double?,
    left: String?,
    modifier: Modifier = Modifier,
) {
    // The accent itself: on the server side the main colors take its place
    val accent = MaterialTheme.colorScheme.inversePrimary
    HomeHero(
        picture = { pictureModifier ->
            Box(
                modifier =
                    pictureModifier
                        .clipToBounds()
                        .background(Color.Black.copy(alpha = 0.23f).compositeOver(accent))
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.3f),
                    modifier =
                        Modifier.align(Alignment.TopEnd)
                            .offset(x = 34.dp, y = (-28).dp)
                            .requiredSize(230.dp),
                )
            }
        },
        kicker = overline,
        title = headline,
        subtitle = details.joinToString(" · "),
        progress = watchedShare?.toFloat(),
        progressText = left?.let { stringResource(CoreR.string.hero_left, it) },
        modifier = modifier,
        accent = accent,
        // There's nothing to see in it, so sideways it stays a band with the numbers under it
        textOver = false,
        tallest = 240.dp,
    )
}

/** A number's name, with a detail under it, and the number on the right. A tap opens it. */
@Composable
fun StatLine(
    label: String,
    value: String,
    detail: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick)
                    } else {
                        Modifier
                    }
                )
                .padding(vertical = 6.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** A rounded bar filled to [fraction]. */
@Composable
fun StatBar(
    fraction: Float,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .clip(LocalPillShape.current)
                .background(trackColor)
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(LocalPillShape.current)
                    .background(color)
        )
    }
}

/** 0.2612 as 26.1. */
fun formatPercent(fraction: Double): String =
    String.format(Locale.getDefault(), "%.1f", fraction * 100)
