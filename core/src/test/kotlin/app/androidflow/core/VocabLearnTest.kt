package app.androidflow.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun v(term: String, vararg heard: String) = VocabEntry(term, heard.map { HeardVariant(it) })

class VocabularyTest {
    @Test fun wholeWordCaseInsensitive() {
        val voc = Vocabulary(listOf(v("Kubernetes", "cooper netties")))
        assertEquals("I love Kubernetes, ok.", voc.replaceHeard("I love Cooper Netties, ok."))
        assertEquals("cooper nettiesx", voc.replaceHeard("cooper nettiesx"))
        assertEquals("xcooper netties", voc.replaceHeard("xcooper netties"))
    }
    @Test fun multipleVariants() {
        val voc = Vocabulary(listOf(v("Kubernetes", "cooper netties", "kuber netties", "kubernetties")))
        assertEquals("Kubernetes and Kubernetes and Kubernetes", voc.replaceHeard("cooper netties and kuber netties and kubernetties"))
    }
    @Test fun longestVariantFirst() {
        val voc = Vocabulary(listOf(v("Alpha", "get"), v("GitHub", "get hub")))
        assertEquals("GitHub rocks", voc.replaceHeard("get hub rocks"))
        assertEquals("Alpha it", voc.replaceHeard("get it"))
    }
    @Test fun preservesPunctuation() {
        val voc = Vocabulary(listOf(v("GitHub", "get hub")))
        assertEquals("(GitHub), \"GitHub\"! GitHub?", voc.replaceHeard("(get hub), \"get hub\"! get hub?"))
    }
    @Test fun symbolsInTerm() =
        assertEquals("I like C++ a lot", Vocabulary(listOf(v("C++", "see plus plus"))).replaceHeard("I like see plus plus a lot"))
    @Test fun noEntries() = assertEquals("same", Vocabulary(emptyList()).replaceHeard("same"))
    @Test fun terms() = assertEquals(listOf("A", "B"), Vocabulary(listOf(v("A"), v("B"))).terms)
}

class VocabularyCsvTest {
    @Test fun roundTrip() {
        val entries = listOf(
            v("Kubernetes", "cooper netties", "kuber netties"),
            v("FluidAudio"),
            v("Say \"hi\", ok", "a,b", "line\nbreak"),
            v("=SUM(A1)", "plus"),
        )
        val csv = VocabularyCsv.export(entries)
        assertTrue(csv.startsWith("term,heard_as\n"))
        val back = VocabularyCsv.import(csv)
        assertEquals(entries.map { it.term }, back.map { it.term })
        assertEquals(entries.map { e -> e.heardAs.map { it.text } }, back.map { e -> e.heardAs.map { it.text } })
    }
    @Test fun oneRowPerVariant() {
        val csv = VocabularyCsv.export(listOf(v("K", "a", "b"), v("F")))
        assertEquals("term,heard_as\nK,a\nK,b\nF,\n", csv)
    }
    @Test fun importMergesDuplicates() {
        val back = VocabularyCsv.import("term,heard_as\nK,a\nk,b\nK,a\nF,\n")
        assertEquals(listOf("K", "F"), back.map { it.term })
        assertEquals(listOf("a", "b"), back[0].heardAs.map { it.text })
    }
    @Test fun importHandlesCrlfBomAndNoHeader() {
        val back = VocabularyCsv.import("\uFEFFFluidAudio\r\nAravinth,aravint;are vint\r\n\r\n")
        assertEquals(listOf("FluidAudio", "Aravinth"), back.map { it.term })
        assertEquals(listOf("aravint", "are vint"), back[1].heardAs.map { it.text })
    }
    @Test fun formulaGuard() = assertTrue(VocabularyCsv.export(listOf(v("=SUM"))).contains("'=SUM"))
}

class CorrectionLearnerTest {
    private fun learn(a: String, b: String) = CorrectionLearner.learn(a, b)

    @Test fun getHubToGitHub() {
        val c = learn("I pushed it to get hub today", "I pushed it to GitHub today")
        assertEquals(listOf(CorrectionLearner.Correction("get hub", "GitHub", true)), c)
    }
    @Test fun misheardName() =
        assertEquals(listOf(CorrectionLearner.Correction("aravint", "Aravinth", true)), learn("Send it to aravint tomorrow.", "Send it to Aravinth tomorrow."))
    @Test fun insideLargerDocument() {
        val c = learn("We use cooper netties on the server.", "Notes from Monday\n\nWe use Kubernetes on the server. More below.")
        assertEquals(1, c.size); assertEquals("Kubernetes", c[0].corrected); assertTrue(c[0].confident)
    }
    @Test fun camelCaseFromLowercase() =
        assertEquals(listOf(CorrectionLearner.Correction("fluidaudio", "FluidAudio", true)), learn("We love fluidaudio.", "We love FluidAudio."))
    @Test fun firstAndLastWord() {
        assertEquals("Aravinth", learn("aravint sent it.", "Aravinth sent it.").first().corrected)
        assertEquals("Aravinth", learn("Send it to aravint.", "Send it to Aravinth.").first().corrected)
    }
    @Test fun differentMeaningIsNotConfident() {
        val c = learn("the meeting is at noon", "the meeting is at 3pm")
        assertEquals(1, c.size)
        assertFalse(c[0].confident)
    }
    @Test fun differentCommonWordNotConfident() {
        val c = learn("Please send the report tomorrow.", "Please send the dog tomorrow.")
        assertTrue(c.none { it.confident })
    }
    @Test fun fullRewriteIsEmpty() {
        assertTrue(learn("Please send the report tomorrow.", "Something else entirely was typed here").isEmpty())
    }
    @Test fun heavilyEditedIsEmpty() =
        assertTrue(learn("one two three four five", "one 2 3 4 five").isEmpty())
    @Test fun caseOnlyIgnored() {
        assertTrue(learn("meet tomorrow", "Meet tomorrow").isEmpty())
        assertTrue(learn("Hello, world", "Hello world!").isEmpty())
    }
    @Test fun unchanged() = assertTrue(learn("same text here", "same text here").isEmpty())
    @Test fun emptyInputs() { assertTrue(learn("", "x").isEmpty()); assertTrue(learn("x", "").isEmpty()) }
    @Test fun acronym() {
        val c = learn("please open the a p i docs now", "please open the API docs now")
        assertTrue(c.any { it.corrected == "API" })
    }
    @Test fun phoneticKeys() {
        assertEquals(Phonetic.key("phone"), Phonetic.key("fone"))
        assertEquals(Phonetic.key("knight"), Phonetic.key("night"))
        assertTrue(LearnerImpl.soundsAlike("kubernetes", "cooperneties"))
        assertFalse(LearnerImpl.soundsAlike("noon", "3pm"))
    }
}
