package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.presentation.theme.spacings

/** Where the hero's item came from, said in the small line over its title. */
enum class HomeHeroSource {
    CONTINUE_WATCHING,
    NEXT_UP,
    SUGGESTED,
}

/**
 * The top of Jellyfin's Home: the first of Continue watching (else Next up, else a suggestion) on
 * its backdrop across the full width, behind the header, fading into the page, with how far it got
 * and buttons to carry on, open it, or mark it played.
 */
@Composable
fun HomeHero(
    item: FindroidItem,
    source: HomeHeroSource,
    contentPadding: PaddingValues,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onMarkPlayed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.background
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val height = heroHeight(screenHeight)
    val episode = item as? FindroidEpisode
    // The show's backdrop suits the width better than an episode's still
    val picture =
        when (item) {
            is FindroidEpisode ->
                item.images.showBackdrop ?: item.images.backdrop ?: item.images.primary
            else -> item.images.backdrop ?: item.images.primary
        }
    val started = item.playbackPositionTicks > 0 && item.runtimeTicks > 0
    val progress =
        if (started) (item.playbackPositionTicks.toFloat() / item.runtimeTicks).coerceIn(0f, 1f)
        else 0f
    val left = timeLeft(item.runtimeTicks - item.playbackPositionTicks)

    Box(modifier = modifier.fillMaxWidth().height(height).clickable(onClick = onOpen)) {
        AsyncImage(
            model = picture,
            placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceContainer),
            error = ColorPainter(MaterialTheme.colorScheme.surfaceContainer),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Dark behind the header, clear in the middle, the page's own colour at the bottom
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush =
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0.55f),
                        0.22f to background.copy(alpha = 0f),
                        0.42f to background.copy(alpha = 0f),
                        0.72f to background.copy(alpha = 0.85f),
                        1f to background,
                    ),
                topLeft = Offset.Zero,
                size = Size(size.width, size.height),
            )
        }
        Column(
            modifier =
                Modifier.align(Alignment.BottomStart)
                    .padding(contentPadding)
                    .widthIn(max = 560.dp)
                    .padding(bottom = MaterialTheme.spacings.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            Text(
                text =
                    stringResource(
                            when (source) {
                                HomeHeroSource.CONTINUE_WATCHING -> CoreR.string.home_hero_continue
                                HomeHeroSource.NEXT_UP -> CoreR.string.home_hero_next_up
                                HomeHeroSource.SUGGESTED -> CoreR.string.home_hero_suggested
                            }
                        )
                        .uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = episode?.seriesName ?: item.name,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (episode != null) {
                Text(
                    text =
                        stringResource(
                            CoreR.string.home_hero_episode,
                            episode.parentIndexNumber,
                            episode.indexNumber,
                            episode.name,
                        ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (started) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.padding(top = MaterialTheme.spacings.extraSmall),
                ) {
                    HeroProgress(progress = progress, modifier = Modifier.weight(1f))
                    Text(
                        text = stringResource(CoreR.string.home_hero_left, left),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = MaterialTheme.spacings.small),
            ) {
                Button(onClick = onPlay, modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text =
                            stringResource(
                                if (started) CoreR.string.home_hero_resume else CoreR.string.play
                            ),
                        modifier = Modifier.padding(start = MaterialTheme.spacings.small),
                    )
                }
                OutlinedButton(onClick = onOpen, modifier = Modifier.height(48.dp)) {
                    Text(text = stringResource(CoreR.string.home_hero_details))
                }
                val markPlayed = stringResource(CoreR.string.mark_as_played)
                OutlinedIconButton(
                    onClick = onMarkPlayed,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = markPlayed },
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroProgress(progress: Float, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier =
            modifier
                .height(4.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth(progress)
                    .height(4.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.primary)
        )
    }
}

/** About three fifths of the screen, so the rows under it still show. */
fun heroHeight(screenHeight: Dp): Dp = (screenHeight * 0.62f).coerceIn(360.dp, 560.dp)

// "22 min", or "1 h 10 min" from an hour
private fun timeLeft(ticks: Long): String {
    val minutes = (ticks.coerceAtLeast(0) / 600_000_000L).toInt().coerceAtLeast(1)
    val hours = minutes / 60
    return if (hours > 0) "$hours h ${minutes % 60} min" else "$minutes min"
}

/** Whether the hero's Play can start it directly, rather than opening its page. */
fun FindroidItem.heroPlayable(): Boolean = this is FindroidMovie || this is FindroidEpisode
