package app.androidflow.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.*

private val noVocab = Vocabulary(emptyList())

class PipelineTest {
    private class Fake(val reply: suspend (String) -> String) : Refiner {
        var calls = 0
        override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String { calls++; return reply(text) }
    }

    @Test fun blankDoesNothing() = runTest {
        val c = Fake { "x" }; val r = Fake { "x" }
        val res = DictationPipeline(c, r).process("   ", Styles.NATURAL, noVocab)
        assertEquals("", res.text); assertEquals(0, c.calls + r.calls); assertNull(res.notice)
    }
    @Test fun usesCleanup() = runTest {
        val c = Fake { "We ship on Friday." }
        val res = DictationPipeline(c, null).process("we ship on friday", Styles.NATURAL, noVocab)
        assertEquals("We ship on Friday.", res.text)
        assertTrue(res.usedCleanup); assertFalse(res.usedReformat); assertNull(res.notice)
        assertEquals("We ship on friday", res.rulesText)
        assertTrue(res.timingsMs.keys.containsAll(listOf("rules", "cleanup")))
    }
    @Test fun skipsCleanSentences() = runTest {
        val c = Fake { "mangled" }
        val res = DictationPipeline(c, null).process("Can you send me the report?", Styles.NATURAL, noVocab)
        assertEquals("Can you send me the report?", res.text); assertEquals(0, c.calls); assertFalse(res.usedCleanup)
    }
    @Test fun failureKeepsRulesText() = runTest {
        val c = Fake { error("boom") }
        val res = DictationPipeline(c, null).process("um we ship on friday", Styles.NATURAL, noVocab)
        assertEquals("We ship on friday", res.text); assertFalse(res.usedCleanup); assertNotNull(res.notice)
    }
    @Test fun guardRejectionKeepsRulesText() = runTest {
        val c = Fake { "The capital of France is Paris, a major European city known for art." }
        val res = DictationPipeline(c, null).process("what is the capital of france", Styles.NATURAL, noVocab)
        assertEquals("What is the capital of france", res.text); assertFalse(res.usedCleanup); assertNotNull(res.notice)
    }
    @Test fun timeoutKeepsRulesText() = runBlocking {
        val c = Fake { delay(10_000); "late" }
        val res = DictationPipeline(c, null, timeoutMs = 100).process("we ship on friday", Styles.NATURAL, noVocab)
        assertEquals("We ship on friday", res.text); assertFalse(res.usedCleanup); assertTrue(res.notice!!.contains("timed out"))
    }
    @Test fun stripsThinkBlocks() = runTest {
        val c = Fake { "<think>hmm</think>\n\nWe ship on Friday." }
        assertEquals("We ship on Friday.", DictationPipeline(c, null).process("we ship on friday", Styles.NATURAL, noVocab).text)
    }
    @Test fun emptyOutputRejected() = runTest {
        val c = Fake { "<think>x</think>" }
        val res = DictationPipeline(c, null).process("we ship on friday", Styles.NATURAL, noVocab)
        assertEquals("We ship on friday", res.text); assertNotNull(res.notice)
    }
    @Test fun reformatterNotUsedForBuiltIn() = runTest {
        val c = Fake { "Dear team, we ship on Friday." }; val r = Fake { "REFORMATTED" }
        val res = DictationPipeline(c, r).process("dear team we ship on friday", Styles.EMAIL, noVocab)
        assertEquals(0, r.calls); assertFalse(res.usedReformat); assertEquals("Dear team, we ship on Friday.", res.text)
    }
    @Test fun reformatterUsedForCustomStyle() = runTest {
        val custom = DictationStyle("c", "Pirate", "pirate", builtIn = false)
        val c = Fake { "We ship on Friday." }; val r = Fake { "We ship on Friday, matey." }
        val res = DictationPipeline(c, r).process("we ship on friday", custom, noVocab)
        assertTrue(res.usedReformat); assertEquals("We ship on Friday, matey.", res.text)
        assertTrue(res.timingsMs.containsKey("reformat"))
    }
    @Test fun reformatFailureKeepsCleanup() = runTest {
        val custom = DictationStyle("c", "X", "x", builtIn = false)
        val c = Fake { "We ship on Friday." }; val r = Fake { throw RuntimeException("bad") }
        val res = DictationPipeline(c, r).process("we ship on friday", custom, noVocab)
        assertEquals("We ship on Friday.", res.text); assertTrue(res.usedCleanup); assertFalse(res.usedReformat); assertNotNull(res.notice)
    }
    @Test fun rewriteStyleGuardIsLoose() = runTest {
        val rewrite = DictationStyle("fr", "French", "translate", allowRewrite = true, builtIn = false)
        val r = Fake { "À demain, mon ami." }
        val res = DictationPipeline(null, r).process("see you tomorrow my friend", rewrite, noVocab)
        assertEquals("À demain, mon ami.", res.text)
    }
    @Test fun reformatWorksWithoutCleanup() = runTest {
        val custom = DictationStyle("c", "X", "x", builtIn = false)
        val res = DictationPipeline(null, Fake { "We ship on Friday." }).process("we ship on friday", custom, noVocab)
        assertEquals("We ship on Friday.", res.text); assertFalse(res.usedCleanup); assertTrue(res.usedReformat)
    }
    @Test fun addressesSkipCleanup() = runTest {
        val c = Fake { "mangled" }
        val res = DictationPipeline(c, null).process("please open https colon slash slash example dot com slash docs", Styles.NATURAL, noVocab)
        assertEquals(0, c.calls); assertTrue(res.text.contains("https://example.com/docs"))
    }
    @Test fun droppedSymbolIgnored() = runTest {
        val c = Fake { "Please tag the release today." }
        val res = DictationPipeline(c, null).process("please tag hashtag release today", Styles.NATURAL, noVocab)
        assertTrue(res.text.contains("#release")); assertNotNull(res.notice)
    }
    @Test fun vocabularyAppliedAndPassedToGuard() = runTest {
        val voc = Vocabulary(listOf(VocabEntry("Kubernetes", listOf(HeardVariant("cooper netties")))))
        val res = DictationPipeline(Fake { "We love Kubernetes." }, null).process("we love cooper netties", Styles.NATURAL, voc)
        assertEquals("We love Kubernetes.", res.text)
    }
    @Test fun cancellationPropagates() = runBlocking {
        val c = Fake { throw kotlinx.coroutines.CancellationException("x") }
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            DictationPipeline(c, null).process("we ship on friday", Styles.NATURAL, noVocab)
        }
        Unit
    }
}

