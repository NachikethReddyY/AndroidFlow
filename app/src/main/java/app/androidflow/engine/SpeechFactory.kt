package app.androidflow.engine

import app.androidflow.core.ModelEngine
import app.androidflow.core.ModelSpec
import app.androidflow.core.SpeechRecognizer
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

object SpeechFactory {
    /** Parakeet (nemo transducer) or Moonshine via sherpa-onnx OfflineRecognizer. */
    fun create(spec: ModelSpec, dir: File, threads: Int): SpeechRecognizer {
        fun path(prefix: String): String {
            val f = spec.files.firstOrNull { it.name.startsWith(prefix) }
                ?: throw IllegalArgumentException("${spec.id} has no file starting with $prefix")
            return File(dir, f.name).path
        }
        val tokens = path("tokens")
        val model = when (spec.engine) {
            ModelEngine.PARAKEET -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = path("encoder"), decoder = path("decoder"), joiner = path("joiner"),
                ),
                tokens = tokens, numThreads = threads, modelType = "nemo_transducer", debug = false,
            )
            ModelEngine.MOONSHINE -> OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = path("preprocess"), encoder = path("encode"),
                    uncachedDecoder = path("uncached_decode"), cachedDecoder = path("cached_decode"),
                ),
                tokens = tokens, numThreads = threads, debug = false,
            )
            else -> throw IllegalArgumentException("Not a speech engine: ${spec.engine}")
        }
        val recognizer = OfflineRecognizer(null, OfflineRecognizerConfig(modelConfig = model, decodingMethod = "greedy_search"))
        return SherpaSpeech(recognizer)
    }

    private class SherpaSpeech(private val recognizer: OfflineRecognizer) : SpeechRecognizer {
        @Synchronized
        override fun transcribe(samples: FloatArray, sampleRate: Int): String {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate)
                recognizer.decode(stream)
                return recognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }

        @Synchronized
        override fun close() = recognizer.release()
    }
}
