package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsViewModel
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.rememberKept
import kotlinx.coroutines.launch

/**
 * Each show with its two colours, to pick by hand: its main colour, behind it on the Shows tab, and
 * its accent, on its number there and in place of the purple on its page. Left automatic, they come
 * from the show's poster.
 */
@Composable
fun JrwiShowColorSettings(viewModel: JrwiShowsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }
    val colors = rememberJrwiShowColors()
    ReadShowColors(state.shows)
    val context = LocalContext.current
    val pictures = rememberKept { jrwiShowPictures() }
    val scope = rememberCoroutineScope()
    // The show and which of its colours is being picked
    var picking by remember { mutableStateOf<Pair<JrwiShow, Boolean>?>(null) }
    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = Modifier.padding(top = MaterialTheme.spacings.medium),
    ) {
        HorizontalDivider(color = JrwiColors.LineSoft)
        Text(
            text = stringResource(CoreR.string.jrwi_show_colours_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        Text(
            text = stringResource(CoreR.string.jrwi_show_colours_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = JrwiColors.Muted,
        )
        state.shows.forEach { show ->
            val own = show.poster ?: show.banner
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                JrwiImage(
                    path =
                        rememberShowPicture(
                            show.id,
                            show.image ?: own ?: state.showPictures[show.id],
                        ),
                    contentScale = if (own == null) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.width(56.dp).aspectRatio(16f / 9f).clip(JrwiShape),
                )
                Spacer(Modifier.width(MaterialTheme.spacings.medium))
                Text(
                    text = show.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ColourChoice(
                    label = stringResource(CoreR.string.jrwi_show_colour_main),
                    colour = colors.main(show.id) ?: JrwiPurple.Card,
                    picked = colors.pickedMain(show.id) != null,
                    onClick = { picking = show to true },
                )
                ColourChoice(
                    label = stringResource(CoreR.string.jrwi_show_colour_accent),
                    colour = colors.accent(show.id) ?: JrwiPurple.Accent,
                    picked = colors.pickedAccent(show.id) != null,
                    onClick = { picking = show to false },
                )
            }
        }
    }
    picking?.let { (show, main) ->
        ColourDialog(
            title =
                stringResource(
                    if (main) CoreR.string.jrwi_show_colour_main_title
                    else CoreR.string.jrwi_show_colour_accent_title,
                    show.name,
                ),
            current = if (main) colors.main(show.id) else colors.accent(show.id),
            presets = if (main) MAIN_PRESETS else ACCENT_PRESETS,
            onPick = { picked ->
                if (main) colors.setMain(show.id, picked) else colors.setAccent(show.id, picked)
                // Back to the poster's, which may have changed since the colour was picked
                if (picked == null) {
                    scope.launch { colors.read(context, pictures, show, asked = true) }
                }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

/** One of a show's colours as a swatch with its name under it, marked when it's picked by hand. */
@Composable
private fun ColourChoice(label: String, colour: Color, picked: Boolean, onClick: () -> Unit) {
    val automatic = stringResource(CoreR.string.jrwi_show_colour_automatic)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.clip(JrwiShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = if (picked) label else "$label, $automatic" }
                .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(36.dp)
                    .clip(JrwiShape)
                    .background(colour)
                    .border(1.dp, JrwiColors.Line, JrwiShape),
        ) {
            // An automatic one shows where it comes from
            if (!picked) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_sparkles),
                    contentDescription = null,
                    tint = if (colour.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = JrwiColors.Muted,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * Picks a colour: one of [presets], or any written as a hex code such as #3B1F5C. Automatic goes
 * back to the show's poster's.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColourDialog(
    title: String,
    current: Color?,
    presets: List<Color>,
    onPick: (Color?) -> Unit,
    onDismiss: () -> Unit,
) {
    var hex by rememberSaveable { mutableStateOf(current?.let { toHex(it) } ?: "") }
    val typed = parseHex(hex)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { preset ->
                        val chosen = typed == preset
                        Box(
                            modifier =
                                Modifier.size(40.dp)
                                    .clip(JrwiShape)
                                    .background(preset)
                                    .border(
                                        if (chosen) 3.dp else 1.dp,
                                        if (chosen) Color.White else JrwiColors.Line,
                                        JrwiShape,
                                    )
                                    .clickable(role = Role.RadioButton) { hex = toHex(preset) }
                                    .semantics { contentDescription = toHex(preset) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { hex = it.trim().take(7) },
                        label = { Text(stringResource(CoreR.string.jrwi_show_colour_hex)) },
                        placeholder = { Text("#3B1F5C") },
                        singleLine = true,
                        isError = hex.isNotEmpty() && typed == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(MaterialTheme.spacings.medium))
                    Box(
                        modifier =
                            Modifier.size(48.dp)
                                .clip(JrwiShape)
                                .background(typed ?: Color.Transparent)
                                .border(1.dp, JrwiColors.Line, JrwiShape)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(typed) }, enabled = typed != null) {
                Text(stringResource(CoreR.string.jrwi_show_colour_use))
            }
        },
        dismissButton = {
            TextButton(onClick = { onPick(null) }) {
                Text(stringResource(CoreR.string.jrwi_show_colour_automatic))
            }
        },
    )
}

private fun toHex(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)

private fun parseHex(text: String): Color? {
    val digits = text.removePrefix("#")
    if (digits.length != 6) return null
    val rgb = digits.toIntOrNull(16) ?: return null
    return Color(0xFF000000.toInt() or rgb)
}

// Deep colours for behind a spread, with white text on them, and light ones for its accent
private val MAIN_PRESETS =
    listOf(
            0x3B1F5C,
            0x24345F,
            0x1F4A5A,
            0x1F5A55,
            0x234A2C,
            0x4A4A14,
            0x6B5A12,
            0x6B3A12,
            0x7A2E1F,
            0x6B1F3A,
            0x5A1F5C,
            0x2B2D3A,
        )
        .map { Color(0xFF000000.toInt() or it) }

private val ACCENT_PRESETS =
    listOf(
            0xD9B8FF,
            0xA9C2FF,
            0x8FD8FF,
            0x8FF0E2,
            0xA8F0A0,
            0xE8F08F,
            0xFFE46B,
            0xFFC79A,
            0xFFB49A,
            0xFFA8C8,
            0xF4A8FF,
            0xF4E434,
        )
        .map { Color(0xFF000000.toInt() or it) }
