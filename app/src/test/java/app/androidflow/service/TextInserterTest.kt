package app.androidflow.service

import org.junit.Assert.assertEquals
import org.junit.Test

class TextInserterTest {
    @Test fun insertsIntoEmptyField() {
        val r = TextInserter.compute("", 0, 0, "Hello there.")
        assertEquals("Hello there.", r.text); assertEquals(12, r.cursor)
    }
    @Test fun addsLeadingSpaceAfterLetter() {
        val r = TextInserter.compute("Hi", 2, 2, "there")
        assertEquals("Hi there", r.text); assertEquals(8, r.cursor)
    }
    @Test fun addsLeadingSpaceAfterPunctuation() =
        assertEquals("Done. Next", TextInserter.compute("Done.", 5, 5, "Next").text)
    @Test fun noSpaceAfterWhitespaceOrNewline() {
        assertEquals("Hi there", TextInserter.compute("Hi ", 3, 3, "there").text)
        assertEquals("Hi\nthere", TextInserter.compute("Hi\n", 3, 3, "there").text)
    }
    @Test fun noSpaceWhenInsertStartsWithWhitespace() =
        assertEquals("Hi there", TextInserter.compute("Hi", 2, 2, " there").text)
    @Test fun noSpaceAfterOpeningBracket() =
        assertEquals("(note", TextInserter.compute("(", 1, 1, "note").text)
    @Test fun replacesSelection() {
        val r = TextInserter.compute("Hello old world", 6, 9, "new")
        assertEquals("Hello new world", r.text); assertEquals(9, r.cursor)
    }
    @Test fun insertsInMiddleKeepingTail() {
        val r = TextInserter.compute("ab cd", 2, 2, "x")
        assertEquals("ab x cd", r.text); assertEquals("ab x", r.text.substring(0, r.cursor))
    }
    @Test fun unknownSelectionAppends() =
        assertEquals("abc def", TextInserter.compute("abc", -1, -1, "def").text)
    @Test fun reversedSelectionIsNormalised() =
        assertEquals("Hello new world", TextInserter.compute("Hello old world", 9, 6, "new").text)
    @Test fun reportsInsertRange() {
        val r = TextInserter.compute("Hi", 2, 2, "there")
        assertEquals(" there", r.text.substring(r.insertStart, r.insertEnd))
    }
}
