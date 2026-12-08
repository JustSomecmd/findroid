package dev.jdtech.jellyfin.presentation.settings.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.components.BaseDialog
import dev.jdtech.jellyfin.presentation.theme.darkScheme
import dev.jdtech.jellyfin.presentation.theme.lightScheme
import dev.jdtech.jellyfin.presentation.theme.parseAccentHex
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.theme.toAccentHex
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect

/**
 * The accent color picker: the presets as a grid of swatches, and below them a color of one's own,
 * typed as hex or set with hue, saturation and lightness sliders. A custom color is kept as
 * `#RRGGBB` in the same setting as the presets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentPickerDialog(
    preference: PreferenceSelect,
    onUpdate: (value: String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val values = stringArrayResource(preference.optionValues)
    val names = stringArrayResource(preference.options)
    val swatches = preference.optionColors?.let { stringArrayResource(it) } ?: emptyArray()
    val original =
        if (MaterialTheme.colorScheme.background.luminance() < 0.5f) darkScheme.primary
        else lightScheme.primary
    val current = preference.value
    val currentCustom = current?.let { parseAccentHex(it) }?.takeIf { current !in values }

    // The custom color being made, from the current one (custom, preset or the app's own)
    val start =
        currentCustom
            ?: values.indexOf(current).takeIf { it >= 0 }?.let { parseAccentHex(swatches[it]) }
            ?: original
    val startHsl = remember { FloatArray(3).also { ColorUtils.colorToHSL(start.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(startHsl[0]) }
    var saturation by remember { mutableFloatStateOf(startHsl[1]) }
    var lightness by remember { mutableFloatStateOf(startHsl[2]) }
    var hexText by remember { mutableStateOf(start.toAccentHex()) }
    val typed = parseAccentHex(hexText)
    val custom = Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, lightness)))

    fun setFromSliders(h: Float = hue, s: Float = saturation, l: Float = lightness) {
        hue = h
        saturation = s
        lightness = l
        hexText = Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l))).toAccentHex()
    }

    BaseDialog(
        title = stringResource(preference.nameStringResource),
        onDismiss = onDismissRequest,
    ) {
        Column(
            modifier =
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = MaterialTheme.spacings.default)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                values.forEachIndexed { i, value ->
                    Swatch(
                        color = parseAccentHex(swatches.getOrElse(i) { "" }) ?: original,
                        name = names[i],
                        selected = value == current,
                        onClick = { onUpdate(value) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.default))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.default))
            Text(
                text = stringResource(SettingsR.string.accent_custom),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.medium))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier.size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(typed ?: custom)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(16.dp),
                            )
                )
                Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { text ->
                        hexText = text.take(7)
                        parseAccentHex(hexText)?.let { color ->
                            val hsl = FloatArray(3)
                            ColorUtils.colorToHSL(color.toArgb(), hsl)
                            hue = hsl[0]
                            saturation = hsl[1]
                            lightness = hsl[2]
                        }
                    },
                    label = { Text(stringResource(SettingsR.string.accent_hex)) },
                    placeholder = { Text(stringResource(SettingsR.string.accent_hex_hint)) },
                    isError = typed == null,
                    supportingText =
                        if (typed == null) {
                            { Text(stringResource(SettingsR.string.accent_hex_invalid)) }
                        } else null,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                        ),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
            GradientSlider(
                label = stringResource(SettingsR.string.accent_hue),
                value = hue,
                range = 0f..360f,
                colors =
                    (0..6).map { Color(ColorUtils.HSLToColor(floatArrayOf(it * 60f, 1f, 0.5f))) },
                onChange = { setFromSliders(h = it) },
            )
            GradientSlider(
                label = stringResource(SettingsR.string.accent_saturation),
                value = saturation,
                range = 0f..1f,
                colors =
                    listOf(0f, 1f).map {
                        Color(ColorUtils.HSLToColor(floatArrayOf(hue, it, lightness)))
                    },
                onChange = { setFromSliders(s = it) },
            )
            GradientSlider(
                label = stringResource(SettingsR.string.accent_lightness),
                value = lightness,
                range = 0.1f..0.9f,
                colors =
                    listOf(0.1f, 0.5f, 0.9f).map {
                        Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, it)))
                    },
                onChange = { setFromSliders(l = it) },
            )
        }
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(
                        horizontal = MaterialTheme.spacings.default,
                        vertical = MaterialTheme.spacings.medium,
                    ),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismissRequest) { Text(stringResource(android.R.string.cancel)) }
            Spacer(modifier = Modifier.width(MaterialTheme.spacings.small))
            Button(
                onClick = { typed?.let { onUpdate(it.toAccentHex()) } },
                enabled = typed != null,
            ) {
                Text(stringResource(SettingsR.string.accent_use_custom))
            }
        }
    }
}

/** One preset: a filled circle, ringed and ticked when it's the accent in use. */
@Composable
private fun Swatch(color: Color, name: String, selected: Boolean, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        modifier =
            Modifier.size(44.dp)
                .clip(CircleShape)
                .then(if (selected) Modifier.border(2.dp, ring, CircleShape) else Modifier)
                .padding(if (selected) 4.dp else 0.dp)
                .clip(CircleShape)
                .background(color)
                .clickable(role = Role.RadioButton, onClick = onClick)
                .semantics {
                    contentDescription = name
                    this.selected = selected
                },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_check),
                contentDescription = null,
                tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** A slider over a strip showing the colors it runs through. */
@Composable
private fun GradientSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    colors: List<Color>,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = MaterialTheme.spacings.small)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(12.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(colors))
            )
            Slider(
                value = value.coerceIn(range),
                onValueChange = onChange,
                valueRange = range,
                colors =
                    SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
            )
        }
    }
}
