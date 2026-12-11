package app.androidflow.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CorrectionRegionTest {
    private val before = "Meeting notes. we use get hub for code. Thanks, bye."
    private val ins = "we use get hub for code."
    private val s = before.indexOf(ins)
    private val e = s + ins.length

    @Test fun unchangedReturnsInserted() =
        assertEquals(ins, CorrectionRegion.extract(before, s, e, before))
    @Test fun editInsideRegion() =
        assertEquals("we use GitHub for code.", CorrectionRegion.extract(before, s, e, before.replace("get hub", "GitHub")))
    @Test fun textAddedOutsideDoesNotLeak() {
        val after = "Title\n" + before.replace("get hub", "GitHub") + " More text after."
        assertEquals("we use GitHub for code.", CorrectionRegion.extract(before, s, e, after))
    }
    @Test fun insertAtStartAndEnd() {
        assertEquals("fixed", CorrectionRegion.extract("hello", 0, 5, "fixed"))
    }
    @Test fun insertAtEndOfLongerField() =
        assertEquals("a b", CorrectionRegion.extract("Prefix text here a b", 17, 20, "Prefix text here a b"))
    @Test fun anchorsGoneReturnsNull() =
        assertNull(CorrectionRegion.extract(before, s, e, "completely different"))
    @Test fun badRangeReturnsNull() = assertNull(CorrectionRegion.extract("abc", 5, 9, "abc"))

    @Test fun sessionWaitsForSettle() {
        val c = CorrectionSession(before, s, e, ins, startMs = 0)
        assertNull(c.settled(1000))
        assertEquals(true, c.onText(before.replace("get hub", "GitHub"), 10_000))
        assertNull(c.settled(12_000))
        assertEquals("we use GitHub for code.", c.settled(13_500))
    }
    @Test fun sessionIgnoresNoChangeAndExpiry() {
        val c = CorrectionSession(before, s, e, ins, startMs = 0)
        assertEquals(false, c.onText(before, 1000))
        assertEquals(false, c.onText("other", 50_000))
        assertNull(c.settled(60_000))
    }
}
