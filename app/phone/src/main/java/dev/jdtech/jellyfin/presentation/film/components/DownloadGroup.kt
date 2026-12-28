package dev.jdtech.jellyfin.presentation.film.components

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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.components.PictureLabelShade
import dev.jdtech.jellyfin.presentation.components.PictureProgress
import dev.jdtech.jellyfin.presentation.jrwi.spreadBackground
import dev.jdtech.jellyfin.presentation.theme.SharedShapes
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.isWideLayout
import dev.jdtech.jellyfin.presentation.utils.pictureColor

/**
 * A channel's or show's downloads on the Downloads page, as a card: its banner, its name with how
 * many downloads it has and their size, and the first [atFirst] of them as a list. When it has
 * more, a line at the foot and an arrow beside the name open and fold the rest. A tap on the banner
 * or the name does [onOpen], which goes to the channel's or show's page, or without one is as the
 * arrow.
 *
 * Without a [cardColor] the card is plain, with the banner as it is over the name (mockup I). With
 * one the banner fades into it behind the name (mockup J), and the text is white.
 *
 * [bannerColor] holds the banner's place while it loads. A banner that's [bannerFit] is shown
 * whole, above the name.
 */
@Composable
fun DownloadGroup(
    name: String,
    detail: String?,
    banner: Any?,
    bannerColor: Color?,
    fold: GroupFold,
    count: Int,
    atFirst: Int,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    cardColor: Color? = null,
    bannerFit: Boolean = false,
    rows: @Composable (shown: IntRange) -> Unit,
) {
    val canOpen = canFold(count, atFirst)
    val card =
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(cardColor ?: MaterialTheme.colorScheme.surfaceContainerHigh)
    val onHeader = onOpen ?: onToggle.takeIf { canOpen }
    val content: @Composable ColumnScope.() -> Unit = {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .then(
                        if (onHeader != null)
                            Modifier.clickable(role = Role.Button, onClick = onHeader)
                        else Modifier
                    )
                    .semantics { heading() }
        ) {
            if (banner != null && cardColor == null) {
                Banner(
                    banner,
                    bannerFit,
                    Modifier.bannerSize(BANNER_RATIO, WIDE_BANNER_HEIGHT)
                        .background(
                            bannerColor ?: MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                )
            }
            GroupName(name, detail, fold.open, onToggle.takeIf { canOpen })
        }
        FoldingRows(fold, count, atFirst, onToggle, onColor = cardColor != null, rows = rows)
        if (!canOpen) Box(Modifier.height(MaterialTheme.spacings.small))
    }
    if (cardColor == null) {
        Column(modifier = card, content = content)
        return
    }
    val room = if (isWideLayout()) WIDE_NAME_TOP else NAME_TOP
    MaterialTheme(
        colorScheme =
            MaterialTheme.colorScheme.copy(
                onSurface = Color.White,
                onSurfaceVariant = Color.White.copy(alpha = 0.82f),
            )
    ) {
        Box(modifier = card) {
            if (banner != null) {
                Banner(
                    banner,
                    bannerFit,
                    if (bannerFit) Modifier.fillMaxWidth().height(room)
                    else
                        Modifier.bannerSize(FADED_BANNER_RATIO, WIDE_FADED_BANNER_HEIGHT)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    Brush.verticalGradient(
                                        0.15f to cardColor.copy(alpha = 0f),
                                        0.6f to cardColor.copy(alpha = 0.85f),
                                        1f to cardColor,
                                    )
                                )
                            },
                )
            }
            Column(
                modifier = Modifier.padding(top = if (banner != null) room else 0.dp),
                content = content,
            )
        }
    }
}

// Not "2 of 3, 1 more", which takes the room of the one left out
private fun canFold(count: Int, atFirst: Int): Boolean = count > atFirst + 1

/**
 * The first [atFirst] of [count] rows, and a line that opens and folds the rest, for a column.
 * [inset] is how far the line's text is from the edge, and [onColor] has it in the text's colour.
 */
