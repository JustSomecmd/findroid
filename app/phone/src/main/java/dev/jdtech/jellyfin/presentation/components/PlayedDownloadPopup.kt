package dev.jdtech.jellyfin.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.EpisodeRoute
import dev.jdtech.jellyfin.JrwiItemRoute
import dev.jdtech.jellyfin.MovieRoute
import dev.jdtech.jellyfin.TaVideoRoute
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.PlayedDownload
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloadPage
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
 * picture-in-picture. Once one is deleted, the popup narrows to say so, then drops away before the
 * next question comes. A tap on it away from its buttons opens the page of what it's about, with
 * [onOpen]. With [only] it's about those alone, by their keys.
 */
@Composable
fun PlayedDownloadPopup(
    playedDownloads: PlayedDownloads,
    onOpen: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    only: Set<String>? = null,
) {
    val all by playedDownloads.waiting.collectAsStateWithLifecycle()
    val waiting = if (only == null) all else all.filter { it.key in only }
    val scope = rememberCoroutineScope()
    // Those deleted from their own page meanwhile aren't asked about
    LaunchedEffect(playedDownloads) { playedDownloads.dropGone() }
    val current = waiting.firstOrNull()
    val last = remember { LastOffer() }
    if (current != null) last.offer = current
    // The one just deleted, said so until it drops away
    var deleted by remember { mutableStateOf<PlayedDownload?>(null) }
    var dropping by remember { mutableStateOf(false) }
    LaunchedEffect(deleted) {
        if (deleted == null) return@LaunchedEffect
        delay(DELETED_SHOWN_MS)
        dropping = true
        delay(DROP_MS)
        deleted = null
        dropping = false
    }
    AnimatedVisibility(
        visible = !dropping && (deleted != null || current != null),
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut(tween(DROP_MS.toInt())) + slideOutVertically(tween(DROP_MS.toInt())) { it },
        modifier = modifier,
    ) {
        val done = deleted
        val offer = done ?: current ?: last.offer ?: return@AnimatedVisibility
        val colors = popupColors(offer.jrwi)
        Surface(
            onClick = { scope.launch { playedDownloads.page(offer)?.let { onOpen(it.route()) } } },
            shape = RoundedCornerShape(16.dp),
            color = colors.container,
            contentColor = colors.text,
            shadowElevation = 6.dp,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            AnimatedContent(
                targetState = done != null,
                transitionSpec = {
                    fadeIn(tween(SHRINK_MS, delayMillis = SHRINK_MS / 2)) togetherWith
                        fadeOut(tween(SHRINK_MS / 2)) using
                        SizeTransform(clip = true) { _, _ -> tween(SHRINK_MS) }
                },
                contentAlignment = Alignment.Center,
                label = "deleted",
            ) { isDone ->
                if (isDone) {
                    PlayedDownloadDeleted(colors)
                } else {
                    PlayedDownloadQuestion(
                        offer = offer,
                        colors = colors,
                        waiting = waiting.size,
                        onKeep = { playedDownloads.keep(offer) },
                        onDelete = {
                            deleted = offer
                            playedDownloads.delete(offer)
                        },
                    )
                }
            }
        }
    }
}

/** The app's page for [this], as the player's title opens it. */
private fun PlayedDownloadPage.route(): NavKey {
    taVideoId?.let {
        return TaVideoRoute(it)
    }
    jrwiPostId?.let {
        return JrwiItemRoute(it)
    }
    val id = jellyfinItemId.orEmpty()
    return if (episode) EpisodeRoute(id) else MovieRoute(id)
}

/** What the popup narrows to once the download is deleted. */
@Composable
private fun PlayedDownloadDeleted(colors: PopupColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_check),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(CoreR.string.played_download_deleted),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun PlayedDownloadQuestion(
    offer: PlayedDownload,
    colors: PopupColors,
    waiting: Int,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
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

// How long the narrowing takes, how long "Download deleted" shows, and its drop off the screen
private const val SHRINK_MS = 300
private const val DELETED_SHOWN_MS = 1_600L
private const val DROP_MS = 350L
