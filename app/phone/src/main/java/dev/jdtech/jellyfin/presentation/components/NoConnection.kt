package dev.jdtech.jellyfin.presentation.components

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.HomeTrouble
import dev.jdtech.jellyfin.film.presentation.OnPhone
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.rememberOfflineModeSwitch
import kotlinx.coroutines.delay

/** Whose Home it is that can't load, for what [NoConnectionPage] says. */
enum class NoConnectionServer(
    @param:StringRes val noAnswer: Int,
    @param:PluralsRes val toPlay: Int,
    @param:StringRes val nothing: Int,
) {
    TUBEARCHIVIST(
        CoreR.string.no_answer_ta,
        CoreR.plurals.no_connection_videos,
        CoreR.string.no_connection_nothing_ta,
    ),
    JRWI(
        CoreR.string.no_answer_jrwi,
        CoreR.plurals.no_connection_episodes,
        CoreR.string.no_connection_nothing_jrwi,
    ),
}

/**
 * In the place of a Home that couldn't load (mockup A of "No connection on Home"): what's the
 * matter, what's on the phone, and offline mode to go on with that, or to try again.
 */
@Composable
fun NoConnectionPage(
    trouble: HomeTrouble,
    server: NoConnectionServer,
    retrying: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val switchTo = rememberOfflineModeSwitch()
    // Shown to be trying for a moment, also when it's clear at once that it's no use
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(asked) {
        if (asked) {
            delay(ASKED_MS)
            asked = false
        }
    }
    val trying = retrying || asked
    val noNetwork = trouble.reason == HomeTrouble.Reason.NO_CONNECTION
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Without its picture where it wouldn't fit, such as on a phone held sideways
        val roomy = maxHeight >= ROOMY_HEIGHT
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier =
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(MaterialTheme.spacings.default),
        ) {
            if (roomy) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(88.dp)
                            .clip(LocalPillShape.current)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (noNetwork) CoreR.drawable.ic_wifi_off
                                else CoreR.drawable.ic_server
                            ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Spacer(Modifier.height(MaterialTheme.spacings.default))
            }
            Text(
                text =
                    stringResource(if (noNetwork) CoreR.string.no_connection else server.noAnswer),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(MaterialTheme.spacings.small))
            Text(
                text =
                    listOfNotNull(
                            if (noNetwork) null else stringResource(CoreR.string.no_answer_why),
                            onPhoneText(trouble.onPhone, server),
                        )
                        .joinToString(" "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = PAGE_WIDTH),
            )
            Spacer(Modifier.height(MaterialTheme.spacings.default))
            Column(
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = Modifier.widthIn(max = PAGE_WIDTH),
            ) {
                if (trouble.onPhone.any) {
                    Button(
                        onClick = { switchTo(true) },
                        shape = LocalPillShape.current,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_server_off),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(stringResource(CoreR.string.offline_mode_turn_on))
                    }
                }
                FilledTonalButton(
                    onClick = {
                        if (!trying) {
                            asked = true
                            onRetry()
                        }
                    },
                    shape = LocalPillShape.current,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    if (trying) {
                        CircularProgressIndicator(
                            color = LocalContentColor.current,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                    }
                    Text(stringResource(CoreR.string.retry))
                }
            }
        }
    }
}

@Composable
private fun onPhoneText(onPhone: OnPhone, server: NoConnectionServer): String =
    when {
        onPhone.toPlay > 0 -> pluralStringResource(server.toPlay, onPhone.toPlay, onPhone.toPlay)
        onPhone.toRead > 0 ->
            pluralStringResource(
                CoreR.plurals.no_connection_posts,
                onPhone.toRead,
                onPhone.toRead,
            )
        else -> stringResource(server.nothing)
    }

// The last trouble there was, so the line still says it while it goes away
private class LastTrouble {
    var trouble: HomeTrouble? = null
}

/**
 * A line under a Home's bar once the connection went with the page in, until it's back. The page
 * itself stays as it is.
 */
@Composable
fun NoConnectionLine(trouble: HomeTrouble?) {
    val switchTo = rememberOfflineModeSwitch()
    val shown = trouble?.takeIf { it.loaded }
    val last = remember { LastTrouble() }
    if (shown != null) last.trouble = shown
    AnimatedVisibility(
        visible = shown != null,
        enter = expandVertically(tween(LINE_MS)),
        exit = shrinkVertically(tween(LINE_MS)),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = MaterialTheme.spacings.medium, end = 4.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_wifi_off),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(CoreR.string.no_connection),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (last.trouble?.onPhone?.any == true) {
                    val turnOn = stringResource(CoreR.string.offline_mode_turn_on)
                    TextButton(
                        onClick = { switchTo(true) },
                        modifier = Modifier.semantics { onClick(label = turnOn, action = null) },
                    ) {
                        Text(stringResource(CoreR.string.offline_mode_name))
                    }
                }
            }
        }
    }
}

private val PAGE_WIDTH = 280.dp

// As tall as the page is with its picture, at the usual text size
private val ROOMY_HEIGHT = 380.dp

private const val LINE_MS = 250

private const val ASKED_MS = 700L
