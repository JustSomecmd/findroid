package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class SegmentMarkerTest {
    private class Player : SegmentMarker.Host {
        override var positionMs = 0L
        override val durationMs = 600_000L
        override var marked = emptyList<CoordinatorSegment>()

        override fun seekTo(positionMs: Long) {
            this.positionMs = positionMs
        }

        override var plays = false

        override fun play() {
            plays = true
        }

        override fun pause() {
            plays = false
        }

        override fun keepUp(held: Boolean) = Unit

        override fun save(segment: CoordinatorSegment) {
            marked = marked.filter { it.id != segment.id } + segment
        }

        override fun delete(segmentId: String) {
            marked = marked.filter { it.id != segmentId }
        }
    }

    private val player = Player()

    // What's started waits a while before it does anything, which is after the test
    private val marker = SegmentMarker(CoroutineScope(Dispatchers.Default), player)

    private val draft: Marking.Draft
        get() = assertIs<Marking.Draft>(marker.marking.value)

    private fun pressAt(seconds: Int): Boolean {
        player.positionMs = seconds * 1_000L
        return marker.press()
    }

    private fun markFrom(start: Int, end: Int) {
        pressAt(start)
        pressAt(end)
    }

    @Test
    fun `a press at its start and one at its end`() {
        assertTrue(pressAt(252))
        assertEquals(Marking.Started(252_000), marker.marking.value)
        assertTrue(pressAt(311))
        assertEquals(252_000L to 311_000L, draft.startMs to draft.endMs)
        marker.save()
        assertNull(marker.marking.value)
        val saved = player.marked.single()
        assertEquals(252.0 to 311.0, saved.start to saved.end)
        assertEquals("sponsor", saved.category)
    }

    @Test
    fun `it can be marked from its end back to its start`() {
        markFrom(311, 252)
        assertEquals(252_000L to 311_000L, draft.startMs to draft.endMs)
    }

    @Test
    fun `one that's too short isn't made`() {
        pressAt(252)
        assertFalse(marker.press())
        assertEquals(Marking.Started(252_000), marker.marking.value)
    }

    @Test
    fun `its ends stay in the video and apart`() {
        markFrom(1, 3)
        assertEquals(-1_000L, marker.shiftStart(-5_000))
        assertEquals(0L, draft.startMs)
        assertEquals(2_000L, marker.shiftStart(9_000))
        assertEquals(2_000L, draft.startMs)
        // What plays there shows
        assertEquals(2_000L, player.positionMs)
        marker.shiftEnd(-1_000)
        assertEquals(3_000L, draft.endMs)
        marker.shiftEnd(900_000)
        assertEquals(600_000L, draft.endMs)
    }

    @Test
    fun `an end goes to the millisecond, and is saved so`() {
        markFrom(10, 20)
        assertEquals(-30L, marker.shiftStart(-30))
        assertEquals(12L, marker.shiftEnd(12))
        marker.save()
        assertEquals(9.97 to 20.012, player.marked.single().let { it.start to it.end })
    }

    @Test
    fun `it stands still where an end is put, and plays on after`() {
        player.plays = true
        markFrom(10, 20)
        assertTrue(player.plays)
        marker.shiftEnd(40)
        assertFalse(player.plays)
        assertTrue(marker.placing)
        marker.save()
        assertTrue(player.plays)
        assertFalse(marker.placing)
    }

    @Test
    fun `paused it stays paused`() {
        markFrom(10, 20)
        marker.shiftEnd(40)
        marker.save()
        assertFalse(player.plays)
    }

    @Test
    fun `the end of the video waits for the card, and comes after it`() {
        assertFalse(marker.holdsEnd())
        markFrom(590, 599)
        assertTrue(marker.holdsEnd())
        assertFalse(player.plays)
        marker.save()
        assertTrue(player.plays)
        assertFalse(marker.holdsEnd())
    }

    @Test
    fun `put at the end while paused, it stays there after`() {
        markFrom(590, 599)
        marker.shiftEnd(5_000)
        assertEquals(600_000L, draft.endMs)
        assertTrue(marker.holdsEnd())
        marker.save()
        assertFalse(player.plays)
    }

    @Test
    fun `taken to the end with a start marked, the video waits there for the end`() {
        pressAt(590)
        player.plays = true
        player.positionMs = 600_000
        assertTrue(marker.holdsEnd(takenThere = true))
        assertFalse(player.plays)
        // ExoPlayer got there as well
        assertTrue(marker.holdsEnd())
        marker.press()
        assertEquals(600_000L, draft.endMs)
        assertFalse(player.plays)
        marker.save()
        // It played until then, so now it goes on to what follows
        assertTrue(player.plays)
    }

    @Test
    fun `taken there while paused, it stays there after`() {
        pressAt(590)
        player.positionMs = 600_000
        assertTrue(marker.holdsEnd(takenThere = true))
        marker.press()
        marker.save()
        assertFalse(player.plays)
    }

    @Test
    fun `a start that's forgotten doesn't keep the video from ending`() {
        pressAt(590)
        assertFalse(marker.holdsEnd())
        // Nor once they took it back from the end, or played on from there
        marker.holdsEnd(takenThere = true)
        marker.leavesEnd()
        assertFalse(marker.holdsEnd())
    }

    @Test
    fun `a press in one that was marked opens it`() {
        markFrom(10, 20)
        marker.pick("intro")
        marker.save()
        pressAt(15)
        assertFalse(draft.isNew)
        assertEquals("intro", draft.category)
        assertEquals(draft.id, marker.editedId)
        marker.shiftEnd(1_000)
        marker.save()
        assertEquals(21.0, player.marked.single().end)
        // Its end isn't in it any more
        pressAt(21)
        assertIs<Marking.Started>(marker.marking.value)
    }

    @Test
    fun `taken away and put back`() {
        markFrom(10, 20)
        marker.save()
        val saved = player.marked.single()
        marker.edit(saved.id)
        marker.delete()
        assertEquals(emptyList(), player.marked)
        assertEquals(Marking.Deleted(saved), marker.marking.value)
        marker.undoDelete()
        assertEquals(listOf(saved), player.marked)
        assertNull(marker.marking.value)
    }

    @Test
    fun `left by accident a new one keeps its start`() {
        markFrom(10, 20)
        marker.back()
        assertEquals(Marking.Started(10_000), marker.marking.value)
        marker.close()
        assertNull(marker.marking.value)
    }

    @Test
    fun `left alone one that was marked stays as it was`() {
        markFrom(10, 20)
        marker.save()
        pressAt(12)
        marker.shiftStart(1_000)
        marker.back()
        assertNull(marker.marking.value)
        assertEquals(10.0, player.marked.single().start)
    }
}
