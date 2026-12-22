package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.audio.averageColor
import dev.jdtech.jellyfin.presentation.jrwi.spreadBackground
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A channel's or show's downloads on the Downloads page as one card: its banner across the top with
 * its name, how many downloads it has and their size, and its downloads as rows under it, on the
 * banner's colour, so they read as the banner's own. Closed, it shows its first [collapsed] and how
 * many more there are; a tap on the banner or on that opens it.
 *
 * [color] is the card's colour; without one it's the surface's.
 */
@Composable
fun DownloadGroupCard(
    name: String,
    detail: String?,
    banner: Any?,
    color: Color?,
    expanded: Boolean,
    count: Int,
    first: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    bannerFit: Boolean = false,
    collapsed: Int = COLLAPSED_ROWS,
    rows: @Composable ColumnScope.(shown: Int) -> Unit,
) {
    val canExpand = count > collapsed
    val shown = if (expanded || !canExpand) count else collapsed
    val base = color ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val turn by
        animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
            label = "chevron",
        )
    val state =
        stringResource(if (expanded) CoreR.string.section_expanded else CoreR.string.section_folded)
    Box(
        modifier =
            modifier
                .padding(top = if (first) 0.dp else GROUP_GAP)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(base)
    ) {
        // The banner across the top, fading into the card's colour under the name
        if (banner != null) {
            AsyncImage(
                model = banner,
                contentDescription = null,
                contentScale = if (bannerFit) ContentScale.Fit else ContentScale.Crop,
                alignment = if (bannerFit) Alignment.CenterEnd else Alignment.Center,
                modifier =
                    Modifier.fillMaxWidth()
                        .height(BANNER_HEIGHT)
                        .then(if (bannerFit) Modifier.padding(8.dp) else Modifier),
            )
        }
        Box(
            Modifier.fillMaxWidth()
                .height(BANNER_HEIGHT)
                .background(
                    Brush.verticalGradient(
                        0f to base.copy(alpha = 0.25f),
                        0.55f to base.copy(alpha = 0.7f),
                        1f to base,
                    )
                )
        )
        Box(
            Modifier.fillMaxWidth()
                .height(BANNER_HEIGHT)
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 0.45f),
                        0.7f to Color.Transparent,
                    )
                )
        )
        Column(modifier = Modifier.animateContentSize(tween(FOLD_MILLIS))) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .semantics { if (canExpand) stateDescription = state }
                        .then(
                            if (canExpand) {
                                Modifier.clickable(role = Role.Button, onClick = onToggle)
                            } else {
                                Modifier
                            }
                        )
                        .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    detail?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
                if (canExpand) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_chevron_down),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.rotate(turn),
                    )
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 6.dp),
            ) {
                rows(shown)
            }
            if (canExpand && !expanded) {
                Text(
                    text =
                        pluralStringResource(
                            CoreR.plurals.section_more,
                            count - shown,
                            count - shown,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(onClick = onToggle)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            } else {
                Box(Modifier.height(6.dp))
            }
        }
    }
}

/**
 * One download in a [DownloadGroupCard]: its picture, its title and a line under it (its size and
 * length, say). [played] draws how far it was watched along the picture's foot, [watched] a tick;
 * [badges] go in the picture's corner, and [below] under the line, such as a download's bar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadGroupRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    picture: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    played: Float? = null,
    watched: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    badges: @Composable BoxScope.() -> Unit = {},
    below: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        DownloadPicture(
            picture = picture,
            played = played,
            watched = watched,
            badges = badges,
            modifier = Modifier.width(ROW_PICTURE_WIDTH),
        )
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            below()
        }
    }
}

/**
 * One download in a [DownloadGroupCard] as a tile of a grid: its picture as wide as the tile, with
 * [label] (its size and length, say) in the picture's corner, and its title under it.
 */
@Composable
fun DownloadGroupTile(
    title: String,
    label: String?,
    onClick: () -> Unit,
    picture: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    played: Float? = null,
    watched: Boolean = false,
) {
    Column(
        modifier =
            modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(4.dp)
    ) {
        DownloadPicture(
            picture = picture,
            played = played,
            watched = watched,
            badges = {
                label?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        modifier =
                            Modifier.align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp, bottom = 2.dp),
        )
    }
}

/**
 * A download's picture, 16:9, with a tick when [watched] or how far it was watched along its foot,
 * and [badges] over it.
 */
@Composable
private fun DownloadPicture(
    picture: @Composable (Modifier) -> Unit,
    played: Float?,
    watched: Boolean,
    badges: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.3f))
    ) {
        picture(Modifier.fillMaxSize())
        badges()
        if (watched) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        if (played != null && played > 0f && !watched) {
            Box(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth(played.coerceIn(0f, 1f))
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

// Each banner's colour, by what was loaded, found once while the app runs
private val bannerColors = mutableStateMapOf<String, Color>()

/**
 * The colour of the picture [banner], deepened so white text reads on it, as a JRWI show's band
 * takes its picture's; null until it's found, or for no picture.
 */
@Composable
fun rememberBannerColor(banner: Any?): Color? {
    val context = LocalContext.current
    val key = banner?.toString() ?: return null
    LaunchedEffect(key) {
        if (bannerColors[key] != null) return@LaunchedEffect
        val found =
            withContext(Dispatchers.IO) {
                try {
                    val request =
                        ImageRequest.Builder(context)
                            .data(banner)
                            .size(BANNER_COLOR_SAMPLE)
                            .allowHardware(false)
                            .build()
                    (SingletonImageLoader.get(context).execute(request) as? SuccessResult)
                        ?.image
                        ?.let { averageColor(it.toBitmap()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        if (found != null) bannerColors[key] = spreadBackground(found)
    }
    return bannerColors[key]
}

/** How many of a group's downloads show while it's closed. */
const val COLLAPSED_ROWS = 3

private val BANNER_HEIGHT = 110.dp
private val ROW_PICTURE_WIDTH = 112.dp
// More room between two groups than inside one, so each reads as one
private val GROUP_GAP = 20.dp
private const val BANNER_COLOR_SAMPLE = 64
