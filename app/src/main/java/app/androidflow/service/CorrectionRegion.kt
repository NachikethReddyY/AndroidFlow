package app.androidflow.service

/** Finds what the user's edits turned the inserted text into, using text around the insert as anchors. */
object CorrectionRegion {
    private const val ANCHOR = 12
    private const val MIN_ANCHOR = 3

    /**
     * @param before the field text right after insertion; the insert occupies [insertStart, insertEnd)
     * @param after the field text now
     * @return the region of [after] that corresponds to the insert, or null if the anchors are gone
     */
    fun extract(before: String, insertStart: Int, insertEnd: Int, after: String): String? {
        if (insertStart < 0 || insertEnd > before.length || insertStart > insertEnd) return null
        val prefix = before.substring(0, insertStart)
        val suffix = before.substring(insertEnd)
        val start = if (prefix.isEmpty()) 0 else locateStart(prefix, after) ?: return null
        val end = if (suffix.isEmpty()) after.length else locateEnd(suffix, after, start) ?: return null
        if (end < start) return null
        return after.substring(start, end).trim()
    }

    private fun locateStart(prefix: String, after: String): Int? {
        var len = minOf(ANCHOR, prefix.length)
        val floor = minOf(MIN_ANCHOR, prefix.length)
        while (len >= floor) {
            val anchor = prefix.takeLast(len)
            val idx = after.indexOf(anchor)
            if (idx >= 0) return idx + len
            len--
        }
        return null
    }

    private fun locateEnd(suffix: String, after: String, from: Int): Int? {
        var len = minOf(ANCHOR, suffix.length)
        val floor = minOf(MIN_ANCHOR, suffix.length)
        while (len >= floor) {
            val idx = after.indexOf(suffix.take(len), from)
            if (idx >= 0) return idx
            len--
        }
        return null
    }
}
