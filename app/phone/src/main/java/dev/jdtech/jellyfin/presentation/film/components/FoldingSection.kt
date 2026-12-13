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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
