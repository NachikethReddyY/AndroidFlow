package app.androidflow.engine

import app.androidflow.core.NoiseMode
import java.io.File

data class ProcessedAudio(val samples: FloatArray, val speechSeconds: Float, val hasSpeech: Boolean)

/** Noise removal (GTCRN; GENTLE = 50/50 mix with the original) then Silero trimming (keeps 0.25 s lead-in). */
class AudioFrontEnd(vadDir: File, denoiserDir: File?) : AutoCloseable {
    fun process(samples: FloatArray, sampleRate: Int, mode: NoiseMode): ProcessedAudio = TODO()
    override fun close(): Unit = TODO()
}
