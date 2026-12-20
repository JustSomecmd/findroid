package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * A folding section's heading: [name] with [detail] under it, such as how many downloads there are,
 * and a chevron that turns as it opens. Tapping it opens or folds the section when it has more than
 * a row ([canExpand]). With a [banner], the name sits over the picture across the width, darkened
 * at the start so it reads; with [bannerFit], as for a logo, the picture is shown whole. Without
 * one, it's a plain heading with a line under it, as the Downloads page had.
 */
@Composable
fun FoldingSectionHeader(
    name: String,
    detail: String?,
    expanded: Boolean,
    canExpand: Boolean,
    first: Boolean,
    onToggle: () -> Unit,
    banner: Any? = null,
    bannerFit: Boolean = false,
    bannerHeight: Dp = 72.dp,
) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val state =
        stringResource(if (expanded) CoreR.string.section_expanded else CoreR.string.section_folded)
    val toggle =
        Modifier.semantics { if (canExpand) stateDescription = state }
            .then(
                if (canExpand) Modifier.clickable(role = Role.Button, onClick = onToggle)
                else Modifier
            )
    val top = Modifier.padding(top = if (first) 0.dp else MaterialTheme.spacings.medium)
    if (banner != null) {
        Box(
            modifier =
                top.fillMaxWidth()
                    .height(bannerHeight)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .then(toggle)
        ) {
            AsyncImage(
                model = banner,
                contentDescription = null,
                contentScale = if (bannerFit) ContentScale.Fit else ContentScale.Crop,
                alignment = if (bannerFit) Alignment.CenterEnd else Alignment.Center,
                modifier =
                    Modifier.fillMaxSize()
                        .then(
                            if (bannerFit) Modifier.padding(MaterialTheme.spacings.small)
                            else Modifier
                        ),
            )
            Box(
                Modifier.fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.75f),
                            0.7f to Color.Black.copy(alpha = 0.25f),
                            1f to Color.Black.copy(alpha = 0.45f),
                        )
                    )
            )
            HeaderText(
                name = name,
                detail = detail,
                color = Color.White,
                turn = turn,
                canExpand = canExpand,
                modifier =
                    Modifier.align(Alignment.CenterStart)
                        .padding(horizontal = MaterialTheme.spacings.medium),
            )
        }
    } else {
        Column(modifier = top.then(toggle)) {
            HeaderText(
                name = name,
                detail = detail,
                color = MaterialTheme.colorScheme.onSurface,
                turn = turn,
                canExpand = canExpand,
            )
            HorizontalDivider(modifier = Modifier.padding(top = MaterialTheme.spacings.small))
        }
    }
}

@Composable
private fun HeaderText(
    name: String,
    detail: String?,
    color: Color,
    turn: Float,
    canExpand: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = color,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    color = color.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canExpand) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_chevron_down),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp).rotate(turn),
            )
        }
    }
}

/**
 * How many cards fit in a row of the Downloads grid at [width], as its columns work it out (at
 * least 160 dp each, at least two), with [padding] on each side and [spacing] between.
 */
fun downloadsRowSize(width: Dp, padding: Dp, spacing: Dp): Int {
    val available = width - padding * 2
    return maxOf(((available + spacing) / (160.dp + spacing)).toInt(), 2)
}

/**
 * The top of a folded section's next card, under the row it shows: [content] drawn at its full
 * height, cut to [PEEK_HEIGHT] and faded out downwards to whatever is behind it, so there's plainly
 * more below. A tap opens the section, rather than the card.
 */
@Composable
fun FoldingPeek(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(PEEK_HEIGHT)
                .clipToBounds()
                // Faded by its own alpha, so the page's background (and the JRWI pattern) shows
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth().wrapContentHeight(align = Alignment.Top, unbounded = true)
        ) {
            content()
        }
        // Over the card, so a tap opens the section
        Box(
            modifier =
                Modifier.matchParentSize()
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = onOpen,
                    )
                    .clearAndSetSemantics {}
        )
    }
}

/** "3 more", under a folded section's peeking cards, opening it. */
@Composable
fun FoldingMore(
    hidden: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    // The grid's gap above it, taken back
    gap: Dp = 0.dp,
) {
    val text = pluralStringResource(CoreR.plurals.section_more, hidden, hidden)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier =
            modifier
                .fillMaxWidth()
                // Under the peek, up into the grid's gap above it, so the peek, it and the next
                // group sit close together. A row of no height drew without its text, so it keeps
                // its own height less the gap
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val up = gap.roundToPx().coerceAtMost(placeable.height)
                    layout(placeable.width, placeable.height - up) { placeable.place(0, -up) }
                }
                .height(32.dp)
                .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Icon(
            painter = painterResource(CoreR.drawable.ic_chevron_down),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** How much of a folded section's next row shows under the row it shows. */
val PEEK_HEIGHT = 44.dp
