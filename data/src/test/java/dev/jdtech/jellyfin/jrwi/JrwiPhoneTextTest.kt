package dev.jdtech.jellyfin.jrwi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The search offline: what's found in the transcripts and comments kept with the downloads. */
class JrwiPhoneTextTest {
    private val newest = JrwiItem(id = 3, title = "Third", show = "tide")
    private val middle = JrwiItem(id = 2, title = "Second", show = "company")
    private val oldest = JrwiItem(id = 1, title = "First", show = "tide")

    private fun said(vararg lines: String) =
        JrwiTranscript(
            aligned = true,
            lines =
                lines.mapIndexed { n, text ->
                    JrwiTranscriptLine(start = n * 10.0, speaker = "Ines", text = text)
                },
        )

    private val long = "The boat is in. And the lamp burns at the top of the lighthouse."

    private val text =
        JrwiPhoneText(
            transcripts =
                listOf(
                    newest to said("A lamp.", "Nothing."),
                    middle to said("lamp one", "lamp two", "lamp, a lamp, lamp", "no", "lamp five"),
                    oldest to
                        JrwiTranscript(
                            aligned = true,
                            lines =
                                listOf(
                                    JrwiTranscriptLine(
                                        start = 60.0,
                                        end = 70.0,
                                        text = long,
                                        parts =
                                            listOf(
                                                JrwiTranscriptPart(60.0, 64.0, 0),
                                                JrwiTranscriptPart(64.0, 70.0, 16),
                                            ),
                                    )
                                ),
                        ),
                ),
            comments =
                JrwiPhoneText.commentsOn(
                    newest,
                    listOf(
                        JrwiComment(
                            id = "a",
                            bodyText = "Who lit the lamp?",
                            likeCount = 1,
                            replies =
                                listOf(
                                    JrwiComment(
                                        id = "b",
                                        bodyText = "The café's lamp lit itself",
                                        likeCount = 9,
                                    )
                                ),
                        )
                    ),
                ),
        )

    private fun episodes(query: String, show: String? = null, order: JrwiSearchOrder) =
        text.lines(query, show, order).items.map { it.item.id }

    @Test
    fun theMostLinesComeFirstOrTheDate() {
        assertEquals(listOf(2L, 3L, 1L), episodes("lamp", order = JrwiSearchOrder.BEST))
        assertEquals(listOf(3L, 2L, 1L), episodes("lamp", order = JrwiSearchOrder.NEWEST))
        assertEquals(listOf(1L, 2L, 3L), episodes("lamp", order = JrwiSearchOrder.OLDEST))
        assertEquals(listOf(3L, 1L), episodes("lamp", "tide", JrwiSearchOrder.BEST))
    }

    @Test
    fun threeLinesAndThenAll() {
        val found = text.lines("lamp", null, JrwiSearchOrder.BEST)
        assertEquals(JrwiFoundTotal(transcripts = 3, comments = 2), found.total)
        val best = found.items.first()
        assertEquals(4, best.count)
        // The one with the word three times is among them, in the order they're said
        assertEquals(listOf(0, 1, 2), best.hits.map { it.line })
        assertEquals(listOf(0, 1, 2, 4), text.linesOf(2, "lamp")?.hits?.map { it.line })
        assertNull(text.linesOf(2, "boat"))
    }

    @Test
    fun theTimeOfThePartItsIn() {
        val line = text.lines("lighthouse", null, JrwiSearchOrder.BEST).items.single().hits.single()
        assertEquals(1, line.part)
        assertEquals(64.0, line.start)
        assertEquals(listOf("lighthouse"), line.ranges.map { line.text.substring(it) })
    }

    @Test
    fun theNearestWhenNothingHasEveryWord() {
        assertFalse(text.lines("lamp lighthouse", null, JrwiSearchOrder.BEST).near)
        val near = text.lines("lamp lighthouse submarine", null, JrwiSearchOrder.BEST)
        assertTrue(near.near)
        assertEquals(listOf(1L), near.items.map { it.item.id })
        assertTrue(text.lines("submarine", null, JrwiSearchOrder.BEST).items.isEmpty())
    }

    @Test
    fun commentsAndTheirReplies() {
        val found = text.comments("lit lamp", null, JrwiSearchOrder.BEST)
        assertEquals(listOf("b", "a"), found.items.map { it.comment.id })
        val reply = found.items.first()
        assertEquals("a", reply.replyTo?.id)
        assertEquals("a", reply.thread)
        assertEquals(3L, reply.post.id)
        assertTrue(found.items.last().comment.replies.isEmpty())
        assertEquals(1, text.comments("cafe ", null, JrwiSearchOrder.BEST).items.size)
        assertTrue(text.comments("lamp", "company", JrwiSearchOrder.BEST).items.isEmpty())
    }
}
