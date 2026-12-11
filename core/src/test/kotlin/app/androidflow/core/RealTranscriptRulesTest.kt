package app.androidflow.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Cases taken from real Parakeet transcripts of spoken test messages. */
class RealTranscriptRulesTest {
    private val v = Vocabulary(emptyList())
    private fun rules(s: String) = TextRules.apply(s, v)

    @Test fun spokenQuestionMarkNotDoubled() =
        assertEquals("Can you send me the address of the restaurant?", rules("Can you send me the address of the restaurant question mark?"))

    @Test fun spokenExclamationNotDoubled() =
        assertEquals("Thanks so much for the help yesterday, it really meant a lot!", rules("Thanks so much for the help yesterday, it really meant a lot, exclamation mark."))

    @Test fun trailingFillerKeepsFullStop() =
        assertEquals("Third we leave at six.", rules("Third we leave at six um."))

    @Test fun humIsAFiller() =
        assertEquals("Let me check. I think it's at four.", rules("Hum let me check. I think it's at four."))

    @Test fun newLineMidSentence() =
        assertEquals("Remind me to buy milk, eggs and bread\nAlso call the plumber.", rules("Remind me to buy milk, eggs and bread new line also call the plumber."))

    @Test fun newLineOfProductsKept() =
        assertEquals("We launched a new line of shoes.", rules("We launched a new line of shoes."))

    @Test fun ellipsisKept() = assertEquals("Well...", rules("Well..."))

    @Test fun likeFillerGoesToModel() =
        assertFalse(CleanupNeed.canSkipModel("We need to like finish the draft by Wednesday.", Styles.MESSAGE))

    @Test fun messageStyleIsSemiFormalForS1() =
        assertEquals("[Styling: semi-formal] [Structure: prose] [Context: general]", S1MiniPrompt.controlLine(Styles.MESSAGE))
}

class SpokenEmailCueTest {
    @org.junit.Test fun spokenEmailGoesToModel() =
        org.junit.Assert.assertFalse(CleanupNeed.canSkipModel("Send it to my email which is nachi at gmail.com.", Styles.MESSAGE))
}
