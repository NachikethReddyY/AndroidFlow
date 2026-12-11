package app.androidflow.engine

import app.androidflow.core.ChatMessage
import java.io.File

class LlamaModel private constructor(private val handle: Long) : AutoCloseable {
    /** Applies the model's own chat template (llama_chat_apply_template), greedy decoding. */
    fun chat(messages: List<ChatMessage>, maxTokens: Int, stop: List<String> = emptyList()): String = TODO()
    /** Completes a prompt that is already formatted (S1-mini's ChatML). */
    fun complete(prompt: String, maxTokens: Int, stop: List<String> = emptyList()): String = TODO()
    override fun close(): Unit = TODO()

    companion object {
        fun load(path: File, contextSize: Int = 2048, threads: Int = 4): LlamaModel = TODO()
    }
}
