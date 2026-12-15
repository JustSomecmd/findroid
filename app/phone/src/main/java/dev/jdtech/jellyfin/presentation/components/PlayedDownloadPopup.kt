package dev.jdtech.jellyfin.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.PlayedDownload
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple

/** The popup's colours: JRWI's purple, or the app's accent. */
private class PopupColors(
    val container: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
)

@Composable
private fun popupColors(jrwi: Boolean): PopupColors =
    if (jrwi) {
        PopupColors(
            JrwiPurple.Card,
            Color.White,
            JrwiPurple.Muted,
            JrwiPurple.Accent,
            JrwiPurple.Ink,
        )
    } else {
        val scheme = MaterialTheme.colorScheme
        PopupColors(
            scheme.surfaceContainerHigh,
            scheme.onSurface,
            scheme.onSurfaceVariant,
            scheme.primary,
            scheme.onPrimary,
        )
    }

// The last one asked about, so the popup still shows it while it goes away
private class LastOffer {
    var offer: PlayedDownload? = null
}

/**
 * A small popup asking whether to delete the download of something that has played, the newest
 * first, while any wait for an answer. Shown over the whole app and the players, but not in
 * picture-in-picture.
 */
@Composable
fun PlayedDownloadPopup(playedDownloads: PlayedDownloads, modifier: Modifier = Modifier) {
    val waiting by playedDownloads.waiting.collectAsStateWithLifecycle()
    // Those deleted from their own page meanwhile aren't asked about
    LaunchedEffect(playedDownloads) { playedDownloads.dropGone() }
    val current = waiting.firstOrNull()
    val last = remember { LastOffer() }
    if (current != null) last.offer = current
    AnimatedVisibility(
        visible = current != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val offer = current ?: last.offer ?: return@AnimatedVisibility
        PlayedDownloadCard(
            offer = offer,
            waiting = waiting.size,
            onKeep = { playedDownloads.keep(offer) },
            onDelete = { playedDownloads.delete(offer) },
        )
    }
}

@Composable
private fun PlayedDownloadCard(
    offer: PlayedDownload,
    waiting: Int,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = popupColors(offer.jrwi)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.container,
        contentColor = colors.text,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_trash),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        if (waiting > 1) {
                            stringResource(CoreR.string.played_download_question_more, waiting)
                        } else {
                            stringResource(CoreR.string.played_download_question)
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                )
                Text(
                    text = offer.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onKeep,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.muted),
            ) {
                Text(stringResource(CoreR.string.played_download_keep))
            }
            Button(
                onClick = onDelete,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                    ),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                Text(stringResource(CoreR.string.played_download_delete))
            }
        }
    }
}
