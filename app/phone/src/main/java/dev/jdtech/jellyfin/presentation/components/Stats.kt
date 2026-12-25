package dev.jdtech.jellyfin.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.isWideLayout
import java.util.Locale

// What both servers' numbers are drawn with, on Home's server side of either tab

/**
 * An archive's main numbers, in a card at the top of its page: [overline] names the archive and its
 * server's version, [headline] says how much is in it, and [stats] are the [HeroStat]s under that,
 * with a bar for the share that was watched. [icon] is drawn large and faint behind them.
 */
@Composable
fun StatsHero(
    @DrawableRes icon: Int,
    overline: String,
    headline: String,
    watchedShare: Double?,
    stats: @Composable () -> Unit,
) {
    // The accent itself: on the server side the main colors take its place
    val accent = MaterialTheme.colorScheme.inversePrimary
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(top = MaterialTheme.spacings.small)
    ) {
        // The whole width on a phone. Wider screens are split in two or three, and the card is as
        // tall as a picture in one part, and as wide as two of three
        val spacing = MaterialTheme.spacings.medium
        val parts =
            when {
                maxWidth >= 840.dp -> 3
                maxWidth >= 600.dp -> if (isWideLayout()) 3 else 2
                else -> 1
            }
        val partWidth = (maxWidth - spacing * (parts - 1)) / parts
        Box(
            modifier =
                Modifier.width(if (parts == 3) partWidth * 2 + spacing else partWidth)
                    .height(partWidth / 1.77f)
                    .clip(MaterialTheme.shapes.large)
                    .background(accent)
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.22f),
                modifier =
                    Modifier.size(150.dp).align(Alignment.TopEnd).offset(x = 30.dp, y = (-24).dp),
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(brush = Brush.verticalGradient(colorStops = HERO_SHADE))
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            horizontal = MaterialTheme.spacings.default,
                            vertical = MaterialTheme.spacings.medium,
                        )
                        .align(Alignment.BottomStart),
            ) {
                Text(
                    text = overline,
                    color = Color.LightGray,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = headline,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium)
                ) {
                    stats()
                }
                watchedShare?.let { share ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatBar(
                            fraction = share.toFloat(),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(
                            text =
                                stringResource(
                                    CoreR.string.ta_stats_watched_share,
                                    formatPercent(share),
                                ),
                            color = Color.LightGray,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

// Darker towards the text at the bottom
private val HERO_SHADE =
    arrayOf(
        0.0f to Color.Black.copy(alpha = 0.25f),
        0.5f to Color.Black.copy(alpha = 0.5f),
        1f to Color.Black.copy(alpha = 0.65f),
    )

/**
 * One of the numbers in a [StatsHero], with its icon; [label] says what it is to screen readers.
 */
@Composable
fun HeroStat(@DrawableRes icon: Int, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(text = value, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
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
