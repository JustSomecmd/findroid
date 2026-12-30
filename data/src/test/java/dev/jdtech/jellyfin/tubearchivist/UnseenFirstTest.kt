package dev.jdtech.jellyfin.tubearchivist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

class UnseenFirstTest {
    private val pagesRead = mutableListOf<Int>()

    /** The IDs in [pages], in the order they're to be offered in, with [seen] opened before. */
    private fun offered(
        vararg pages: String,
        seen: String = "",
        noneUnseen: Boolean = false,
    ): String = runBlocking {
        pagesRead.clear()
        unseenFirst(
                count = 3,
                noneUnseen = noneUnseen,
                page = { number ->
                    pagesRead += number
                    TaPage(
                        pages[number - 1].map { TaVideo(it.toString()) },
                        TaPaginate(currentPage = number, lastPage = pages.size),
                    )
                },
                seenAmong = { videos ->
                    videos.map { it.youtubeId }.filter { it in seen }.toSet()
                },
            )
            .joinToString("") { (video, opened) ->
                if (opened) "(${video.youtubeId})" else video.youtubeId
            }
    }

    @Test
    fun `the unseen first, each as they came`() {
        assertEquals("bde(a)(c)", offered("abcde", seen = "ac"))
        assertEquals("(a)(b)", offered("ab", seen = "ab"))
        assertEquals("", offered(""))
    }

    @Test
    fun `reads on for unseen ones, as far as there are pages`() {
        assertEquals("cde(a)(b)", offered("abc", "de", "fg", seen = "ab"))
        assertEquals(listOf(1, 2), pagesRead)
        assertEquals("(a)(b)(c)(d)", offered("ab", "cd", seen = "abcd"))
        assertEquals(listOf(1, 2), pagesRead)
    }

    @Test
    fun `stops at the first page of a channel without unseen ones`() {
        assertEquals("(a)(b)(c)", offered("abc", "def", seen = "abcdef", noneUnseen = true))
        assertEquals(listOf(1), pagesRead)
    }

    @Test
    fun `doesn't go through a whole channel`() {
        val pages = Array(20) { ('a' + it).toString() }
        offered(*pages, seen = pages.joinToString(""))
        assertEquals((1..8).toList(), pagesRead)
    }

    @Test
    fun `a video that moved to the next page meanwhile is there once`() {
        assertEquals("bc(a)", offered("ab", "bc", seen = "a"))
    }
}
