package dev.jdtech.jellyfin.presentation.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.ANSWER_SECONDS
import dev.jdtech.jellyfin.player.local.domain.EndScreen
import dev.jdtech.jellyfin.presentation.tube.CardWords
import dev.jdtech.jellyfin.presentation.tube.TaVideoThumbnail
import dev.jdtech.jellyfin.presentation.tube.relativeDate
import dev.jdtech.jellyfin.tubearchivist.TaNextVideo

/** What can be pressed on the screens at the end of a video. */
internal class EndScreenActions(
    /** Somebody is still watching. */
    val onStillWatching: () -> Unit,
    /** Nobody is, or who is wants to leave: the player closes. */
    val onStop: () -> Unit,
    val onPick: (TaNextVideo) -> Unit,
    /** The first video doesn't play by itself. */
    val onStopTimer: () -> Unit,
    /** None of the videos. */
    val onPutAway: () -> Unit,
)

/**
 * What shows in the video player once a video is over, [screen], or nothing: more of the channel,
 * under the player's top bar, or whether anybody is still watching, over all of it. The video's
 * picture ends [pictureFoot] pixels from the top.
 */
@Composable
internal fun EndScreenOver(screen: EndScreen?, pictureFoot: Int, actions: EndScreenActions) {
    // They stay as they were while they fade away
    val more = lastOf(screen as? EndScreen.MoreVideos)
    val question = lastOf(screen as? EndScreen.StillWatching)
    Box {
        AnimatedVisibility(
            visible = screen is EndScreen.MoreVideos,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            more?.let {
                MoreVideos(
                    more = it,
                    pictureFoot = pictureFoot,
                    actions = actions,
                    slide = Modifier.animateEnterExit(enter = slideInVertically { all -> all / 3 }),
                )
            }
        }
        AnimatedVisibility(
            visible = screen is EndScreen.StillWatching,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            question?.let { StillWatching(it.title, actions) }
        }
    }
}

/** What plays next in the small window: its [title], [picture], and the seconds until then. */
internal class SmallNext(
    val title: String,
    val secondsLeft: Int,
    val picture: @Composable (Modifier) -> Unit,
)

/**
 * What the small window shows while the seconds run at the end of a video: [next], over the faded
 * picture of the one that ended. Nothing in it can be pressed there, so there's no choice.
 */
@Composable
internal fun SmallNextOver(next: SmallNext?) {
    val last = lastOf(next)
    AnimatedVisibility(visible = next != null, enter = fadeIn(), exit = fadeOut()) {
        last?.let {
            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().background(FadedPicture),
            ) {
                // An upright video has a narrow window
                val share = if (maxWidth > maxHeight) 0.5f else 0.84f
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        it.picture(
                            Modifier.fillMaxWidth(share)
                                .aspectRatio(16f / 9f)
                                .clip(MaterialTheme.shapes.small)
                        )
                        SecondsRing(it.secondsLeft, SMALL_RING)
                    }
                    Text(
                        text = it.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp),
                    )
                }
            }
        }
    }
}

/** [shown], or what that was last. */
@Composable
private fun <T : Any> lastOf(shown: T?): T? {
    val last = remember { Ref<T>() }
    if (shown != null) last.value = shown
    return last.value
}

// ---- More of the channel

/**
 * More of the channel: a row over the foot of the picture, or under the picture where the player is
 * upright and has the room.
 */
