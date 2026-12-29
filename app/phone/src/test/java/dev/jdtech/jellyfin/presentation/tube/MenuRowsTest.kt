package dev.jdtech.jellyfin.presentation.tube

import kotlin.test.Test
import kotlin.test.assertEquals

class MenuRowsTest {
    private fun action(label: String, group: MenuGroup, short: String? = null) =
        VideoMenuAction(icon = 0, label = label, group = group, short = short) {}

    /** The rows by their names, a list for each group. */
    private fun rows(vararg actions: VideoMenuAction) =
        menuRows(actions.toList()).map { group ->
            group.map { row -> listOfNotNull(row.first, row.second).map { it.label } }
        }

    @Test
    fun `groups go in their own order, whatever the order they come in`() {
        assertEquals(
            listOf(listOf(listOf("Play next")), listOf(listOf("Share"), listOf("Delete"))),
            rows(
                action("Share", MenuGroup.LAST),
                action("Play next", MenuGroup.PLAY),
                action("Delete", MenuGroup.LAST),
            ),
        )
    }

    @Test
    fun `two with a short name share a row, and a third has its own`() {
        assertEquals(
            listOf(listOf(listOf("a", "b"), listOf("c"))),
            rows(
                action("a", MenuGroup.KEEP, "a"),
                action("b", MenuGroup.KEEP, "b"),
                action("c", MenuGroup.KEEP, "c"),
            ),
        )
    }

    @Test
    fun `one without a short name shares with nothing`() {
        assertEquals(
            listOf(listOf(listOf("a"), listOf("b"), listOf("c"))),
            rows(
                action("a", MenuGroup.PLAY, "a"),
                action("b", MenuGroup.PLAY),
                action("c", MenuGroup.PLAY, "c"),
            ),
        )
    }

    @Test
    fun `a row isn't shared across groups`() {
        assertEquals(
            listOf(listOf(listOf("a")), listOf(listOf("b"))),
            rows(action("a", MenuGroup.PLAY, "a"), action("b", MenuGroup.KEEP, "b")),
        )
    }

    @Test
    fun `the second column is at its usual place while the names allow it`() {
        assertEquals(listOf<Int?>(200, 200), secondColumns(listOf(150..250, 180..220), 200))
    }

    @Test
    fun `it moves in all rows together`() {
        assertEquals(listOf<Int?>(190, 190), secondColumns(listOf(150..190, 180..220), 200))
    }

    @Test
    fun `each row has its own where no place suits them all`() {
        assertEquals(listOf<Int?>(190, 207), secondColumns(listOf(150..190, 207..216), 200))
    }

    @Test
    fun `a row without room for both names has none`() {
        assertEquals(listOf(null, 200), secondColumns(listOf(210..190, 150..250), 200))
        assertEquals(listOf<Int?>(null), secondColumns(listOf(210..190), 200))
    }
}
