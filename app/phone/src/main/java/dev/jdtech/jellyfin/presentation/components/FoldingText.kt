package dev.jdtech.jellyfin.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.util.lerp
import dev.jdtech.jellyfin.presentation.film.components.FOLD_MILLIS
import kotlin.math.roundToInt

/**
 * A description that shows its first [lines] until it's tapped, and folds back to them with another
 * tap. All of its text stays there while it opens and folds, and only how much of it shows moves,
 * so what's under it goes along with it rather than after it. One that fits takes no taps.
 * [contentPadding] is inside what can be tapped.
 */
@Composable
fun FoldingText(
    text: AnnotatedString,
    lines: Int,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val share =
        animateFloatAsState(
            targetValue = if (open) 1f else 0f,
            animationSpec = tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
            label = "text fold",
        )
    val still by remember(share) { derivedStateOf { share.value == 0f } }
    val folded = !open && still
    // How tall its first lines are; 0 for a text that fits
    var foldedHeight by remember(text, lines) { mutableIntStateOf(0) }
    var folds by remember(text, lines) { mutableStateOf(open) }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (folded) lines else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result ->
            if (folded) {
                folds = result.hasVisualOverflow
                foldedHeight = if (folds) result.size.height else 0
            } else if (foldedHeight == 0 && result.lineCount > lines) {
                // Open from the start, as on coming back to the page
                foldedHeight = result.getLineBottom(lines - 1).roundToInt()
            }
        },
        modifier =
            modifier
                .then(if (folds) Modifier.clickable { open = !open } else Modifier)
                .padding(contentPadding)
                .clipToBounds()
                .layout { measurable, constraints ->
                    val all = measurable.measure(constraints)
                    val height =
                        if (folded || foldedHeight == 0) all.height
                        else lerp(foldedHeight.coerceAtMost(all.height), all.height, share.value)
                    layout(all.width, height) { all.place(0, 0) }
                },
    )
}
