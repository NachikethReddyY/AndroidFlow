package app.androidflow.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val none = Vocabulary(emptyList())
private fun rules(s: String, v: Vocabulary = none) = TextRules.apply(s, v)

class TextRulesTest {
    @Test fun removesFillersAndDoubledSmallWords() {
        assertEquals("So the plan is good.", rules("Um, so the the plan is, uh, good."))
        assertEquals("And bring it", rules("And, uh, bring it"))
        assertEquals("I had had enough of that that day", rules("I had had enough of that that day"))
        assertEquals("The album was humming", rules("The album was humming"))
    }
    @Test fun hesitationOnlyIsEmpty() = assertEquals("", rules("um uh"))
    @Test fun blankIsEmpty() = assertEquals("", rules("   "))
    @Test fun capitalisesSentences() = assertEquals("Hello there. How are you? Fine.", rules("hello there. how are you? fine."))
    @Test fun collapsesWhitespace() = assertEquals("Hello world", rules("  hello    world  "))
    @Test fun newLineSetApart() = assertEquals("First point.\nSecond point.", rules("First point. New line. Second point."))
    @Test fun newParagraph() = assertEquals("Hello\n\nGoodbye", rules("Hello, new paragraph, goodbye"))
    @Test fun newLineInsideSentenceStaysWords() = assertEquals("We need a new line of products", rules("We need a new line of products"))
    @Test fun scratchThatDropsCurrentSentence() =
        assertEquals("Keep this. Send it to Sara.", rules("Keep this. Send it to John, scratch that. Send it to Sara."))
    @Test fun scratchThatDropsPreviousWhenAlone() = assertEquals("Keep this. Done.", rules("Keep this. Drop this. Scratch that. Done."))
    @Test fun pairedQuotes() = assertEquals("He said \"ship it\" today", rules("He said open quote ship it close quote today"))
    @Test fun endQuote() = assertEquals("She said \"go home\" loudly", rules("She said quote go home end quote loudly"))
    @Test fun loneQuoteStaysWord() = assertEquals("Give me a quote tomorrow", rules("Give me a quote tomorrow"))
    @Test fun vocabularyIsApplied() {
        val v = Vocabulary(listOf(VocabEntry("Kubernetes", listOf(HeardVariant("cooper netties")))))
        assertEquals("I love Kubernetes.", rules("i love cooper netties.", v))
    }
    @Test fun numbersStayWords() = assertEquals("One of the best", rules("one of the best"))
    @Test fun codeTokensKeepCase() = assertEquals("src/main is here", rules("src forward slash main is here"))
}

class SpokenSymbolsTest {
    private fun check(spoken: String, written: String) = assertEquals(written, SpokenSymbolsImpl.apply(spoken))
    @Test fun hashtag() = check("hashtag release", "#release")
    @Test fun colon() = check("Note colon bring snacks.", "Note: bring snacks.")
    @Test fun underscore() = check("my underscore variable", "my_variable")
    @Test fun slash() = check("src forward slash main", "src/main")
    @Test fun backslash() = check("C colon backslash users", "C:\\users")
    @Test fun url() = check("Open https colon slash slash github dot com slash aravinth.", "Open https://github.com/aravinth.")
    @Test fun urlForward() = check("https colon forward slash forward slash example dot com", "https://example.com")
    @Test fun spelledScheme() = check("h t t p s colon slash slash example dot com.", "https://example.com")
    @Test fun www() = check("Go to www dot example dot com today", "Go to www.example.com today")
    @Test fun email() = check("Email nick at sign example dot com", "Email nick@example.com")
    @Test fun fileName() = check("Rename it to notes dot md.", "Rename it to notes.md.")
    @Test fun brackets() = check("call open parenthesis x close parenthesis", "call (x)")
    @Test fun ordinaryWords() {
        for (t in listOf("The commas are fine", "Connect the dot to the line", "Hashtags are popular", "We had a long day."))
            check(t, t)
    }
    @Test fun lostDetection() {
        assertTrue(SpokenSymbolsImpl.lost("tag #release", "tag release"))
        assertFalse(SpokenSymbolsImpl.lost("tag #release", "Tag #release"))
    }
}

class CleanupNeedTest {
    @Test fun cleanSentencesSkip() {
        assertTrue(CleanupNeed.canSkipModel("Can you send me the report?", Styles.NATURAL))
        assertTrue(CleanupNeed.canSkipModel("I'd like to ship it on Friday.", Styles.MESSAGE))
        assertTrue(CleanupNeed.canSkipModel("See you soon.", Styles.VERY_CASUAL))
    }
    @Test fun needsWork() {
        for (t in listOf(
            "Meet on Tuesday. No wait, Wednesday.", "Um, we should ship it.", "We need the the report.",
            "First buy milk, second call mom.", "can you send me the report", "It was, like, huge.",
            "Yeah, over here, I need you to convey this more properly.", "Yeah we should ship it on Friday.",
            "It is basically done.",
        )) assertFalse(CleanupNeed.canSkipModel(t, Styles.NATURAL), t)
    }
    @Test fun otherStylesNeverSkip() {
        assertFalse(CleanupNeed.canSkipModel("Can you send me the report?", Styles.EMAIL))
        assertFalse(CleanupNeed.canSkipModel("Can you send me the report?", Styles.CODE))
    }
    @Test fun longNeverSkips() = assertFalse(CleanupNeed.canSkipModel("word ".repeat(40) + "end.", Styles.NATURAL))
    @Test fun rewriteNeverSkips() =
        assertFalse(CleanupNeed.canSkipModel("Fine.", Styles.NATURAL.copy(allowRewrite = true)))
}

