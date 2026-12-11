package app.androidflow.engine

import app.androidflow.core.NoiseMode
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import kotlin.math.sqrt

data class ProcessedAudio(val samples: FloatArray, val speechSeconds: Float, val hasSpeech: Boolean)

/** Pure maths for the front end, kept free of native code so it can be unit tested. */
object SpeechTrim {
    /** A detected speech segment: first sample and length. */
    data class Segment(val start: Int, val length: Int)

    /** Samples [start, end) to keep. */
    data class Range(val start: Int, val end: Int) {
        val length: Int get() = end - start
    }

    /**
     * From [padSeconds] before the first speech to [padSeconds] after the last, clamped to the clip.
     * Gaps between segments stay (cutting them breaks words). Null when there are no segments.
     */
    fun keepRange(segments: List<Segment>, totalSamples: Int, sampleRate: Int, padSeconds: Float = 0.25f): Range? {
        if (segments.isEmpty() || totalSamples <= 0) return null
        val pad = (padSeconds * sampleRate).toInt()
        val first = segments.minOf { it.start }
        val last = segments.maxOf { it.start + it.length }
        val start = (first - pad).coerceIn(0, totalSamples)
        val end = (last + pad).coerceIn(start, totalSamples)
        return if (end > start) Range(start, end) else null
    }

    /** Pads with zeros or trims so the result has exactly [length] samples. */
    fun align(samples: FloatArray, length: Int): FloatArray =
        if (samples.size == length) samples else samples.copyOf(length)

    /** FULL = denoised, GENTLE = half original and half denoised, OFF = original. */
    fun mix(original: FloatArray, denoised: FloatArray, mode: NoiseMode): FloatArray {
        val d = align(denoised, original.size)
        return when (mode) {
            NoiseMode.OFF -> original
            NoiseMode.FULL -> d
            NoiseMode.GENTLE -> FloatArray(original.size) { 0.5f * original[it] + 0.5f * d[it] }
        }
    }

    fun rms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sqrt(sum / samples.size).toFloat()
    }
}

/** Noise removal (GTCRN; GENTLE = 50/50 mix with the original) then Silero trimming (keeps 0.25 s lead-in). */
class AudioFrontEnd(vadDir: File, denoiserDir: File?) : AutoCloseable {
    private var vad: Vad? = Vad(
        null,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = File(vadDir, "silero_vad.onnx").path,
                threshold = 0.4f,
                minSilenceDuration = 0.3f,
                minSpeechDuration = 0.1f,
                windowSize = WINDOW,
                maxSpeechDuration = 60f,
            ),
            sampleRate = RATE,
            numThreads = 1,
            provider = "cpu",
            debug = false,
        ),
    )

    private var denoiser: OfflineSpeechDenoiser? = denoiserDir
        ?.let { File(it, "gtcrn_simple.onnx") }
        ?.takeIf { it.isFile }
        ?.let { model ->
            runCatching {
                OfflineSpeechDenoiser(
                    null,
                    OfflineSpeechDenoiserConfig(
                        model = OfflineSpeechDenoiserModelConfig(
                            gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(model = model.path),
                            numThreads = 1,
                            debug = false,
                            provider = "cpu",
                        ),
                    ),
                )
            }.getOrNull()
        }

    @Synchronized
    fun process(samples: FloatArray, sampleRate: Int, mode: NoiseMode): ProcessedAudio {
        val v = vad ?: throw IllegalStateException("AudioFrontEnd is closed")
        if (samples.isEmpty()) return ProcessedAudio(samples, 0f, false)

        var work = samples
        val d = denoiser
        if (mode != NoiseMode.OFF && d != null) {
            val out = runCatching { d.run(samples, sampleRate).samples }.getOrNull()
            if (out != null) work = SpeechTrim.mix(samples, out, mode)
        }

        val segments = detect(v, work)
        val range = SpeechTrim.keepRange(segments, work.size, sampleRate)
        if (range == null) {
            // Never lose a dictation to the detector: clear energy means keep the clip as recorded.
            return if (SpeechTrim.rms(samples) > FAILSAFE_RMS) {
                ProcessedAudio(samples, samples.size / sampleRate.toFloat(), true)
            } else ProcessedAudio(FloatArray(0), 0f, false)
        }
        val kept = work.copyOfRange(range.start, range.end)
        return ProcessedAudio(kept, kept.size / sampleRate.toFloat(), true)
    }

    private fun detect(v: Vad, audio: FloatArray): List<SpeechTrim.Segment> {
        val found = ArrayList<SpeechTrim.Segment>()
        fun drain() {
            while (!v.empty()) {
                val seg = v.front()
                found += SpeechTrim.Segment(seg.start.toInt(), seg.samples.size)
                v.pop()
            }
        }
        v.reset()
        var i = 0
        while (i < audio.size) {
            val n = minOf(WINDOW, audio.size - i)
            v.acceptWaveform(if (n == audio.size && i == 0) audio else audio.copyOfRange(i, i + n))
            drain()
            i += n
        }
        v.flush()
        drain()
        v.reset()
        return found
    }

    @Synchronized
    override fun close() {
        vad?.release(); vad = null
        denoiser?.release(); denoiser = null
    }

    private companion object {
        const val RATE = 16_000
        const val WINDOW = 512
        const val FAILSAFE_RMS = 0.01f
    }
}
