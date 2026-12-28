package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * The buttons under the hero, side by side: Watch Later and Playlists on Home, the queue and what's
 * unavailable on YouTube on its server side. Each takes the modifier [content] is given, for an
 * equal share of the row.
 */
@Composable
internal fun TaShortcutRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.(shared: Modifier) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.fillMaxWidth(),
    ) {
        // A share of the row, up to the widest a shortcut gets
        content(Modifier.weight(1f, fill = false).widthIn(max = SHORTCUT_MAX_WIDTH))
    }
}

// As wide as a shortcut gets: held sideways or on a tablet, the rest of the row is left empty.
// Shortcuts that weigh without filling take this or the room they get, whichever is less, as their
// names stretch to fill them.
private val SHORTCUT_MAX_WIDTH = 280.dp

// How far Material fades what can't be tapped
private const val DISABLED_ALPHA = 0.38f

/**
 * One of the buttons in a [TaShortcutRow]: its [icon], its name, and a number in a [badge]. What
 * stands out in it is in [highlight], with [onHighlight] on that.
 */
@Composable
internal fun TaShortcut(
    label: String,
    description: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    enabled: Boolean = true,
    highlight: Color = MaterialTheme.colorScheme.primary,
    onHighlight: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier =
            modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                contentDescription = description
                if (!enabled) disabled()
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) {
                Surface(shape = CircleShape, color = highlight) {
                    Text(
                        text = badge,
                        style =
                            MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = onHighlight,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
