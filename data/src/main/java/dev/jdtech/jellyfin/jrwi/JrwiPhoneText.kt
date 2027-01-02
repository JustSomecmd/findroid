package dev.jdtech.jellyfin.jrwi

import dev.jdtech.jellyfin.search.TextFound
import dev.jdtech.jellyfin.search.TextQuery

/**
 * The transcripts and comments kept with the downloads, searched on the phone by the archiver's own
 * rules ([TextQuery]), so a search offline finds what it finds there, as far as it's here.
 */
class JrwiPhoneText(
    /** Each episode with its transcript, newest first. */
    private val transcripts: List<Pair<JrwiItem, JrwiTranscript>>,
    /** Every comment and reply with the post it's on, newest post first. */
    private val comments: List<Comment>,
) {
    /** A comment without its replies, and the one it answers, in the [thread] of a top comment. */
    class Comment(
        val comment: JrwiComment,
        val post: JrwiItem,
        val answers: JrwiComment?,
        val thread: String,
    )

    private class Line(val item: JrwiItem, val place: Int, val line: JrwiTranscriptLine)

    /** The episodes with lines that match, and with [show] only that show's. */
    fun lines(
        query: String,
        show: String?,
        order: JrwiSearchOrder,
    ): JrwiFoundPage<JrwiFoundEpisode> {
        val found =
            TextQuery(query).search(linesIn { show == null || it.isIn(show) }) { it.line.text }
        val episodes =
            found.items
                .groupBy { (line, _) -> line.item.id }
                .values
                .map { lines -> episode(lines, found.near, most = BEST_LINES) }
        val sorted =
            when (order) {
                // The sort keeps the order of those with as many, which is newest first
                JrwiSearchOrder.BEST -> episodes.sortedByDescending { it.count }
                JrwiSearchOrder.NEWEST -> episodes
                JrwiSearchOrder.OLDEST -> episodes.reversed()
            }
        return page(sorted, found.near, JrwiFoundTotal(sorted.size, countComments(query, show)))
    }

    /** Every line of the episode [itemId] that matches, in the order they're said. */
    fun linesOf(itemId: Long, query: String): JrwiFoundEpisode? {
        val found = TextQuery(query).search(linesIn { it.id == itemId }) { it.line.text }
        return found.items
            .takeIf { it.isNotEmpty() }
            ?.let { episode(it, found.near, most = it.size) }
    }

    /** The comments that match, and with [show] only those on that show's posts. */
    fun comments(
        query: String,
        show: String?,
        order: JrwiSearchOrder,
    ): JrwiFoundPage<JrwiFoundComment> {
        val found = TextQuery(query).search(commentsIn(show)) { it.comment.bodyText }
        val all = found.items.map { (comment, where) -> found(comment, where, found.near) }
        val sorted =
            when (order) {
                JrwiSearchOrder.BEST -> all.sortedByDescending { it.comment.likeCount ?: 0 }
                JrwiSearchOrder.NEWEST -> all.sortedByDescending { it.comment.date.orEmpty() }
                JrwiSearchOrder.OLDEST -> all.sortedBy { it.comment.date.orEmpty() }
            }
        return page(sorted, found.near, JrwiFoundTotal(countEpisodes(query, show), sorted.size))
    }

    private fun linesIn(wanted: (JrwiItem) -> Boolean): Sequence<Line> =
        transcripts
            .asSequence()
            .filter { (item, _) -> wanted(item) }
            .flatMap { (item, transcript) ->
                transcript.lines.asSequence().mapIndexed { place, line -> Line(item, place, line) }
            }

    private fun commentsIn(show: String?): Sequence<Comment> =
        comments.asSequence().filter { show == null || it.post.isIn(show) }

    private fun countEpisodes(query: String, show: String?): Int =
        TextQuery(query)
            .search(linesIn { show == null || it.isIn(show) }) { it.line.text }
            .items
            .distinctBy { (line, _) -> line.item.id }
            .size

    private fun countComments(query: String, show: String?): Int =
        TextQuery(query).search(commentsIn(show)) { it.comment.bodyText }.items.size

    /** The episode of these [lines] of it, with the [most] best of them as they're said. */
    private fun episode(
        lines: List<Pair<Line, TextFound>>,
        near: Boolean,
        most: Int,
    ): JrwiFoundEpisode =
        JrwiFoundEpisode(
            item = lines.first().first.item,
            count = lines.size,
            hits =
                lines
                    .sortedByDescending { (_, where) -> where.marks.size }
                    .take(most)
                    .sortedBy { (line, _) -> line.place }
                    .map { (line, where) -> hit(line, where, near) },
        )

    private fun hit(at: Line, where: TextFound, near: Boolean): JrwiFoundLine {
        val piece = where.piece()
        val parts = JrwiTranscriptTimes.parts(at.line)
        val part =
            parts.indexOfLast { it.from <= where.marks.first().first }.takeIf { it >= 0 }
        return JrwiFoundLine(
            line = at.place,
            part = part,
            start = part?.let { parts[it].start } ?: at.line.start,
            speaker = at.line.speaker,
            near = near,
            text = piece.text,
            marks = piece.marks,
        )
    }

    private fun found(at: Comment, where: TextFound, near: Boolean): JrwiFoundComment {
        val piece = where.piece()
        return JrwiFoundComment(
            comment = at.comment,
            post = at.post,
            replyTo =
                at.answers?.let {
                    JrwiAnswered(it.id, it.author, it.bodyText.take(ANSWERED_CHARS))
                },
            thread = at.thread,
            near = near,
            text = piece.text,
            marks = piece.marks,
        )
    }

    private fun <T> page(items: List<T>, near: Boolean, total: JrwiFoundTotal) =
        JrwiFoundPage(
            items = items,
            total = total,
            near = near,
            pageSize = items.size.coerceAtLeast(1),
        )

    private fun JrwiItem.isIn(showId: String): Boolean =
        show == showId || places.any { it.show == showId }

    companion object {
        // As the archiver gives
        private const val BEST_LINES = 3
        private const val ANSWERED_CHARS = 120

        /** The [comments] on [post] and their replies, one after another. */
        fun commentsOn(post: JrwiItem, comments: List<JrwiComment>): List<Comment> {
            fun flat(comment: JrwiComment, answers: JrwiComment?, thread: String): List<Comment> =
                listOf(Comment(comment.copy(replies = emptyList()), post, answers, thread)) +
                    comment.replies.flatMap { flat(it, comment, thread) }
            return comments.flatMap { flat(it, answers = null, thread = it.id) }
        }
    }
}