@Composable
private fun MoreVideos(
    more: EndScreen.MoreVideos,
    pictureFoot: Int,
    actions: EndScreenActions,
    slide: Modifier,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize().keepsTouches()) {
        val foot = with(LocalDensity.current) { pictureFoot.toDp() }.coerceIn(0.dp, maxHeight)
        // As much as there's over it
        val under = maxHeight - foot
        if (maxHeight > maxWidth && under >= ROOM_UNDER) {
            Box(
                Modifier.padding(top = under)
                    .fillMaxWidth()
                    .height((foot - under).coerceAtLeast(0.dp))
                    .background(EndShade.copy(alpha = 0.45f))
            )
            Column(
                modifier =
                    Modifier.padding(top = foot, start = 16.dp, end = 16.dp)
                        .then(slide)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 14.dp)
            ) {
                MoreHeading(more, actions)
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    more.videos.forEachIndexed { index, next ->
                        MoreLine(next, more.secondsLeft.takeIf { index == 0 }) {
                            actions.onPick(next)
                        }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().background(FadedPicture))
            val edge = maxOf(ROW_EDGE, sideCutout() + 8.dp)
            val room = maxWidth - edge * 2
            val card = ((room - CARD_GAP * 2) / 3).coerceIn(CARD_LEAST, CARD_MOST)
            val width = card * 3 + CARD_GAP * 2
            Column(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .heightIn(max = maxHeight - TOP_BAR)
                        .width(minOf(width, room))
                        .then(slide)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 18.dp)
            ) {
                MoreHeading(more, actions)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                    modifier =
                        Modifier.padding(top = 6.dp).let {
                            if (width <= room) it
                            else {
                                // Room for the outline of the first at the row's edge
                                it.horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 8.dp)
                            }
                        },
                ) {
                    more.videos.forEachIndexed { index, next ->
                        MoreCard(next, more.secondsLeft.takeIf { index == 0 }, card) {
                            actions.onPick(next)
                        }
                    }
                }
            }
        }
    }
}

/** Whose videos they are, and calling off the first or putting them all away. */
@Composable
private fun MoreHeading(more: EndScreen.MoreVideos, actions: EndScreenActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(
            text = stringResource(PlayerR.string.player_more_from, more.channel),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (more.secondsLeft != null) {
            TextButton(
                onClick = actions.onStopTimer,
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            ) {
                Text(stringResource(PlayerR.string.player_up_next_cancel))
            }
        } else {
            PanelCloseButton(stringResource(CoreR.string.close), actions.onPutAway)
        }
    }
}

/** One of them in the row: its picture, and its title and date under that. */
@Composable
private fun MoreCard(next: TaNextVideo, secondsLeft: Int?, width: Dp, onClick: () -> Unit) {
    val presses = remember { MutableInteractionSource() }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            Modifier.width(width)
                .clickable(presses, indication = null, role = Role.Button, onClick = onClick),
    ) {
        MoreThumbnail(next, secondsLeft, RING, presses, Modifier.fillMaxWidth())
        CardWords { MoreWords(next, secondsLeft) }
    }
}

/** One of them in the list under an upright picture. */
@Composable
private fun MoreLine(next: TaNextVideo, secondsLeft: Int?, onClick: () -> Unit) {
    val presses = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clickable(presses, indication = null, role = Role.Button, onClick = onClick),
    ) {
        MoreThumbnail(next, secondsLeft, SMALL_RING, presses, Modifier.width(132.dp))
        Column(Modifier.weight(1f)) { MoreWords(next, secondsLeft) }
    }
}

/** Its title, and when it's from or how soon it plays by itself. */
@Composable
private fun MoreWords(next: TaNextVideo, secondsLeft: Int?) {
    val look = LocalPlayerLook.current
    Text(
        text = next.video.title,
        style = MaterialTheme.typography.titleSmall,
        color = Color.White,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        text =
            if (secondsLeft == null) relativeDate(next.video.published).orEmpty()
            else stringResource(PlayerR.string.player_more_plays_in, secondsLeft),
        style = MaterialTheme.typography.bodySmall,
        color = if (secondsLeft == null) look.muted else look.accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Its picture, outlined and with the seconds on it while it's the one that plays by itself. */
@Composable
private fun MoreThumbnail(
    next: TaNextVideo,
    secondsLeft: Int?,
    ring: Dp,
    presses: MutableInteractionSource,
    modifier: Modifier,
) {
    val outline = LocalPlayerLook.current.accent
    Box(
        contentAlignment = Alignment.Center,
        modifier = if (secondsLeft == null) modifier else modifier.outlined(outline),
    ) {
        TaVideoThumbnail(
            video = next.video,
            unseen = !next.seen,
            modifier =
                Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .indication(presses, ripple(color = Color.White)),
        )
        if (secondsLeft != null) SecondsRing(secondsLeft, ring)
    }
}

/** The seconds left in a ring that empties with them. */
@Composable
private fun SecondsRing(secondsLeft: Int, size: Dp) {
    // Second by second, so it also shows how far it is where the phone has animations turned off
    val total = ANSWER_SECONDS.toFloat()
    val left = remember { Animatable(secondsLeft / total) }
    LaunchedEffect(secondsLeft) {
        left.animateTo((secondsLeft - 1) / total, tween(1_000, easing = LinearEasing))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).background(EndShade.copy(alpha = 0.78f), CircleShape),
    ) {
        CircularProgressIndicator(
            progress = { left.value },
            color = LocalPlayerLook.current.accent,
            trackColor = Color.White.copy(alpha = 0.25f),
            strokeWidth = 3.dp,
            gapSize = 0.dp,
            modifier = Modifier.fillMaxSize().padding(3.dp),
        )
        Text(
            text = secondsLeft.toString(),
            style =
                if (size < RING) MaterialTheme.typography.titleSmall
                else MaterialTheme.typography.titleLarge,
            color = Color.White,
        )
    }
}

/** A line around a thumbnail, a little away from it. */
private fun Modifier.outlined(color: Color): Modifier = drawBehind {
    val away = 4.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(-away, -away),
        size = Size(size.width + away * 2, size.height + away * 2),
        cornerRadius = CornerRadius(12.dp.toPx() + away),
        style = Stroke(2.dp.toPx()),
    )
}