class StoreTest {
    private fun tmp(): File = Files.createTempDirectory("af-core").toFile().also { it.deleteOnExit() }

    @Test fun settingsRoundTrip() {
        val d = File(tmp(), "nested")
        val s = SettingsStore(d)
        assertEquals(Settings(), s.settings.value)
        s.update { it.copy(historyDays = 9, noise = NoiseMode.FULL, appRules = listOf(AppRule("a.b", "email"))) }
        val again = SettingsStore(d).settings.value
        assertEquals(9, again.historyDays); assertEquals(NoiseMode.FULL, again.noise); assertEquals(5, again.maxRecordingMinutes)
        assertEquals(listOf(AppRule("a.b", "email")), again.appRules)
    }
    @Test fun settingsIgnoreUnknownKeysAndCorruptFile() {
        val d = tmp()
        File(d, "settings.json").writeText("""{"historyDays":7,"futureKey":true}""")
        assertEquals(7, SettingsStore(d).settings.value.historyDays)
        File(d, "settings.json").writeText("{not json")
        assertEquals(Settings(), SettingsStore(d).settings.value)
        assertTrue(File(d, "settings.json.bad").exists())
    }
    private fun entry(id: String, at: Long, words: Int = 3, audio: String? = null) =
        HistoryEntry(id, at, "raw $id", "text $id", "pkg", "natural", words, audio)

