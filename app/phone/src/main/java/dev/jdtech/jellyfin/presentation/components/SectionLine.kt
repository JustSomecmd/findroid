package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What the part of the page under it holds, [text] centred between two lines. With [jrwi] in
 * capitals between the diamonds of JRWI's look.
 */
@Composable
fun SectionLine(
    text: String,
    color: Color,
    thickness: Dp,
    modifier: Modifier = Modifier,
    lineColor: Color = color,
    jrwi: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (jrwi) 10.dp else 14.dp),
    ) {
        val line = Modifier.weight(1f).height(thickness).background(lineColor, CircleShape)
        val diamond = Modifier.size(8.dp).rotate(45f).background(lineColor)
        Box(line)
        if (jrwi) Box(diamond)
        Text(
            text = if (jrwi) text.uppercase() else text,
            color = color,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (jrwi) Box(diamond)
        Box(line)
    }
}
