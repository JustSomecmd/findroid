package dev.jdtech.jellyfin.presentation.audio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.player.local.domain.WayBack
import dev.jdtech.jellyfin.presentation.jrwi.jrwiUrl
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.WayBackOffer

/**
 * The picture, or the transcript or comments in its place, in the space the buttons leave. Those
 * stay as they are whichever shows, so nothing under it moves. The way back from a tapped time
 * lies over its foot.
 */
@Composable
internal fun PlayerMedia(
    state: AudioState,
    panel: SidePanel?,
    wayBack: WayBack,
    transcript: @Composable (Modifier) -> Unit,
    comments: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val look = LocalPlayerLook.current
    Box(modifier = modifier) {
        AnimatedContent(
            targetState = panel,
            transitionSpec = {
                if (targetState != null) {
                    // The transcript rises out of where its button is, under the
                    // picture, as the picture steps back
                    (fadeIn(tween(TRANSCRIPT_IN_MS, delayMillis = 60)) +
                            scaleIn(
                                tween(TRANSCRIPT_IN_MS, delayMillis = 60),
                                initialScale = 0.9f,
                                transformOrigin = TransformOrigin(0f, 1f),
                            ) +
                            slideInVertically(tween(TRANSCRIPT_IN_MS)) { it / 8 })
                        .togetherWith(
                            fadeOut(tween(TRANSCRIPT_OUT_MS)) +
                                scaleOut(
                                    tween(TRANSCRIPT_OUT_MS),
                                    targetScale = 0.94f,
                                )
                        )
                } else {
                    (fadeIn(tween(TRANSCRIPT_IN_MS)) +
                            scaleIn(tween(TRANSCRIPT_IN_MS), initialScale = 0.94f))
                        .togetherWith(
                            fadeOut(tween(TRANSCRIPT_OUT_MS)) +
                                scaleOut(
                                    tween(TRANSCRIPT_OUT_MS),
                                    targetScale = 0.9f,
                                    transformOrigin = TransformOrigin(0f, 1f),
                                ) +
                                slideOutVertically(tween(TRANSCRIPT_OUT_MS)) { it / 8 }
                        )
                }
            },
            contentAlignment = Alignment.Center,
            label = "transcript",
            modifier = Modifier.fillMaxSize(),
        ) { shown ->
            when (shown) {
                SidePanel.TRANSCRIPT -> transcript(Modifier.fillMaxSize())
                SidePanel.COMMENTS -> comments(Modifier.fillMaxSize())
                null ->
                    FittedArtwork(
                        path = state.picture,
                        loading = state.loading,
                        modifier = Modifier.fillMaxSize(),
                    )
            }
        }
        // Over its foot, so nothing moves as this comes and goes
        WayBackOffer(
            wayBack = wayBack,
            shape = look.buttonShape,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
        )
    }
}

/** Behind the transcript or the comments, in the player's corners. */
@Composable
internal fun Modifier.panelInPicture(line: Color): Modifier {
    val shape = LocalPlayerLook.current.pictureShape
    return clip(shape).border(1.dp, line, shape).background(TranscriptBackground)
}

/**
 * The episode's picture whole, at its own shape: as large as [modifier]'s space allows, centred,
 * with the player's corners and shadow around the picture itself rather than the space. Until it
 * loads, a 16:9 placeholder.
 */
@Composable
private fun FittedArtwork(path: String?, loading: Boolean, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    var ratio by remember(path) { mutableFloatStateOf(16f / 9f) }
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val space = if (maxHeight > 0.dp) maxWidth / maxHeight else ratio
        Box(
            modifier =
                Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < space)
                    .shadow(16.dp, look.pictureShape)
                    .clip(look.pictureShape)
                    .background(look.picture),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = jrwiUrl(path),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { success ->
                    val size = success.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) {
                        // Kept within reason, so a strip or a sliver still shows as a picture
                        ratio = (size.width / size.height).coerceIn(0.5f, 2.4f)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (loading) CircularProgressIndicator(color = look.accent)
        }
    }
}

// How long the transcript takes to come in, and the picture to go
private const val TRANSCRIPT_IN_MS = 320
private const val TRANSCRIPT_OUT_MS = 200

// Behind the transcript's lines, as the web app's .transcript
private val TranscriptBackground = Color.Black.copy(alpha = 0.18f)