// ---- Still watching

/** Asks whether anybody is still watching, after the video called [title]. */
@Composable
private fun StillWatching(title: String, actions: EndScreenActions) {
    val look = LocalPlayerLook.current
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    // As far from the edges as the player's own back button, which it stands in for
    val top = maxOf(cutout.calculateTopPadding(), cutout.calculateBottomPadding())
    val side = sideCutout()
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).keepsTouches()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.align(Alignment.Center)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .widthIn(max = 320.dp),
        ) {
            Text(
                text = stringResource(PlayerR.string.player_still_watching),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(PlayerR.string.player_still_watching_after, title),
                style = MaterialTheme.typography.bodyMedium,
                color = look.muted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.height(32.dp))
            Answer(
                text = stringResource(PlayerR.string.player_still_watching_yes),
                container = look.button,
                content = look.onButton,
                onClick = actions.onStillWatching,
            )
            Spacer(Modifier.height(12.dp))
            Answer(
                text = stringResource(PlayerR.string.player_still_watching_no),
                container = look.tonal,
                content = look.onTonal,
                onClick = actions.onStop,
            )
        }
        Box(Modifier.padding(top = top + 8.dp, start = side + 8.dp)) {
            BarButton(onClick = actions.onStop, padding = 16.dp) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_arrow_left),
                    contentDescription = stringResource(PlayerR.string.player_controls_exit),
                    tint = Color.White,
                    modifier = Modifier.size(ICON_SIZE),
                )
            }
        }
    }
}

@Composable
private fun Answer(text: String, container: Color, content: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = LocalPlayerLook.current.buttonShape,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Text(text)
    }
}

/** What the controls keep clear of on both sides, for a camera at one of them. */
@Composable
private fun sideCutout(): Dp {
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val direction = LocalLayoutDirection.current
    return maxOf(cutout.calculateStartPadding(direction), cutout.calculateEndPadding(direction))
}

/** Takes every touch, so none reaches the player under it. */
private fun Modifier.keepsTouches(): Modifier = pointerInput(Unit) { detectTapGestures() }

// Over the picture of the video that ended, which stays in sight behind the others. As light as it
// can be with the quiet text on it still readable (4.5:1) where that picture is white
private const val PICTURE_FADE = 0.74f
private val EndShade = Color(0xFF121316)
private val FadedPicture = EndShade.copy(alpha = PICTURE_FADE)

private val CARD_MOST = 240.dp
private val CARD_LEAST = 150.dp
private val CARD_GAP = 16.dp
private val ROW_EDGE = 24.dp
private val RING = 56.dp
private val SMALL_RING = 38.dp

// The player's own bar over the row, with its title and buttons
private val TOP_BAR = 72.dp

// What the list needs under an upright picture; with less the row lies over it
private val ROOM_UNDER = 180.dp
