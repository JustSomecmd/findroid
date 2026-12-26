package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val shapes = Shapes(extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(10.dp))

/**
 * Corners that stay the same on the JRWI pages, for the parts both modes share, such as the cards
 * on their Downloads pages. Anything else takes [MaterialTheme.shapes], which has JRWI's there.
 */
object SharedShapes {
    val Card = RoundedCornerShape(16.dp)
    val Tile = RoundedCornerShape(10.dp)
    val TilePicture = RoundedCornerShape(8.dp)
    val SmallPicture = RoundedCornerShape(6.dp)
    val Label = RoundedCornerShape(4.dp)
}
