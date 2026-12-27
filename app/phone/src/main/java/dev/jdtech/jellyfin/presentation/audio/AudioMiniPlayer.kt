package dev.jdtech.jellyfin.presentation.audio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.jrwi.JrwiImage
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerLookTheme
import dev.jdtech.jellyfin.presentation.theme.SharedShapes
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.math.ceil

/**
 * The audio that's loaded, at the bottom of every page but the player's own, as storii has it: the
 * episode's picture, its title and time left, back as far as the video player goes, play or pause,
 * and close. A tap or a swipe up opens the player.
 */
@Composable
fun AudioMiniPlayer(
    visible: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AudioViewModel = hiltViewModel(),
) {
    val player = viewModel.player
    val state by player.state.collectAsStateWithLifecycle()
    val accentControls by viewModel.accentControls.collectAsStateWithLifecycle()
    val open by rememberUpdatedState(onOpen)
    AnimatedVisibility(
        visible = visible && state.active,
        enter = expandVertically(expandFrom = Alignment.Top),
        exit = shrinkVertically(shrinkTowards = Alignment.Top),
        modifier = modifier,
    ) {
        PlayerLookTheme(state.style) {
            val look = LocalPlayerLook.current
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(look.bar)
                        // Under the bottom bar there's no gap; without the bar, above the phone's
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                        )
            ) {
                // How far it is, along the top
                Box(Modifier.fillMaxWidth().height(2.dp).background(look.track)) {
                    Box(
                        Modifier.fillMaxWidth(state.fraction())
                            .fillMaxHeight()
                            .background(look.accent)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(onClick = onOpen)
                            .pointerInput(Unit) {
                                var dragged = 0f
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (dragged < -OPEN_SWIPE_DP.dp.toPx()) open()
                                        dragged = 0f
                                    },
                                    onDragCancel = { dragged = 0f },
                                ) { change, amount ->
                                    dragged += amount
                                    change.consume()
                                }
                            }
                            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    JrwiImage(
                        path = state.picture,
                        modifier =
                            Modifier.width(64.dp)
                                .aspectRatio(16f / 9f)
                                .clip(if (look.jrwi) JrwiShape else SharedShapes.SmallPicture),
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(
                            text = state.episode?.title.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = look.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = miniLine(state),
                            style = MaterialTheme.typography.labelSmall,
                            color =
                                if (state.error != null) MaterialTheme.colorScheme.error
                                else look.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = player::skipBack) {
                        SeekIcon(seconds = (player.backMs / 1000).toInt(), forward = false)
                    }
                    PlayPauseButton(
                        state = state,
                        accented = accentControls,
                        onClick = player::toggle,
                        size = 40.dp,
                    )
                    IconButton(onClick = { player.stop() }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_x),
                            contentDescription = stringResource(CoreR.string.jrwi_player_close),
                            tint = look.muted,
                        )
                    }
                }
            }
        }
    }
}

/** "12:04 · 23 mins left", or that it's loading or couldn't play. */
@Composable
private fun miniLine(state: AudioState): String =
    when {
        state.error != null -> stringResource(CoreR.string.jrwi_player_error)
        state.loading || state.durationMs <= 0 -> stringResource(CoreR.string.jrwi_player_loading)
        else -> {
            val left = state.leftAtSpeedMs()
            val minutes = ceil(left / 60_000.0).toInt()
            formatDuration(state.positionMs / 1000.0) +
                " · " +
                stringResource(CoreR.string.runtime_minutes_left, minutes)
        }
    }

private const val OPEN_SWIPE_DP = 32
