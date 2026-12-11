package app.androidflow.service

import org.junit.Assert.assertEquals
import org.junit.Test

class CursorChoiceTest {
    private val old = "Hello there"

    @Test fun nodeReportsZeroButTypedTextExists_appendsAtEnd() =
        assertEquals(11 to 11, TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, null))

    @Test fun nodeReportsMinusOne_appendsAtEnd() =
        assertEquals(11 to 11, TextInserter.chooseSelection(old, "com.whatsapp", -1, -1, null))

    @Test fun trackedCursorWins_whenLengthMatches() =
        assertEquals(5 to 5, TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, TextInserter.Tracked("com.whatsapp", 5, 5, 11)))

    @Test fun trackedCursorAtStartIsRespected() =
        assertEquals(0 to 0, TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, TextInserter.Tracked("com.whatsapp", 0, 0, 11)))

    @Test fun staleTrackedCursorIgnored() =
        assertEquals(11 to 11, TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, TextInserter.Tracked("com.whatsapp", 2, 2, 4)))

    @Test fun otherAppsTrackedCursorIgnored() =
        assertEquals(11 to 11, TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, TextInserter.Tracked("org.telegram.messenger", 3, 3, 11)))

    @Test fun realNodeSelectionUsed() =
        assertEquals(6 to 11, TextInserter.chooseSelection(old, "x", 6, 11, null))

    @Test fun emptyField() = assertEquals(0 to 0, TextInserter.chooseSelection("", "x", 0, 0, null))

    @Test fun appendAddsSpace() {
        val (s, e) = TextInserter.chooseSelection(old, "com.whatsapp", 0, 0, null)
        assertEquals("Hello there How are you?", TextInserter.compute(old, s, e, "How are you?").text)
    }
}