    @Test fun historyRoundTripAndOrder() {
        val d = tmp()
        val h = HistoryStore(d)
        h.add(entry("a", 1_000)); h.add(entry("b", 2_000))
        assertEquals(listOf("b", "a"), HistoryStore(d).entries.value.map { it.id })
        h.update(entry("a", 1_000).copy(text = "edited"))
        assertEquals("edited", h.entries.value.first { it.id == "a" }.text)
        h.delete("a")
        assertEquals(listOf("b"), HistoryStore(d).entries.value.map { it.id })
        assertEquals(6, HistoryStore(d).dailyWords.value.values.sum())
    }
    @Test fun historyPruneDeletesAudioAndOldDays() {
        val d = tmp()
        val wav = File(d, "x.wav").apply { writeText("x") }
        val day = 86_400_000L
        val now = 1_000 * day
        val h = HistoryStore(d)
        h.add(entry("old", now - 5 * day, audio = wav.path)); h.add(entry("new", now - day)); h.add(entry("ancient", now - 400 * day))
        h.prune(now, 3)
        assertEquals(listOf("new"), h.entries.value.map { it.id })
        assertFalse(wav.exists())
        assertEquals(2, h.dailyWords.value.size)  // ancient day dropped, others kept
        assertEquals(listOf("new"), HistoryStore(d).entries.value.map { it.id })
    }
    @Test fun historyCap() {
        val h = HistoryStore(tmp())
        for (i in 1..2_005) h.add(entry("e$i", i.toLong(), words = 0))
        assertEquals(2_000, h.entries.value.size)
        assertEquals("e2005", h.entries.value.first().id)
        assertNull(h.entries.value.find { it.id == "e1" })
    }
    @Test fun vocabularyStoreBasics() {
        val d = tmp()
        val v = VocabularyStore(d)
        v.add("GitHub", "get hub"); v.add("github", "git hub"); v.add("Zed")
        assertEquals(listOf("GitHub", "Zed").map { it.lowercase() }, v.entries.value.map { it.term.lowercase() })
        assertEquals(listOf("get hub", "git hub"), VocabularyStore(d).entries.value[0].heardAs.map { it.text })
        assertEquals("I use GitHub", v.vocabulary().replaceHeard("I use get hub"))
        v.removeVariant("github", "get hub"); assertEquals(1, v.entries.value[0].heardAs.size)
        v.remove("zed"); assertEquals(1, v.entries.value.size)
        v.replaceAll(emptyList()); assertTrue(VocabularyStore(d).entries.value.isEmpty())
    }
    @Test fun learnAppliesOnlyConfident() {
        val v = VocabularyStore(tmp())
        val changed = v.learn(listOf(
            CorrectionLearner.Correction("get hub", "GitHub", true),
            CorrectionLearner.Correction("noon", "3pm", false),
        ), now = 50)
        assertEquals(1, changed.size)
        assertTrue(changed[0].learned); assertEquals(50, changed[0].addedAt)
        assertEquals(1, v.entries.value.size)
        val again = v.learn(listOf(CorrectionLearner.Correction("GET HUB", "GitHub", true), CorrectionLearner.Correction("git hub", "GitHub", true)), 60)
        assertEquals(1, again.size)
        val e = v.entries.value[0]
        assertEquals(listOf(2, 1), e.heardAs.map { it.count }); assertEquals(60, e.heardAs[0].lastSeen)
        assertTrue(v.learn(emptyList(), 1).isEmpty())
    }
    @Test fun variantCap() {
        val v = VocabularyStore(tmp())
        v.learn((1..25).map { CorrectionLearner.Correction("heard$it", "Term", true) }, 1)
        v.learn(listOf(CorrectionLearner.Correction("heard3", "Term", true)), 2)
        val variants = v.entries.value[0].heardAs
        assertEquals(20, variants.size)
        assertTrue(variants.any { it.text == "heard3" && it.count == 2 })
    }
}
