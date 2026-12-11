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
