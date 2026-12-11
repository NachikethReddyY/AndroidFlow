package app.androidflow.service

/**
 * Pure state for watching the field after an insert. Feed it text changes; once edits have been quiet
 * for [settleMs] it yields the region of the field that corresponds to what was inserted.
 */
class CorrectionSession(
    private val before: String,
    private val insertStart: Int,
    private val insertEnd: Int,
    val inserted: String,
    private val startMs: Long,
    private val settleMs: Long = 3_000,
    private val windowMs: Long = 45_000,
) {
    private var current = before
    private var lastChange = -1L

    fun expired(now: Long) = now - startMs > windowMs

    /** Returns true if the text really changed and is within the watch window. */
    fun onText(text: String, now: Long): Boolean {
        if (expired(now) || text == current) return false
        current = text
        lastChange = now
        return true
    }

    /** The edited region once edits have settled and differ from what was inserted, else null. */
    fun settled(now: Long): String? {
        if (lastChange < 0 || now - lastChange < settleMs) return null
        val region = CorrectionRegion.extract(before, insertStart, insertEnd, current) ?: return null
        return region.takeIf { it.isNotBlank() && it != inserted.trim() }
    }
}
