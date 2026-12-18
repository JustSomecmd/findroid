package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.OfflineModeButton

/**
 * TubeArchivist's and JRWI's Home header (F1 of the top bar mockups), one row as tall as the old
 * one: the server's name in large type, which opens the servers, then a search field holding
 * [actions] (the side switch) after a divider, and on TubeArchivist the account's round button.
 * Round, or square on the JRWI pages, as [LocalPillShape] says.
 */
@Composable
fun HomeTitleHeader(
    serverName: String,
    isLoading: Boolean,
    isError: Boolean,
    onServerClick: () -> Unit,
    onErrorClick: () -> Unit,
    onRetryClick: () -> Unit,
    onSearchClick: () -> Unit,
    /** The account's round button at the end; left out when null. */
    onUserClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Shown inside the search field after a divider, such as the side switch. */
    actions: (@Composable () -> Unit)? = null,
    /** Shown before the search field, such as a link. */
    endActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val isOfflineMode = LocalOfflineMode.current
    val pill = LocalPillShape.current
    Row(
        modifier = modifier.fillMaxWidth().height(56.dp),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The server's name as the page's title, opening the servers
        // The rest of the row is the title's, so the name shows whole while buttons come and go;
        // only the name and its arrow are tapped
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Surface(
                onClick = onServerClick,
                shape = pill,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier.height(48.dp).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = serverName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                    )
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_chevron_down),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        AnimatedVisibility(visible = isError, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                onClick = onErrorClick,
                modifier = Modifier.size(40.dp),
                shape = pill,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_alert_circle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        AnimatedVisibility(visible = isLoading || isError, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                onClick = onRetryClick,
                enabled = !isLoading,
                modifier = Modifier.size(40.dp),
                shape = pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isError) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_rotate_ccw),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
        }
        endActions?.invoke(this)
        // The search field, with the side switch in its end
        Surface(
            shape = pill,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.height(44.dp),
        ) {
            Row(
                modifier = Modifier.padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isOfflineMode) {
                    // In search's place, a reminder that only what's on the phone is shown
                    Box(modifier = Modifier.height(44.dp)) { OfflineModeButton(shape = pill) }
                } else {
                    Surface(
                        onClick = onSearchClick,
                        shape = pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.height(44.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_search),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(CoreR.string.search),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (actions != null) {
                    Box(
                        modifier =
                            Modifier.padding(horizontal = 4.dp)
                                .width(1.dp)
                                .height(22.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                    )
                    actions()
                }
            }
        }
        if (onUserClick != null) {
            // The account, as a round avatar ringed in the accent colour
            val account = stringResource(CoreR.string.title_settings)
            Surface(
                onClick = onUserClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier.size(40.dp).semantics { contentDescription = account },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_user),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
