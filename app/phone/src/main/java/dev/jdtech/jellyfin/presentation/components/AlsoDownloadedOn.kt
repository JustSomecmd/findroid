package dev.jdtech.jellyfin.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.coordinator.CoordinatorHolder
import dev.jdtech.jellyfin.coordinator.CoordinatorJrwiHolding
import dev.jdtech.jellyfin.core.R as CoreR

/**
 * "Also downloaded on" with the other devices the media coordinator knows hold a copy (phase 6),
 * and for a JRWI episode which version each holds. Nothing when there are none.
 */
@Composable
fun AlsoDownloadedOn(holders: List<CoordinatorHolder>, modifier: Modifier = Modifier) {
    if (holders.isEmpty()) return
    val names = holders.map { holder ->
        val kinds = holder.kinds.toSet()
        when {
            // Both versions, or not a JRWI item: just the device
            kinds.size != 1 -> holder.device
            CoordinatorJrwiHolding.AUDIO in kinds ->
                stringResource(CoreR.string.also_downloaded_as_audio, holder.device)
            else -> stringResource(CoreR.string.also_downloaded_as_video, holder.device)
        }
    }
    Text(
        text = stringResource(CoreR.string.also_downloaded_on, names.joinToString(", ")),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
