package app.androidflow.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs real transcripts through the real pipeline with S1-mini, via a llama.cpp `llama-simple` binary.
 * Skipped unless these are set:
 *   ANDROIDFLOW_E2E_LLAMA  path to llama-simple
 *   ANDROIDFLOW_E2E_S1     path to s1-mini-q4_k_m.gguf
 *   ANDROIDFLOW_E2E_CORPUS JSON array of {"spoken","raw"}
 * Writes a report to build/e2e-report.txt.
 */
class RealModelE2ETest {
    private val llama = System.getenv("ANDROIDFLOW_E2E_LLAMA")
    private val s1 = System.getenv("ANDROIDFLOW_E2E_S1")
    private val corpus = System.getenv("ANDROIDFLOW_E2E_CORPUS")

    private inner class ProcessS1 : Refiner {
        override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String {
            val prompt = S1MiniPrompt.build(text, style)
            val p = ProcessBuilder(llama, "-m", s1, "-n", "200", prompt).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(120, TimeUnit.SECONDS)
            var gen = out.substringAfterLast("</think>\n\n", out)
            for (s in S1MiniPrompt.stop) gen = gen.substringBefore(s)
            return gen.trim()
        }
    }

    @Test
    fun corpusThroughPipeline() = runBlocking {
        assumeTrue(llama != null && s1 != null && corpus != null)
        val items = Json.parseToJsonElement(File(corpus!!).readText()).jsonArray
        val pipeline = DictationPipeline(ProcessS1(), null, timeoutMs = 120_000)
        val report = StringBuilder()
        for (style in listOf(Styles.MESSAGE, Styles.EMAIL)) {
            report.append("=== style ${style.id}\n")
            for (it in items) {
                val raw = it.jsonObject["raw"]!!.jsonPrimitive.content
                val r = pipeline.process(raw, style, Vocabulary(emptyList()))
                report.append("RAW   $raw\nRULES ${r.rulesText}\nOUT   ${r.text.replace("\n", "⏎")}\n")
                report.append("      cleanup=${r.usedCleanup} notice=${r.notice} ms=${r.timingsMs}\n\n")
            }
        }
        File("build/e2e-report.txt").writeText(report.toString())
        println(report)
    }
}
