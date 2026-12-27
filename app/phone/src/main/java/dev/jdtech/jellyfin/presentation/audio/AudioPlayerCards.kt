package dev.jdtech.jellyfin.presentation.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.audio.AudioAfterChoice
import dev.jdtech.jellyfin.audio.AudioUpNext
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.presentation.jrwi.JrwiImage
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * Where to go once an episode a Just Rolled With It is about has ended: the Rolled or the next
 * episode, each a row with its picture, the one that plays when the seconds run out marked with
 * them, and Cancel to stop here.
 */
@Composable
internal fun AfterChoiceCard(
    choice: AudioAfterChoice,
    onRolled: () -> Unit,
    onNext: () -> Unit,
    onCancel: () -> Unit,
) {
    val look = LocalPlayerLook.current
    Surface(
        shape = look.pictureShape,
        color = look.sheet,
        contentColor = look.text,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(PlayerR.string.player_after_episode_title),
                style = MaterialTheme.typography.titleSmall,
            )
            // No Rolled row after the last Rolled in its tab, only the next episode
            choice.rolledTitle?.let { rolledTitle ->
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                AfterChoiceRow(
                    label =
                        stringResource(
                            if (choice.nextRolled) PlayerR.string.player_after_episode_next_rolled
                            else PlayerR.string.player_after_episode_rolled
                        ),
                    title = rolledTitle,
                    picture = choice.rolledPicture,
                    note =
                        if (choice.rolledWatched) {
                            stringResource(PlayerR.string.player_after_episode_watched)
                        } else null,
                    secondsLeft = choice.secondsLeft?.takeIf { choice.rolledFirst },
                    onClick = onRolled,
                )
            }
            choice.nextTitle?.let { title ->
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                AfterChoiceRow(
                    label = stringResource(PlayerR.string.player_after_episode_next),
                    title = title,
                    picture = choice.nextPicture,
                    note = null,
                    secondsLeft = choice.secondsLeft?.takeIf { !choice.rolledFirst },
                    onClick = onNext,
                )
            }
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = look.text),
                ) {
                    Text(stringResource(PlayerR.string.player_up_next_cancel))
                }
            }
        }
    }
}

/**
 * One choice: its picture, what it is ([label]) and its [title]. The one that plays on its own is
 * outlined in the accent colour with the seconds left.
 */
@Composable
private fun AfterChoiceRow(
    label: String,
    title: String,
    picture: String?,
    note: String?,
    secondsLeft: Int?,
    onClick: () -> Unit,
) {
    val look = LocalPlayerLook.current
    val chosen = secondsLeft != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(look.pictureShape)
                .then(
                    if (chosen) Modifier.border(2.dp, look.accent, look.pictureShape)
                    else Modifier.border(1.dp, look.muted.copy(alpha = 0.4f), look.pictureShape)
                )
                .clickable(onClick = onClick)
                .padding(8.dp),
    ) {
        Box(
            modifier =
                Modifier.width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(look.pictureShape)
                    .background(look.picture)
        ) {
            JrwiImage(path = picture, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text =
                    listOfNotNull(label, note).joinToString(" · ") +
                        (secondsLeft?.let {
                            " · " + stringResource(PlayerR.string.player_after_episode_in, it)
                        } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = if (chosen) look.accent else look.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The show's next episode in this one's last seconds, as the video player's Up next card: its
 * picture, when it starts, Play now and Cancel.
 */
@Composable
internal fun UpNextCard(upNext: AudioUpNext, onPlay: () -> Unit, onCancel: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        shape = look.pictureShape,
        color = look.sheet,
        contentColor = look.text,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Box(
                modifier =
                    Modifier.width(112.dp)
                        .aspectRatio(16f / 9f)
                        .clip(look.pictureShape)
                        .background(look.picture)
            ) {
                JrwiImage(path = upNext.picture, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(PlayerR.string.player_up_next_in, upNext.secondsLeft),
                    style = MaterialTheme.typography.labelMedium,
                    color = look.muted,
                )
                Text(
                    text = upNext.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                ) {
                    Button(
                        onClick = onPlay,
                        shape = look.buttonShape,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = look.button,
                                contentColor = look.onButton,
                            ),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(stringResource(PlayerR.string.player_up_next_play))
                    }
                    TextButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.textButtonColors(contentColor = look.text),
                    ) {
                        Text(stringResource(PlayerR.string.player_up_next_cancel))
                    }
                }
            }
        }
    }
}
