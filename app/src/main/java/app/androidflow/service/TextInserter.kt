package app.androidflow.service

/** Pure text arithmetic for inserting dictated text into a field. */
object TextInserter {
    data class Result(val text: String, val cursor: Int, val insertStart: Int, val insertEnd: Int)

    private const val CLOSERS = ".,!?;:)]}\"'%…"

    /**
     * Replaces the selection [selStart, selEnd) of [old] with [insert]. A negative selection means
     * "at the end". A single space is added first when the character before the cursor is a letter,
     * digit or closing punctuation and [insert] does not start with whitespace.
     */
    /** A cursor position seen in a selection/text-changed event, with the field's text length at that time. */
    data class Tracked(val pkg: String, val start: Int, val end: Int, val textLength: Int)

    /**
     * Where to insert. Many apps (WhatsApp among them) report a selection of 0 on the accessibility
     * node even when the cursor is at the end, which put dictated text in front of what was typed.
     * Order: the cursor last seen in this app's selection events, if the text length still matches;
     * then the node's own selection if it is past the start; otherwise the end of the text.
     */
    fun chooseSelection(old: String, pkg: String?, nodeStart: Int, nodeEnd: Int, tracked: Tracked?): Pair<Int, Int> {
        val len = old.length
        if (tracked != null && tracked.pkg == pkg && tracked.textLength == len &&
            tracked.start in 0..len && tracked.end in 0..len
        ) return tracked.start to tracked.end
        if (nodeStart in 1..len && nodeEnd in 0..len) return nodeStart to nodeEnd
        if (nodeStart == 0 && nodeEnd in 1..len) return nodeStart to nodeEnd // a real selection from the start
        return len to len
    }

    fun compute(old: String, selStart: Int, selEnd: Int, insert: String): Result {
        var s = if (selStart < 0) old.length else selStart.coerceIn(0, old.length)
        var e = if (selEnd < 0) old.length else selEnd.coerceIn(0, old.length)
        if (e < s) { val t = s; s = e; e = t }
        val prev = if (s > 0) old[s - 1] else null
        val needsSpace = prev != null && (prev.isLetterOrDigit() || prev in CLOSERS) &&
            insert.isNotEmpty() && !insert[0].isWhitespace()
        val piece = if (needsSpace) " $insert" else insert
        val text = old.substring(0, s) + piece + old.substring(e)
        return Result(text, s + piece.length, s, s + piece.length)
    }
}
