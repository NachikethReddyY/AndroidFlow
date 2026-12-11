package app.androidflow.engine

import app.androidflow.core.ChatMessage
import java.io.File

/**
 * On-device llama.cpp model (greedy decoding, thinking off). One call at a time per model;
 * calls are serialised here. Native failures surface as RuntimeException.
 */
class LlamaModel private constructor(private var handle: Long) : AutoCloseable {
    private val lock = Any()

    /** Applies the model's own chat template (llama_chat_apply_template), greedy decoding. */
    fun chat(messages: List<ChatMessage>, maxTokens: Int, stop: List<String> = emptyList()): String = synchronized(lock) {
        val h = requireOpen()
        val raw = nativeChat(
            h,
            messages.map { it.role }.toTypedArray(),
            messages.map { it.content }.toTypedArray(),
            maxTokens,
            stop.toTypedArray(),
        )
        clean(raw, stop)
    }

    /** Completes a prompt that is already formatted (S1-mini's ChatML). */
    fun complete(prompt: String, maxTokens: Int, stop: List<String> = emptyList()): String = synchronized(lock) {
        val h = requireOpen()
        clean(nativeComplete(h, prompt, maxTokens, stop.toTypedArray()), stop)
    }

    override fun close() {
        synchronized(lock) {
            if (handle != 0L) {
                nativeFree(handle)
                handle = 0L
            }
        }
    }

    private fun requireOpen(): Long {
        check(handle != 0L) { "LlamaModel is closed" }
        return handle
    }

    companion object {
        private val libraryError: Throwable? by lazy {
            try {
                System.loadLibrary("androidflow_llm")
                null
            } catch (t: Throwable) {
                t
            }
        }

        private fun ensureLibrary() {
            libraryError?.let { throw IllegalStateException("Could not load libandroidflow_llm.so: ${it.message}", it) }
        }

        fun load(path: File, contextSize: Int = 2048, threads: Int = 4): LlamaModel {
            ensureLibrary()
            require(path.isFile) { "Model file not found: $path" }
            return LlamaModel(nativeLoad(path.absolutePath, contextSize, threads))
        }

        private val thinkBlock = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)

        /** Drops think blocks (and an unterminated trailing one) and stop strings, then trims. */
        internal fun clean(raw: String, stop: List<String>): String {
            var s = thinkBlock.replace(raw, "")
            val open = s.indexOf("<think>")
            if (open >= 0) s = s.substring(0, open)
            s = s.replace("</think>", "")
            for (st in stop) {
                if (st.isEmpty()) continue
                val i = s.indexOf(st)
                if (i >= 0) s = s.substring(0, i)
            }
            return s.trim()
        }

        @JvmStatic private external fun nativeLoad(path: String, contextSize: Int, threads: Int): Long
        @JvmStatic private external fun nativeComplete(handle: Long, prompt: String, maxTokens: Int, stop: Array<String>): String
        @JvmStatic private external fun nativeChat(handle: Long, roles: Array<String>, contents: Array<String>, maxTokens: Int, stop: Array<String>): String
        @JvmStatic private external fun nativeFree(handle: Long)
    }
}
