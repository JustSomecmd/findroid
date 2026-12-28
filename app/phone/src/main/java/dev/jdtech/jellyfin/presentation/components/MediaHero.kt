package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.isWideLayout

/**
 * The top of TubeArchivist's and JRWI's Home (option A of the Home mockups): the first of Continue
 * watching across the full width, its picture fading into the page, with a small line saying where
 * it came from, the title, the channel or show, how far it got and the time left, and Resume (or
 * Play) and Details. [picture] draws the picture into the modifier it's given, as each server loads
 * its own; a tap anywhere else does [onOpen], or what [clicks] has it do.
 *
 * With a [fadeColor] the picture fades to that, and only its very edge goes see-through, for a page
 * with a pattern under it. Without one all of the fade is see-through.
 */
@Composable
fun MediaHero(
    picture: @Composable (Modifier) -> Unit,
    kicker: String,
    title: String,
    subtitle: String?,
    progress: Float?,
    timeLeft: String?,
    started: Boolean,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    onAccent: Color = MaterialTheme.colorScheme.onPrimary,
    // The buttons' corners: Material's pills, or the square ones of the JRWI pages
    buttonShape: Shape = ButtonDefaults.shape,
    fadeColor: Color? = null,
    clicks: Modifier = Modifier.clickable(onClick = onOpen),
) {
    HomeHero(
        picture = picture,
        kicker = kicker,
        title = title,
        subtitle = subtitle,
        progress = progress,
        progressText = timeLeft?.let { stringResource(CoreR.string.hero_left, it) },
        modifier = modifier.then(clicks),
        accent = accent,
        fadeColor = fadeColor,
    ) {
        Button(
            onClick = onPlay,
            shape = buttonShape,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = onAccent,
                ),
            modifier = Modifier.weight(1f).height(48.dp),
        ) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_play),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text =
                    stringResource(if (started) CoreR.string.hero_resume else CoreR.string.play),
                modifier = Modifier.padding(start = MaterialTheme.spacings.small),
            )
        }
        OutlinedButton(
            onClick = onOpen,
            shape = buttonShape,
            modifier = Modifier.height(48.dp),
        ) {
            Text(text = stringResource(CoreR.string.hero_details))
        }
    }
}

/**
 * How the top of every Home is laid out, on the phone's side ([MediaHero]) and the server's
 * ([StatsHero]): a picture across the full width that fades into the page, with the small line at
 * its foot and the title, a quiet line, a bar with [progressText] and the [buttons] under it.
 *
 * Sideways, with [textOver], the picture is as tall as the screen and all of that lies over it. No
 * picture is taller than [tallest].
 */
@Composable
fun HomeHero(
    picture: @Composable (Modifier) -> Unit,
    kicker: String,
    title: String,
    subtitle: String?,
    progress: Float?,
    progressText: String?,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    fadeColor: Color? = null,
    textOver: Boolean = isWideLayout(),
    tallest: Dp = 420.dp,
    buttons: (@Composable RowScope.() -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // 16:9 across the width
        val pictureHeight = min(maxWidth * 9f / 16f, tallest)
        // Only the small line is over the picture, at its foot, so the rest of it shows
        val textTop = if (textOver) pictureHeight * 0.62f else pictureHeight - KICKER_OVERLAP
        picture(
            Modifier.fillMaxWidth()
                .height(pictureHeight)
                .then(
                    if (fadeColor != null) Modifier.fadeTo(fadeColor, textOver)
                    else Modifier.fadeOut(if (textOver) WIDE_FADE else FADE)
                )
        )
        Column(
            modifier =
                Modifier.padding(horizontal = MaterialTheme.spacings.medium)
                    .widthIn(max = 560.dp)
                    .padding(bottom = MaterialTheme.spacings.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            // The text starts over the faded part of the picture
            Spacer(Modifier.height(textTop))
            Text(
                text = kicker.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                ) {
                    HeroProgress(
                        progress = progress,
                        accent = accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (progressText != null) {
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (buttons != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.padding(top = MaterialTheme.spacings.extraSmall),
                    content = buttons,
                )
            }
        }
    }
}

// How much of the picture shows on the way down. Eased at both ends, so it has no edge where the
// fade starts or where the picture ends. Sideways it starts higher, as the text lies over it
private val FADE = fade(from = 2f / 3)
private val WIDE_FADE = fade(from = 0.3f)

// Only the edge of a picture that fades to a colour, about 16 dp of it upright
private val EDGE = fade(from = 0.93f, end = 1f)

private fun fade(from: Float, end: Float = FADE_END): Array<Pair<Float, Color>> =
    Array(FADE_STEPS + 1) { i ->
        val at = i / FADE_STEPS.toFloat()
        val gone = at * at * (3 - 2 * at)
        // Gone a little above the foot
        from + (end - from) * at to Color.Black.copy(alpha = 1f - gone)
    }

private const val FADE_STEPS = 12
private const val FADE_END = 0.97f

/**
 * Fades what it's on to [color] on the way down, and takes the colour's own edge away against the
 * page.
 */
private fun Modifier.fadeTo(color: Color, wide: Boolean): Modifier =
    fadeOut(EDGE).drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(
                (if (wide) 0.45f else 0.65f) to color.copy(alpha = 0f),
                (if (wide) 0.8f else 0.9f) to color.copy(alpha = 0.85f),
                1f to color,
            )
        )
    }

/**
 * Makes what it's on see-through on the way down, by [stops]. The page itself shows through, with
 * JRWI's pattern and glow, where a fade to the page's plain colour would end in an edge.
 */
private fun Modifier.fadeOut(stops: Array<Pair<Float, Color>>): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}
    .drawWithContent {
        drawContent()
        drawRect(brush = Brush.verticalGradient(*stops), blendMode = BlendMode.DstIn)
    }

// How far above the picture's foot the text starts: the small line's height and the gap over it
private val KICKER_OVERLAP = 28.dp

@Composable
private fun HeroProgress(progress: Float, accent: Color, modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(accent)
        )
    }
}

/** "22 min", or "1 h 10 min" from an hour, for [seconds] still to go. */
fun heroTimeLeft(seconds: Double): String {
    val minutes = kotlin.math.ceil(seconds.coerceAtLeast(0.0) / 60).toInt().coerceAtLeast(1)
    val hours = minutes / 60
    return if (hours > 0) "$hours h ${minutes % 60} min" else "$minutes min"
}

/**
 * Lets the hero run past a list's own padding: [horizontal] on each side, and [top] up to the bar
 * above it.
 */
fun Modifier.heroBleed(horizontal: Dp, top: Dp): Modifier = layout { measurable, constraints ->
    val extra = (horizontal * 2).roundToPx()
    val up = top.roundToPx()
    val wide =
        constraints.copy(
            minWidth = (constraints.minWidth + extra).coerceAtLeast(0),
            maxWidth = constraints.maxWidth + extra,
        )
    val placeable = measurable.measure(wide)
    layout(constraints.maxWidth, (placeable.height - up).coerceAtLeast(0)) {
        placeable.place(-horizontal.roundToPx(), -up)
    }
}
