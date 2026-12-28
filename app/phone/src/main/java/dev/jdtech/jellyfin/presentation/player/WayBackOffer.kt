package dev.jdtech.jellyfin.presentation.player

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.WayBack

/**
 * Asks whether to go back to where it played before a time in the comments was tapped, outlined as
 * the button that skips a segment is. Its cross turns it down.
 */
@Composable
internal fun WayBackOffer(wayBack: WayBack, shape: Shape, modifier: Modifier = Modifier) {
    val offered by wayBack.offered.collectAsStateWithLifecycle()
    // Still said while it fades out
    var last by remember { mutableLongStateOf(0L) }
    offered?.let { last = it }
    val look = LocalPlayerLook.current
    AnimatedVisibility(
        visible = offered != null,
        enter = fadeIn(tween(FADE_IN_MS)),
        exit = fadeOut(tween(FADE_OUT_MS)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.clip(shape)
                    .background(look.pill)
                    .border(1.dp, look.text, shape)
                    .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier =
                    Modifier.clickable(role = Role.Button, onClick = wayBack::goBack)
                        .height(48.dp)
                        .padding(start = 16.dp, end = 8.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_undo),
                    contentDescription = null,
                    tint = look.text,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text =
                        stringResource(
                            PlayerR.string.player_way_back,
                            DateUtils.formatElapsedTime(last / 1000),
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = look.text,
                    maxLines = 1,
                )
            }
            IconButton(onClick = wayBack::close) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_x),
                    contentDescription = stringResource(CoreR.string.close),
                    tint = look.text,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private const val FADE_IN_MS = 150
private const val FADE_OUT_MS = 250
