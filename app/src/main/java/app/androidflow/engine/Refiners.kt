package app.androidflow.engine

import app.androidflow.core.DictationStyle
import app.androidflow.core.ReformatPrompt
import app.androidflow.core.Refiner
import app.androidflow.core.S1MiniPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Generous output budget from the input size: ~2 tokens per word plus headroom, capped. */
internal fun outputBudget(text: String): Int {
    val words = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
    return (words * 2 + 64).coerceAtMost(768)
}

/** Cleanup pass: S1MiniPrompt.build → LlamaModel.complete, think tags stripped, trimmed. */
class S1MiniRefiner(private val model: LlamaModel) : Refiner {
    override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String =
        withContext(Dispatchers.Default) {
            model.complete(S1MiniPrompt.build(text, style), maxTokens = outputBudget(text), stop = S1MiniPrompt.stop)
        }
}

/** Reformatter pass: ReformatPrompt.messages → LlamaModel.chat (Qwen3 / Gemma templates). */
class ChatRefiner(private val model: LlamaModel) : Refiner {
    override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String =
        withContext(Dispatchers.Default) {
            model.chat(ReformatPrompt.messages(text, style, terms), maxTokens = outputBudget(text))
        }
}
