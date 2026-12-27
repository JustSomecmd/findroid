package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Where [sleep] will stop what plays, on the bar to seek along of either player: a tick across it
 * with a small moon over it, in the accent. Nothing without a timer, or when what plays ends before
 * that. Laid over the bar, which runs along its middle and starts and ends [inset] from its sides.
 */
@Composable
internal fun SleepMark(sleep: SleepTimerControl, inset: Dp, modifier: Modifier = Modifier) {
    val timer by sleep.timer.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Asked for again and again, as it moves along with a skip, the speed, and time spent paused
    val stopsAt by
        produceState(sleep.stopsAtFraction(), timer, lifecycle) {
            value = sleep.stopsAtFraction()
            if (timer == null) return@produceState
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = sleep.stopsAtFraction()
                    delay(REFRESH_MS)
                }
            }
        }
    val fraction = stopsAt ?: return
    val accent = LocalPlayerLook.current.accent
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GAP),
        modifier =
            modifier.layout { measurable, constraints ->
                val mark = measurable.measure(Constraints())
                val along = constraints.maxWidth - 2 * inset.toPx()
                val x = inset.toPx() + along * fraction - mark.width / 2f
                // The tick's middle on the bar's
                val y = constraints.maxHeight / 2f + TICK_HEIGHT.toPx() / 2f - mark.height
                layout(constraints.maxWidth, constraints.maxHeight) {
                    mark.placeRelative(x.roundToInt(), y.roundToInt())
                }
            },
    ) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_moon_filled),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(MOON),
        )
        Box(modifier = Modifier.size(TICK_WIDTH, TICK_HEIGHT).background(accent, CircleShape))
    }
}

private val MOON = 12.dp
private val GAP = 1.dp
private val TICK_WIDTH = 3.dp
private val TICK_HEIGHT = 12.dp
private const val REFRESH_MS = 250L
