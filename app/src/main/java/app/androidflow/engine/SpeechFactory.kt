package app.androidflow.engine

import app.androidflow.core.ModelSpec
import app.androidflow.core.SpeechRecognizer
import java.io.File

object SpeechFactory {
    /** Parakeet (nemo transducer) or Moonshine via sherpa-onnx OfflineRecognizer. */
    fun create(spec: ModelSpec, dir: File, threads: Int): SpeechRecognizer = TODO()
}
