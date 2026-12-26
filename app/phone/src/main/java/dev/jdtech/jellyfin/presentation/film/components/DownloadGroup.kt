package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.jrwi.spreadBackground
import dev.jdtech.jellyfin.presentation.theme.SharedShapes
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.isWideLayout
import dev.jdtech.jellyfin.presentation.utils.pictureColor

/**
 * A channel's or show's downloads on the Downloads page (D of its mockups): its banner across the
 * whole page as it is, then its name with how many downloads it has and their size, on the page's
 * own background. A tap opens its downloads as a list under it, the first [atFirst] of them until
 * [onShowAll].
 *
 * [color] holds the banner's place while it loads, and is behind one that's shown whole
 * ([bannerFit]). Without a [banner] there's only the name.
 */
@Composable
fun DownloadGroup(
    name: String,
    detail: String?,
    banner: Any?,
    color: Color?,
    expanded: Boolean,
    count: Int,
    atFirst: Int,
    showAll: Boolean,
    onToggle: () -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
    bannerFit: Boolean = false,
    rows: @Composable ColumnScope.(shown: Int) -> Unit,
) {
    // Not "4 of 5, 1 more", which takes the room of the one left out
    val shown = if (showAll || count <= atFirst + 1) count else atFirst
    val turn by
        animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
            label = "chevron",
        )
    val state =
        stringResource(if (expanded) CoreR.string.section_expanded else CoreR.string.section_folded)
    Column(modifier = modifier.fillMaxWidth().animateContentSize(tween(FOLD_MILLIS))) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics {
                        heading()
                        stateDescription = state
                    }
        ) {
            if (banner != null) {
                AsyncImage(
                    model = banner,
                    contentDescription = null,
                    contentScale = if (bannerFit) ContentScale.Fit else ContentScale.Crop,
                    modifier =
                        Modifier.fillMaxWidth()
                            .then(
                                if (isWideLayout()) Modifier.height(WIDE_BANNER_HEIGHT)
                                else Modifier.aspectRatio(BANNER_RATIO)
                            )
                            .background(color ?: MaterialTheme.colorScheme.surfaceContainerHigh)
                            .then(if (bannerFit) Modifier.padding(8.dp) else Modifier),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = MaterialTheme.spacings.medium, vertical = 10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    detail?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    painter = painterResource(CoreR.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp).rotate(turn),
                )
            }
        }
        if (expanded) {
            rows(shown)
            if (shown < count) {
                Text(
                    text =
                        pluralStringResource(
                            CoreR.plurals.section_more,
                            count - shown,
                            count - shown,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Button, onClick = onShowAll)
                            .padding(horizontal = MaterialTheme.spacings.medium, vertical = 14.dp),
                )
            }
            Box(Modifier.height(MaterialTheme.spacings.small))
        }
    }
}

/**
 * One download in a [DownloadGroup]: its picture with [length] in the corner, its title with
 * [detail], such as its size, under it, and its menu's button ([menu]). [played] draws how far it
 * was watched along the picture's foot, [watched] a tick; [badges] go over the picture too. Holding
 * it does [onLongClick], which is to open the same menu.
 */
@Composable
fun DownloadRow(
    title: String,
    detail: String?,
    length: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    picture: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    played: Float? = null,
    watched: Boolean = false,
    badges: @Composable BoxScope.() -> Unit = {},
    menu: @Composable () -> Unit = {},
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClickLabel = stringResource(CoreR.string.video_menu),
                    onLongClick = onLongClick,
                )
                .padding(start = MaterialTheme.spacings.medium, end = 4.dp)
                .padding(vertical = 8.dp)
    ) {
        DownloadPicture(
            picture = picture,
            played = played,
            watched = watched,
            badges = {
                badges()
                length?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        modifier =
                            Modifier.align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(SharedShapes.Label)
                                .background(Color.Black.copy(alpha = 0.75f))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            },
            modifier = Modifier.width(PICTURE_WIDTH),
        )
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        menu()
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
                .clip(SharedShapes.TilePicture)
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
                        .clip(CircleShape)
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
 * The colour of the picture [banner], which holds its place while it loads, or when it can't; null
 * until it's found, or for no picture.
 */
@Composable
fun rememberBannerColor(banner: Any?): Color? {
    val context = LocalContext.current
    val key = banner?.toString() ?: return null
    LaunchedEffect(key) {
        if (bannerColors[key] != null) return@LaunchedEffect
        context.pictureColor(banner)?.let { bannerColors[key] = spreadBackground(it) }
    }
    return bannerColors[key]
}

/** How long a group takes to open or close. */
const val FOLD_MILLIS = 450

// Near YouTube's own banners, which are about 6:1, so little of one is cut off
private const val BANNER_RATIO = 5f
private val WIDE_BANNER_HEIGHT = 120.dp
private val PICTURE_WIDTH = 136.dp
