package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import kotlin.test.Test
import kotlin.test.assertEquals

class KeptSegmentsTest {
    private fun segment(id: String, start: Int, end: Int = start + 10) =
        CoordinatorSegment(id, start.toDouble(), end.toDouble(), CoordinatorSegment.SPONSOR)

    private fun saved(segment: CoordinatorSegment, videoId: String = "v") =
        KeptSegments.Change(videoId, segment.id, segment)

    private fun deleted(id: String) = KeptSegments.Change("v", id, segment = null)

    private val two =
        KeptSegments().read(listOf("v"), mapOf("v" to listOf(segment("b", 50), segment("a", 5))))

    private fun KeptSegments.ids() = of("v").map { it.id }

    @Test
    fun `by where they start, with what was changed here`() {
        assertEquals(listOf("a", "b"), two.ids())
        assertEquals(listOf("a", "c", "b"), two.changed(saved(segment("c", 20))).ids())
        assertEquals(listOf("b"), two.changed(deleted("a")).ids())
        // Moved to after the other one
        assertEquals(listOf("b", "a"), two.changed(saved(segment("a", 70))).ids())
    }

    @Test
    fun `a change made here stands while the coordinator is read without it`() {
        val changed = two.changed(saved(segment("c", 20))).changed(deleted("a"))
        assertEquals(changed.of("v"), changed.read(listOf("v"), mapOf("v" to two.of("v"))).of("v"))
    }

    @Test
    fun `the last change of a segment is the one to send`() {
        val changed = two.changed(saved(segment("c", 20))).changed(saved(segment("c", 30)))
        assertEquals(listOf(saved(segment("c", 30))), changed.changes)
        assertEquals(listOf(deleted("c")), changed.changed(deleted("c")).changes)
    }

    @Test
    fun `sent, it's the coordinator's`() {
        val change = saved(segment("c", 20))
        val sent = two.changed(change).sent(change)
        assertEquals(emptyList(), sent.changes)
        assertEquals(listOf("a", "c", "b"), sent.ids())
        assertEquals(listOf("b"), two.changed(deleted("a")).sent(deleted("a")).ids())
    }

    @Test
    fun `changed again while it was sent, the new one still goes`() {
        val first = saved(segment("c", 20))
        val again = saved(segment("c", 30))
        val sent = two.changed(first).changed(again).sent(first)
        assertEquals(listOf(again), sent.changes)
        assertEquals(30.0, sent.of("v").single { it.id == "c" }.start)
    }

    @Test
    fun `videos that aren't on the phone aren't kept, but for what's to be sent`() {
        val other = saved(segment("x", 1), videoId = "w")
        val kept = two.changed(other).only(emptyList())
        assertEquals(emptyList(), kept.of("v"))
        assertEquals(listOf("x"), kept.of("w").map { it.id })
    }
}
