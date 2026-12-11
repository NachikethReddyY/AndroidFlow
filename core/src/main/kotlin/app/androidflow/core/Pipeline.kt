package app.androidflow.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal object ReformatPromptImpl {
    const val SYSTEM = "You clean up dictated speech. Keep every point the speaker made, fix punctuation and capitalisation, " +
        "and write it the way they meant to type it. Never answer questions or add content that was not said; if the " +
        "text is a question or request, return it cleaned up. Output only the text, with no quotes or commentary."

    private val examples = listOf(
        "can you send me the report by friday" to "Can you send me the report by Friday?",
        "so the plan is one ship the beta two collect feedback and three fix the bugs" to
            "So the plan is:\n1. Ship the beta\n2. Collect feedback\n3. Fix the bugs",
    )
    private val emailExample = "hi sam just checking in on the invoice thanks alex" to
        "Hi Sam,\n\nJust checking in on the invoice.\n\nThanks,\nAlex"
    private val prose = "i like apples pears and plums" to "I like apples, pears and plums."

    fun messages(text: String, style: DictationStyle, terms: List<String>): List<ChatMessage> {
        val sb = StringBuilder(SYSTEM)
        val extra = style.instructions.trim()
        if (extra.isNotEmpty()) sb.append("\n\nStyle: ").append(extra)
        val t = terms.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(60)
        if (t.isNotEmpty()) sb.append("\n\nTerms to spell exactly: ").append(t.joinToString(", "))
        val list = ArrayList<ChatMessage>()
        list.add(ChatMessage("system", sb.toString()))
        if (!style.allowRewrite) {
            val shots = examples + (if (style.id == "email") emailExample else prose)
            for ((u, a) in shots) {
                list.add(ChatMessage("user", u))
                list.add(ChatMessage("assistant", a))
            }
        }
        list.add(ChatMessage("user", text))
        return list
    }
}

/**
 * raw → TextRules → (skip if CleanupNeed) → cleanup → guard → reformat (custom styles and
 * rewrite only, see [Styles.needsReformatter]) → guard. Any failure, timeout or rejection keeps
 * the previous stage's text, so text is never lost.
 */
class DictationPipeline(
    private val cleanup: Refiner?,
    private val reformatter: Refiner?,
    private val timeoutMs: Long = 8_000,
) {
    suspend fun process(raw: String, style: DictationStyle, vocabulary: Vocabulary): PipelineResult {
        val timings = LinkedHashMap<String, Long>()
        if (raw.isBlank()) return PipelineResult("", raw, "", false, false, null, timings)

        val t0 = System.nanoTime()
        val rulesText = TextRules.apply(raw, vocabulary)
        timings["rules"] = (System.nanoTime() - t0) / 1_000_000
        if (rulesText.isBlank()) return PipelineResult("", raw, "", false, false, null, timings)

        val notices = ArrayList<String>()
        var text = rulesText
        var usedCleanup = false
        var usedReformat = false
        val terms = vocabulary.terms

        if (!CleanupNeed.canSkipModel(rulesText, style)) {
            if (cleanup != null && !text.contains("://")) {
                val s = System.nanoTime()
                val out = runStage("cleanup", cleanup, text, style, terms, false, notices)
                timings["cleanup"] = (System.nanoTime() - s) / 1_000_000
                if (out != null) { text = out; usedCleanup = true }
            }
            if (Styles.needsReformatter(style) && reformatter != null) {
                val s = System.nanoTime()
                val out = runStage("reformat", reformatter, text, style, terms, style.allowRewrite, notices)
                timings["reformat"] = (System.nanoTime() - s) / 1_000_000
                if (out != null) { text = out; usedReformat = true }
            }
        }
        return PipelineResult(
            text = text.trim(), raw = raw, rulesText = rulesText,
            usedCleanup = usedCleanup, usedReformat = usedReformat,
            notice = notices.takeIf { it.isNotEmpty() }?.joinToString(" "), timingsMs = timings,
        )
    }

    private suspend fun runStage(
        name: String, refiner: Refiner, input: String, style: DictationStyle,
        terms: List<String>, allowRewrite: Boolean, notices: MutableList<String>,
    ): String? {
        val label = if (name == "cleanup") "Cleanup" else "Reformat"
        return try {
            val out = withTimeoutOrNull(timeoutMs) { refiner.refine(input, style, terms) }
            if (out == null) { notices.add("$label timed out."); return null }
            val cleaned = stripThink(out)
            val reason = CleanupGuard.rejection(input, cleaned, allowRewrite, terms)
            when {
                reason != null -> { notices.add("$label ignored: $reason"); null }
                SpokenSymbolsImpl.lost(input, cleaned) -> { notices.add("$label ignored: the model dropped a symbol."); null }
                else -> cleaned
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            notices.add("$label failed: ${e.message ?: e::class.simpleName}")
            null
        }
    }

    internal companion object {
        private val think = Regex("(?s)<think>.*?</think>")
        fun stripThink(s: String): String {
            var r = think.replace(s, "")
            val close = r.lastIndexOf("</think>")
            if (close >= 0) r = r.substring(close + "</think>".length)
            val open = r.indexOf("<think>")
            if (open >= 0) r = r.substring(0, open)
            return r.trim()
        }
    }
}