class CleanupGuardTest {
    @Test fun acceptsRealCleanup() {
        assertNull(CleanupGuard.rejection("um so we should meet tuesday no wait wednesday and bring the report", "So we should meet Wednesday and bring the report."))
        assertNull(CleanupGuard.rejection("the build fails because use effect runs twice", "The build fails because useEffect runs twice."))
    }
    @Test fun refusesAnswers() {
        assertNotNull(CleanupGuard.rejection("what is the capital of france", "The capital of France is Paris, a major European city known for art."))
        assertNotNull(CleanupGuard.rejection("write a poem about cats", "Sure, here is a poem about cats."))
        assertNotNull(CleanupGuard.rejection("what is the capital of france", "Paris."))
        assertNotNull(CleanupGuard.rejection("who wrote hamlet", "Shakespeare."))
    }
    @Test fun refusesEmpty() { assertNotNull(CleanupGuard.rejection("hello there", "  ")) }
    @Test fun refusesAddedText() { assertNotNull(CleanupGuard.rejection("send it", "Send it right away to everyone in the whole company please.")) }
    @Test fun refusesDroppedText() { assertNotNull(CleanupGuard.rejection("we should meet on tuesday and bring the quarterly report along", "Meet.")) }
    @Test fun vocabularyMayReplace() =
        assertNull(CleanupGuard.rejection("i love cooper netties", "I love Kubernetes.", vocabulary = listOf("Kubernetes")))
    @Test fun rewriteIsLooser() {
        assertNull(CleanupGuard.rejection("see you tomorrow my friend", "À demain, mon ami.", allowRewrite = true))
        assertNotNull(CleanupGuard.rejection("hi", "x".repeat(700), allowRewrite = true))
        assertNotNull(CleanupGuard.rejection("hi", "I'm sorry, I can't", allowRewrite = true))
    }
    @Test fun assistantOpeningAllowedWhenSpoken() =
        assertNull(CleanupGuard.rejection("of course we will", "Of course we will."))
    @Test fun words() = assertEquals(listOf("its", "wasnt", "ok"), CleanupGuard.words("It's wasn't OK!"))
}

class StylesTest {
    @Test fun ids() = assertEquals(
        listOf("natural", "message", "very-casual", "formal", "email", "notes", "code"), Styles.builtIns.map { it.id })
    @Test fun plain() {
        assertTrue(Styles.isPlain(Styles.NATURAL)); assertTrue(Styles.isPlain(Styles.MESSAGE))
        assertTrue(Styles.isPlain(Styles.VERY_CASUAL)); assertFalse(Styles.isPlain(Styles.EMAIL))
    }
    @Test fun byIdFallsBack() {
        val custom = DictationStyle("c1", "Pirate", "talk like a pirate", builtIn = false)
        assertEquals(custom, Styles.byId("c1", listOf(custom)))
        assertEquals(Styles.EMAIL, Styles.byId("email"))
        assertEquals(Styles.NATURAL, Styles.byId("nope"))
    }
    @Test fun reformatterRule() {
        assertFalse(needsReformatter(Styles.EMAIL))
        assertTrue(needsReformatter(DictationStyle("c", "x", "y", builtIn = false)))
        assertTrue(needsReformatter(Styles.NATURAL.copy(allowRewrite = true)))
    }
    @Test fun appRules() {
        assertEquals("message", AppRules.styleIdFor("com.whatsapp", AppRules.defaults, "natural"))
        assertEquals("email", AppRules.styleIdFor("com.google.android.gm", AppRules.defaults, "natural"))
        assertEquals("notes", AppRules.styleIdFor("md.obsidian", AppRules.defaults, "natural"))
        assertEquals("code", AppRules.styleIdFor("com.termux", AppRules.defaults, "natural"))
        assertEquals("formal", AppRules.styleIdFor("com.unknown", AppRules.defaults, "formal"))
        assertEquals("formal", AppRules.styleIdFor(null, AppRules.defaults, "formal"))
        assertEquals("code", AppRules.styleIdFor("com.whatsapp", listOf(AppRule("com.whatsapp", "code")), "natural"))
    }
    @Test fun s1ControlLine() {
        assertEquals("[Styling: semi-formal] [Structure: prose] [Context: general]", S1MiniPrompt.controlLine(Styles.MESSAGE))
        assertEquals("[Styling: semi-formal] [Structure: lists] [Context: general]", S1MiniPrompt.controlLine(Styles.NOTES))
        assertEquals("[Styling: semi-formal] [Structure: prose] [Context: email]", S1MiniPrompt.controlLine(Styles.EMAIL))
    }
}

class ReformatPromptTest {
    @Test fun shape() {
        val m = ReformatPrompt.messages("hello world", Styles.EMAIL, listOf("Kubernetes", "GitHub"))
        assertEquals("system", m.first().role)
        assertTrue(m.first().content.contains("Terms to spell exactly: Kubernetes, GitHub"))
        assertTrue(m.first().content.contains(Styles.EMAIL.instructions))
        assertEquals(ChatMessage("user", "hello world"), m.last())
        assertTrue(m.size in 6..10)
        assertEquals(listOf("user", "assistant"), m.subList(1, 3).map { it.role })
    }
    @Test fun noTermsNoLine() =
        assertFalse(ReformatPrompt.messages("x", Styles.NATURAL, emptyList()).first().content.contains("Terms to spell"))
    @Test fun rewriteHasNoExamples() =
        assertEquals(2, ReformatPrompt.messages("x", Styles.NATURAL.copy(allowRewrite = true), emptyList()).size)
}
