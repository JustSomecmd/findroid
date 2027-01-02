package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.jrwi.JrwiComment
import kotlinx.coroutines.delay

/** The comment a page was opened at, which lights up for a moment once it's in view. */
@Stable
internal class FoundComment(val id: String) {
    private val light = Animatable(0f)

    suspend fun lightUp() {
        light.animateTo(LIGHT, tween(FADE_IN_MS))
        delay(STAYS_MS)
        light.animateTo(0f, tween(FADE_OUT_MS))
    }

    /** For its row. */
    fun lit(): Modifier =
        Modifier.drawBehind {
            if (light.value > 0f) drawRect(JrwiColors.Accent, alpha = light.value)
        }

    private companion object {
        const val LIGHT = 0.18f
        const val FADE_IN_MS = 200
        const val STAYS_MS = 1_200L
        const val FADE_OUT_MS = 900
    }
}

/**
 * Takes the page's [list] to the comment [id] of those [shown] last in it, once all [comments] are
 * in: they're in the order of their likes, so it has no place before. Once only, not again on
 * coming back to the page. Null without one to show.
 */
@Composable
internal fun rememberFoundComment(
    id: String?,
    comments: TaListState<JrwiComment>,
    shown: List<FlatComment>,
    list: LazyListState,
): FoundComment? {
    if (id == null) return null
    val found = remember(id) { FoundComment(id) }
    var reached by rememberSaveable(id) { mutableStateOf(false) }
    val above = with(LocalDensity.current) { SHOWN_ABOVE.roundToPx() }
    val complete = comments.page > 0 && !comments.hasMore
    LaunchedEffect(id, complete) {
        if (!complete || reached) return@LaunchedEffect
        val place = shown.indexOfFirst { it.comment.id == id }
        if (place < 0) return@LaunchedEffect
        reached = true
        // The list counts them from its next layout on
        repeat(2) { withFrameNanos {} }
        list.scrollToItem(list.layoutInfo.totalItemsCount - shown.size + place, -above)
        found.lightUp()
    }
    return found
}

// Enough of what comes before it to see where it stands
private val SHOWN_ABOVE = 72.dp
