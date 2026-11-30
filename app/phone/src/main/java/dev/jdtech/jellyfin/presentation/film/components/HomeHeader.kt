package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.OfflineModeButton

@Composable
fun HomeHeader(
    serverName: String,
    isLoading: Boolean,
    isError: Boolean,
    onServerClick: () -> Unit,
    onErrorClick: () -> Unit,
    onRetryClick: () -> Unit,
    onSearchClick: () -> Unit,
    /** The account button at the end; left out when null. */
    onUserClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit = { HomeHeaderLogo() },
    /** Shown right after the server pill, such as a switch. */
    actions: (@Composable () -> Unit)? = null,
    /** Shown at the other end, before search, such as a link. */
    endActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val isOfflineMode = LocalOfflineMode.current
    // Round, or square on the JRWI pages
    val pill = LocalPillShape.current

    Row(
        modifier = modifier.fillMaxWidth().height(56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // The server pill, with anything given in actions right next to it
        Row(
            modifier = Modifier.fillMaxHeight().weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onServerClick,
                modifier = Modifier.fillMaxHeight().weight(1f, fill = false),
                shape = pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    logo()
                    Text(
                        text = serverName,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.animateContentSize(),
                    )
                }
            }
            if (actions != null) {
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                actions()
            }
        }

        Spacer(Modifier.width(MaterialTheme.spacings.medium))

        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium)) {
            AnimatedVisibility(visible = isError, enter = fadeIn(), exit = fadeOut()) {
                Surface(
                    onClick = onErrorClick,
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    shape = pill,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Box {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_alert_circle),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isLoading || isError, enter = fadeIn(), exit = fadeOut()) {
                Surface(
                    onClick = onRetryClick,
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    enabled = !isLoading,
                    shape = pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Box {
                        when {
                            isError -> {
                                Icon(
                                    painter = painterResource(CoreR.drawable.ic_rotate_ccw),
                                    contentDescription = null,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }
                            isLoading -> {
                                Box(modifier = Modifier.size(32.dp).align(Alignment.Center)) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }
            }

            endActions?.invoke(this)

            // In search's place, a reminder that only what's on the phone is shown
            if (isOfflineMode) {
                OfflineModeButton(shape = pill)
            } else {
                Surface(
                    onClick = onSearchClick,
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    shape = pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_search),
                            contentDescription = null,
                        )
                    }
                }
            }

            if (onUserClick != null) {
                Surface(
                    onClick = onUserClick,
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    shape = pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_user),
                            contentDescription = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeaderLogo() {
    Icon(
        painter = painterResource(CoreR.drawable.ic_logo),
        contentDescription = null,
        modifier = Modifier.size(32.dp),
        tint = Color.Unspecified,
    )
}

@Composable
@Preview(showBackground = true)
private fun HomeHeaderLoadingPreview() {
    FindroidTheme {
        HomeHeader(
            serverName = "Jellyfin",
            isLoading = true,
            isError = false,
            onServerClick = {},
            onErrorClick = {},
            onRetryClick = {},
            onSearchClick = {},
            onUserClick = {},
        )
    }
}

@Composable
@Preview(showBackground = true)
private fun HomeHeaderErrorPreview() {
    FindroidTheme {
        HomeHeader(
            serverName = "Jellyfin",
            isLoading = false,
            isError = true,
            onServerClick = {},
            onErrorClick = {},
            onRetryClick = {},
            onSearchClick = {},
            onUserClick = {},
        )
    }
}
