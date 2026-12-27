package dev.jdtech.jellyfin.presentation.coordinator

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.account.SharedGroup
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPing
import dev.jdtech.jellyfin.coordinator.CoordinatorProgressWrites
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicRule
import dev.jdtech.jellyfin.coordinator.CoordinatorWatchedRule
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.coordinator.CoordinatorSettingsState
import dev.jdtech.jellyfin.film.presentation.coordinator.CoordinatorSettingsViewModel
import dev.jdtech.jellyfin.film.presentation.coordinator.OfferedServer
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.settings.components.ConnectedText
import dev.jdtech.jellyfin.presentation.settings.components.ServerConnection
import dev.jdtech.jellyfin.presentation.settings.components.ServerConnectionState
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.TaNumberDialog
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The media coordinator's address and this phone's device token, and UnifiedPush for its events
 * while the app is closed. Each part is used only when the coordinator says it has it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoordinatorSettingsScreen(
    navigateBack: () -> Unit,
    viewModel: CoordinatorSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val coordinatorSubscribers by viewModel.coordinatorSubscribers.collectAsStateWithLifecycle()
    val topics by viewModel.topics.collectAsStateWithLifecycle()

    ObserveAsEvents(viewModel.messages) { message ->
        val text =
            when (message) {
                CoordinatorSettingsViewModel.SAVED -> CoreR.string.coordinator_saved
                CoordinatorSettingsViewModel.NO_DISTRIBUTOR -> CoreR.string.coordinator_push_none
                CoordinatorSettingsViewModel.TEST_SENT -> CoreR.string.coordinator_push_test_sent
                CoordinatorSettingsViewModel.SERVER_TA_FILLED ->
                    CoreR.string.coordinator_server_ta_filled
                CoordinatorSettingsViewModel.SERVER_ARCHIVER_FILLED ->
                    CoreR.string.coordinator_server_archiver_filled
                CoordinatorSettingsViewModel.RULE_SAVED -> CoreR.string.coordinator_rule_saved
                else -> null
            }
        text?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(CoreR.string.coordinator_title)) },
                navigationIcon = { BackButton(onClick = navigateBack) },
                windowInsets = TopBarInsets,
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = TopBarInsets,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier.padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(MaterialTheme.spacings.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            Text(
                text = stringResource(CoreR.string.coordinator_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ServerConnection(
                state =
                    ServerConnectionState(
                        url = state.url,
                        token = state.token,
                        connected = state.connected,
                        checking = state.checking,
                        error =
                            if (state.refused) stringResource(CoreR.string.coordinator_refused)
                            else state.error,
                    ),
                exampleUrl = "http://192.168.1.10:8095",
                tokenHint = stringResource(CoreR.string.coordinator_token_hint),
                onUrlChange = viewModel::onUrlChange,
                onTokenChange = viewModel::onTokenChange,
                onConnect = { viewModel.connect() },
                onDisconnect = { viewModel.disconnect() },
                urlLabel = stringResource(CoreR.string.coordinator_address),
                tokenLabel = stringResource(CoreR.string.coordinator_token),
            ) {
                state.ping?.let { CoordinatorConnectedText(it) }
            }
            if (state.url.isNotBlank()) {
                TextButton(
                    onClick = {
                        val url = state.url.trim().trimEnd('/')
                        runCatching {
                            uriHandler.openUri(if (url.startsWith("http")) url else "http://$url")
                        }
                    }
                ) {
                    Text(stringResource(CoreR.string.coordinator_open_page))
                }
            }

            if (state.connected && state.ping != null) {
                WatchedRuleSection(state = state, onSave = viewModel::setWatchedRule)
                if (state.subscribersOffered) {
                    SubscribersSection(
                        coordinators = coordinatorSubscribers,
                        fromYoutube = state.subscribersFromYoutube,
                        onPick = viewModel::setCoordinatorSubscribers,
                    )
                }
                topics?.let { topics ->
                    ChannelsTabSection(
                        rule = topics.rule,
                        error = state.topicRuleError,
                        onSave = viewModel::setTopicRule,
                    )
                }
                PushSection(
                    state = state,
                    onEnable = { context.findActivity()?.let(viewModel::enablePush) },
                    onDisable = viewModel::disablePush,
                    onTest = viewModel::testPush,
                )
                ServersSection(state = state, onUse = viewModel::useServer)
                AccountSection(
                    state = state,
                    onDeviceOnly = viewModel::setDeviceOnly,
                    onSend = viewModel::sendThisPhone,
                    onTake = viewModel::takeCoordinators,
                )
                if (state.backupOffered) ConfigBackupSection()
            }

            Spacer(Modifier.height(MaterialTheme.spacings.medium))
            Text(
                text = stringResource(CoreR.string.coordinator_what),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(CoreR.string.coordinator_what_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Who the phone is to the coordinator, and since phase 3 who writes the progress. */
@Composable
private fun CoordinatorConnectedText(ping: CoordinatorPing) {
    val version = ping.version ?: "?"
    ConnectedText(
        ping.device?.name?.let {
            stringResource(CoreR.string.coordinator_connected_as, it, version)
        } ?: stringResource(CoreR.string.coordinator_connected, version)
    )
    if (CoordinatorFeature.PROGRESS in ping.features) {
        Text(
            text =
                stringResource(
                    when (ping.progressWrites) {
                        CoordinatorProgressWrites.ON -> CoreR.string.coordinator_progress_on
                        CoordinatorProgressWrites.OFF -> CoreR.string.coordinator_progress_off
                        else -> CoreR.string.coordinator_progress_log
                    }
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Addresses the coordinator has for servers this phone hasn't set up (phase 5). */
@Composable
private fun ServersSection(state: CoordinatorSettingsState, onUse: (OfferedServer) -> Unit) {
    if (state.offeredServers.isEmpty()) return
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_servers),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        text = stringResource(CoreR.string.coordinator_servers_summary),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.offeredServers.forEach { offered ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            Text(
                text =
                    stringResource(
                        when (offered.server) {
                            OfferedServer.Kind.TUBEARCHIVIST -> CoreR.string.coordinator_server_ta
                            OfferedServer.Kind.ARCHIVER -> CoreR.string.coordinator_server_archiver
                        },
                        offered.url,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { onUse(offered) }) {
                Text(stringResource(CoreR.string.coordinator_server_use))
            }
        }
    }
}

/**
 * When TubeArchivist videos count as watched: the coordinator's own rule (contract v0.15), the same
 * for every device, changed here or on the coordinator's Settings page.
 */
@Composable
private fun WatchedRuleSection(
    state: CoordinatorSettingsState,
    onSave: (leftSeconds: Double, shortPercent: Double) -> Unit,
) {
    if (!state.watchedRuleOffered) return
    val rule = state.watchedRule ?: return
    var editing by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_rule),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        text =
            if (rule.leftSeconds <= 0 || rule.shortPercent <= 0) {
                stringResource(CoreR.string.coordinator_rule_end)
            } else {
                stringResource(
                    CoreR.string.coordinator_rule_now,
                    leftText(rule.leftSeconds),
                    number(rule.shortPercent),
                )
            },
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text =
            rule.device?.let { stringResource(CoreR.string.coordinator_rule_by, it) }
                ?: stringResource(CoreR.string.coordinator_rule_default),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.watchedRuleError?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    OutlinedButton(onClick = { editing = true }, enabled = !state.watchedRuleBusy) {
        Text(stringResource(CoreR.string.coordinator_rule_change))
    }
    if (editing) {
        WatchedRuleDialog(
            leftSeconds = rule.leftSeconds,
            shortPercent = rule.shortPercent,
            onDismiss = { editing = false },
            onSave = { left, percent ->
                editing = false
                onSave(left, percent)
            },
        )
    }
}

/**
 * From how many videos a channel that isn't followed is on the Channels tab by itself, rather than
 * only its videos among the topics (contract v0.22): the same for every device.
 */
@Composable
private fun ChannelsTabSection(
    rule: CoordinatorTopicRule,
    error: String?,
    onSave: (Int?) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val from = rule.channelVideos
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_channels_tab),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        text =
            if (from == null) stringResource(CoreR.string.coordinator_channels_tab_never)
            else pluralStringResource(CoreR.plurals.coordinator_channels_tab_from, from, from),
        style = MaterialTheme.typography.bodyMedium,
    )
    error?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    OutlinedButton(onClick = { editing = true }) {
        Text(stringResource(CoreR.string.coordinator_rule_change))
    }
    if (editing) {
        TaNumberDialog(
            title = stringResource(CoreR.string.coordinator_channels_tab_title),
            current = from?.toLong(),
            presets = listOf(2, 3, 5, 10, 20),
            noneLabel = stringResource(CoreR.string.coordinator_channels_tab_off),
            unit = null,
            onSave = { videos ->
                editing = false
                onSave(videos?.coerceIn(1, Int.MAX_VALUE.toLong())?.toInt())
            },
            onDismiss = { editing = false },
            forTubeArchivist = false,
        )
    }
}

/** Whose subscriber counts the channels show: the [coordinators], or TubeArchivist's own. */
@Composable
private fun SubscribersSection(
    coordinators: Boolean,
    fromYoutube: Boolean,
    onPick: (coordinators: Boolean) -> Unit,
) {
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_subscribers),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Column(modifier = Modifier.selectableGroup()) {
        SubscribersChoice(
            title = stringResource(CoreR.string.coordinator_title),
            summary =
                stringResource(
                    if (fromYoutube) CoreR.string.coordinator_subscribers_youtube
                    else CoreR.string.coordinator_subscribers_kept
                ),
            picked = coordinators,
            onPick = { onPick(true) },
        )
        SubscribersChoice(
            title = stringResource(CoreR.string.ta_tubearchivist),
            summary = stringResource(CoreR.string.coordinator_subscribers_ta),
            picked = !coordinators,
            onPick = { onPick(false) },
        )
    }
}

@Composable
private fun SubscribersChoice(
    title: String,
    summary: String,
    picked: Boolean,
    onPick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .selectable(selected = picked, role = Role.RadioButton, onClick = onPick)
                .heightIn(min = 48.dp)
                .padding(vertical = MaterialTheme.spacings.small),
    ) {
        RadioButton(selected = picked, onClick = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WatchedRuleDialog(
    leftSeconds: Double,
    shortPercent: Double,
    onDismiss: () -> Unit,
    onSave: (Double, Double) -> Unit,
) {
    var left by rememberSaveable { mutableStateOf(number(leftSeconds)) }
    var percent by rememberSaveable { mutableStateOf(number(shortPercent)) }
    val leftValue = left.trim().replace(',', '.').toDoubleOrNull()
    val percentValue = percent.trim().replace(',', '.').toDoubleOrNull()
    val leftOk = leftValue != null && leftValue in 0.0..CoordinatorWatchedRule.MAX_LEFT_SECONDS
    val percentOk =
        percentValue != null && percentValue in 0.0..CoordinatorWatchedRule.MAX_SHORT_PERCENT
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CoreR.string.coordinator_rule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                Text(
                    text = stringResource(CoreR.string.coordinator_rule_summary),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = left,
                    onValueChange = { left = it },
                    label = { Text(stringResource(CoreR.string.coordinator_rule_left)) },
                    supportingText = {
                        Text(stringResource(CoreR.string.coordinator_rule_left_hint))
                    },
                    isError = !leftOk,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = percent,
                    onValueChange = { percent = it },
                    label = { Text(stringResource(CoreR.string.coordinator_rule_percent)) },
                    supportingText = {
                        Text(stringResource(CoreR.string.coordinator_rule_percent_hint))
                    },
                    isError = !percentOk,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (leftValue != null && percentValue != null) onSave(leftValue, percentValue)
                },
                enabled = leftOk && percentOk,
            ) {
                Text(stringResource(CoreR.string.coordinator_rule_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.cancel)) }
        },
    )
}

// "2 min", "90 s" or "1 min 30 s"
@Composable
private fun leftText(seconds: Double): String {
    val whole = seconds.roundToInt()
    val minutes = whole / 60
    val rest = whole % 60
    return when {
        minutes == 0 -> stringResource(CoreR.string.coordinator_rule_seconds, rest)
        rest == 0 -> stringResource(CoreR.string.coordinator_rule_minutes, minutes)
        else -> stringResource(CoreR.string.coordinator_rule_minutes_seconds, minutes, rest)
    }
}

// A number as it was set, without a trailing ".0"
private fun number(value: Double): String {
    val whole = value.roundToLong()
    return if (value == whole.toDouble()) whole.toString() else value.toString()
}

/** The settings shared through the coordinator (phase 5), each group kept here if wanted. */
@Composable
private fun AccountSection(
    state: CoordinatorSettingsState,
    onDeviceOnly: (SharedGroup, Boolean) -> Unit,
    onSend: () -> Unit,
    onTake: () -> Unit,
) {
    if (!state.settingsOffered) return
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_account),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        text = stringResource(CoreR.string.coordinator_account_summary),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.needsChoice) {
        Text(
            text = stringResource(CoreR.string.coordinator_account_choice),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            OutlinedButton(onClick = onSend) {
                Text(stringResource(CoreR.string.coordinator_account_send))
            }
            Button(onClick = onTake) { Text(stringResource(CoreR.string.coordinator_account_take)) }
        }
    }
    SharedGroup.entries.forEach { group ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            Text(
                text =
                    stringResource(
                        when (group) {
                            SharedGroup.ACCENT -> CoreR.string.coordinator_account_accent
                            SharedGroup.PLAYER -> CoreR.string.coordinator_account_player
                            SharedGroup.SHOW_COLORS -> CoreR.string.coordinator_account_show_colors
                            SharedGroup.LANGUAGES -> CoreR.string.coordinator_account_languages
                        }
                    ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = group !in state.deviceOnly,
                onCheckedChange = { shared -> onDeviceOnly(group, !shared) },
            )
        }
    }
}

/** UnifiedPush: the coordinator's events while the app is closed, by way of the ntfy app. */
@Composable
private fun PushSection(
    state: CoordinatorSettingsState,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onTest: () -> Unit,
) {
    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_push),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    if (!state.pushOffered) {
        Text(
            text = stringResource(CoreR.string.coordinator_push_not_offered),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val push = state.push
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        Text(
            text = stringResource(CoreR.string.coordinator_push_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = push.enabled,
            onCheckedChange = { on -> if (on) onEnable() else onDisable() },
        )
    }
    if (push.enabled) {
        val status =
            when {
                push.registered ->
                    stringResource(
                        CoreR.string.coordinator_push_on,
                        push.endpoint?.let { Uri.parse(it).host } ?: "?",
                    )
                push.endpoint == null -> stringResource(CoreR.string.coordinator_push_waiting)
                else -> stringResource(CoreR.string.coordinator_push_not_handed)
            }
        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium,
            color =
                if (push.registered) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        push.error?.let {
            Text(
                text = stringResource(CoreR.string.coordinator_push_error, it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (push.registered) {
            OutlinedButton(onClick = onTest, enabled = !state.pushBusy) {
                if (state.pushBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(CoreR.string.coordinator_push_test))
                }
            }
        }
        state.pushError?.let {
            Text(
                text = stringResource(CoreR.string.coordinator_push_test_failed, it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
