package dev.jdtech.jellyfin.presentation.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZoomRoomTest {
    /** A 16:9 video on a phone held sideways, with a bar of 240 at each side. */
    private val sideways =
        ZoomRoom(roomWidth = 2400, roomHeight = 1080, width = 1920, height = 1080)

    /** The same phone held upright. */
    private val upright = ZoomRoom(roomWidth = 1080, roomHeight = 2400, width = 1080, height = 608)

    private fun ZoomRoom.zoomed(by: Float, atX: Float = 0f, atY: Float = 0f) =
        pinched(ZoomPlace(), by, atX, atY, atX, atY)

    private fun assertPlace(scale: Float, x: Float, y: Float, place: ZoomPlace) {
        assertEquals(scale, place.scale, 0.001f)
        assertEquals(x, place.x, 0.5f)
        assertEquals(y, place.y, 0.5f)
    }

    @Test
    fun `what's between the fingers stays there`() {
        val place = sideways.zoomed(3f, atX = 400f, atY = -200f)
        assertPlace(3f, -800f, 400f, place)
        // The part of the picture under the fingers, before and after
        assertEquals(400f, (400f - place.x) / place.scale, 0.5f)
        assertEquals(-200f, (-200f - place.y) / place.scale, 0.5f)
    }

    @Test
    fun `fingers that go along move the picture as they zoom`() {
        assertPlace(
            2f,
            100f,
            50f,
            sideways.pinched(ZoomPlace(), 2f, fromX = 0f, fromY = 0f, toX = 100f, toY = 50f),
        )
    }

    @Test
    fun `at the side it stays under the fingers however many steps they take`() {
        // While it's hardly larger the picture is held in the middle, and can't go along yet
        var place = ZoomPlace()
        repeat(20) { place = sideways.pinched(place, 1.04f, -480f, 0f, -480f, 0f) }
        val scale = place.scale
        assertPlace(scale, sideways.zoomed(scale, atX = -480f).x, 0f, sideways.keptIn(place))
    }

    @Test
    fun `no edge of the picture comes away from the screen's`() {
        // Twice as large it's 3840 by 2160, so 720 and 540 hang over at each side
        assertPlace(2f, 720f, -540f, sideways.moved(sideways.zoomed(2f), 5000f, -5000f))
    }

    @Test
    fun `a side that's shorter than the screen's stays in the middle`() {
        // Twice as large on an upright phone the video is 1216 high, on a screen of 2400
        assertPlace(2f, 300f, 0f, upright.moved(upright.zoomed(2f), 300f, 300f))
    }

    @Test
    fun `it goes from whole to eight times as large`() {
        assertEquals(8f, sideways.zoomed(20f).scale)
        val back = sideways.pinched(sideways.zoomed(3f, 400f), 0.1f, 0f, 0f, 0f, 0f)
        assertPlace(1f, 0f, 0f, sideways.keptIn(back))
    }

    @Test
    fun `filling the screen is for where most of the picture stays`() {
        assertTrue(sideways.canFill)
        assertFalse(upright.canFill)
        // A video in the screen's own shape fills it already
        assertFalse(ZoomRoom(2400, 1080, 2400, 1080).canFill)
        assertPlace(1.25f, 0f, 0f, sideways.placeAt(ZoomLevel.FILLED))
        assertPlace(1f, 0f, 0f, upright.placeAt(ZoomLevel.FILLED))
    }

    @Test
    fun `a small pinch goes from whole to filled and back`() {
        assertEquals(
            ZoomLevel.FILLED,
            sideways.levelOf(sideways.zoomed(1.1f), ZoomLevel.WHOLE),
        )
        assertEquals(ZoomLevel.WHOLE, sideways.levelOf(sideways.zoomed(1.1f), ZoomLevel.FILLED))
        // Hardly moved it stays as it was
        assertEquals(ZoomLevel.WHOLE, sideways.levelOf(sideways.zoomed(1.03f), ZoomLevel.WHOLE))
        assertEquals(ZoomLevel.FILLED, sideways.levelOf(sideways.zoomed(1.22f), ZoomLevel.FILLED))
    }

    @Test
    fun `just past filled it fills the screen, and further it stays as it is`() {
        assertEquals(ZoomLevel.FILLED, sideways.levelOf(sideways.zoomed(1.3f), ZoomLevel.WHOLE))
        assertEquals(ZoomLevel.CLOSE, sideways.levelOf(sideways.zoomed(1.5f), ZoomLevel.WHOLE))
        assertEquals(ZoomLevel.FILLED, sideways.levelOf(sideways.zoomed(1.2f), ZoomLevel.CLOSE))
    }

    @Test
    fun `where it can't fill the screen it stays at any size but nearly whole`() {
        assertEquals(ZoomLevel.CLOSE, upright.levelOf(upright.zoomed(1.2f), ZoomLevel.WHOLE))
        assertEquals(ZoomLevel.WHOLE, upright.levelOf(upright.zoomed(1.04f), ZoomLevel.CLOSE))
    }

    @Test
    fun `the same part shows after the screen turned`() {
        val place = sideways.moved(sideways.zoomed(3f), 960f, 0f)
        // Half the picture's width from its middle, times three
        assertPlace(3f, 540f, 0f, upright.sameAs(place, sideways))
    }
}
