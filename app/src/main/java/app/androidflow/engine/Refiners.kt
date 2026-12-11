package app.androidflow.engine

import app.androidflow.core.DictationStyle
import app.androidflow.core.Refiner

/** Cleanup pass: S1MiniPrompt.build → LlamaModel.complete, think tags stripped, trimmed. */
class S1MiniRefiner(private val model: LlamaModel) : Refiner {
    override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String = TODO()
}

/** Reformatter pass: ReformatPrompt.messages → LlamaModel.chat (Qwen3 / Gemma templates). */
class ChatRefiner(private val model: LlamaModel) : Refiner {
    override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String = TODO()
}