@Composable
fun FoldingRows(
    fold: GroupFold,
    count: Int,
    atFirst: Int,
    onToggle: () -> Unit,
    inset: Dp = ROW_INSET,
    onColor: Boolean = false,
    rows: @Composable (shown: IntRange) -> Unit,
) {
    val first = if (canFold(count, atFirst)) atFirst else count
    rows(0 until first)
    if (first == count) return
    // Never more than there are, also while more are made each frame
    val made = minOf(fold.rows, count - first)
    if (made > 0) {
        Column(modifier = Modifier.foldedBy(fold)) { rows(first until first + made) }
    }
    MoreLine(fold.open, count - first, onColor, inset, onToggle)
}

/** A group's banner, whole when [fit], else as wide as the card with its top and foot cut off. */
@Composable
private fun Banner(banner: Any, fit: Boolean, modifier: Modifier) {
    AsyncImage(
        model = banner,
        contentDescription = null,
        contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
        modifier = modifier.then(if (fit) Modifier.padding(8.dp) else Modifier),
    )
}

@Composable
private fun Modifier.bannerSize(ratio: Float, wideHeight: Dp): Modifier =
    fillMaxWidth().then(if (isWideLayout()) Modifier.height(wideHeight) else aspectRatio(ratio))

/**
 * The strip with the group's name, and at its end the arrow that opens and folds it, for one with
 * more than it shows; without [onToggle] there's none.
 */
@Composable
private fun GroupName(name: String, detail: String?, open: Boolean, onToggle: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier =
                Modifier.weight(1f)
                    .padding(
                        start = 12.dp,
                        top = 10.dp,
                        end = if (onToggle == null) 12.dp else 0.dp,
                        bottom = 6.dp,
                    )
        ) {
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
        if (onToggle == null) return@Row
        // As far from the edge as the rows' three dots, which it's over
        IconButton(onClick = onToggle, modifier = Modifier.padding(end = 4.dp)) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_chevron_down),
                contentDescription =
                    stringResource(
                        if (open) CoreR.string.section_less else CoreR.string.section_open
                    ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp).rotate(chevronTurn(open)),
            )
        }
    }
}

/** How far a group's arrow is turned: down while there's more to open, up once it's open. */
@Composable
private fun chevronTurn(open: Boolean): Float {
    val turn by
        animateFloatAsState(
            targetValue = if (open) 180f else 0f,
            animationSpec = tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
            label = "chevron",
        )
    return turn
}

/** The foot of a group with more downloads than it shows: opens them, or folds them again. */
@Composable
private fun MoreLine(
    open: Boolean,
    more: Int,
    onColor: Boolean,
    inset: Dp,
    onClick: () -> Unit,
) {
    val color =
        if (onColor) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = inset),
    ) {
        Text(
            text =
                if (open) stringResource(CoreR.string.section_less)
                else pluralStringResource(CoreR.plurals.section_more, more, more),
            style = MaterialTheme.typography.labelLarge,
            color = color,
        )
        Icon(
            painter = painterResource(CoreR.drawable.ic_chevron_down),
            contentDescription = null,
            tint = color,
            modifier = Modifier.padding(start = 6.dp).size(18.dp).rotate(chevronTurn(open)),
        )
    }
}

/**
 * One download in a [DownloadGroup]: its picture with [length] in the corner, its title with
 * [detail], such as its size, under it, and its menu's button ([menu]). [played] draws how far it
 * was watched along the picture's foot, [watched] a tick; [badges] go over the picture too. Holding
 * it does [onLongClick], which is to open the same menu. [inset] is how far the picture is from the
 * edge.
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
    inset: Dp = ROW_INSET,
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
                .padding(start = inset, end = 4.dp)
                .padding(vertical = 6.dp)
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
                                .background(PictureLabelShade)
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
            PictureProgress(played, Modifier.align(Alignment.BottomStart))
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

// One that fades has room for the name over its lower half
private const val FADED_BANNER_RATIO = 3.4f
private val WIDE_FADED_BANNER_HEIGHT = 150.dp
private val NAME_TOP = 40.dp
private val WIDE_NAME_TOP = 76.dp
private val PICTURE_WIDTH = 124.dp

// In a card, clear of its round corners
private val ROW_INSET = 12.dp
