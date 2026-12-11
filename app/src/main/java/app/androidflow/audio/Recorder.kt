package app.androidflow.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.log10
import kotlin.math.sqrt

/** Growable float buffer; pure so it can be unit tested. */
class SampleBuffer(initial: Int = 16_000 * 30) {
    private var data = FloatArray(initial)
    var size = 0
        private set

    fun append(src: FloatArray, count: Int) {
        if (size + count > data.size) data = data.copyOf(maxOf(data.size * 2, size + count))
        System.arraycopy(src, 0, data, size, count)
        size += count
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

/** Maps a block's RMS to a 0..1 meter value (−50 dBFS → 0, −8 dBFS → 1). */
object Level {
    fun rms(block: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) sum += block[i] * block[i]
        return sqrt(sum / count).toFloat()
    }

    fun meter(rms: Float): Float {
        if (rms <= 1e-5f) return 0f
        val db = 20f * log10(rms)
        return ((db + 50f) / 42f).coerceIn(0f, 1f)
    }

    fun smooth(previous: Float, next: Float): Float =
        if (next > previous) previous + (next - previous) * 0.6f else previous + (next - previous) * 0.2f
}

/**
 * Records 16 kHz mono PCM into memory on a dedicated thread. [maxSeconds] is clamped to
 * [ABSOLUTE_MAX_SECONDS]; [onLimit] fires on the recorder thread when it is reached.
 */
class Recorder(maxSeconds: Int, private val onLimit: () -> Unit = {}) {
    companion object {
        const val SAMPLE_RATE = 16_000
        const val ABSOLUTE_MAX_SECONDS = 600
    }

    val maxSeconds: Int = maxSeconds.coerceIn(5, ABSOLUTE_MAX_SECONDS)
    private val maxSamples = this.maxSeconds * SAMPLE_RATE
    private val buffer = SampleBuffer()
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var smoothed = 0f
    @Volatile private var count = 0

    val level: Float get() = smoothed
    val seconds: Float get() = count / SAMPLE_RATE.toFloat()

    /** Throws IllegalStateException if the microphone cannot be opened. */
    @SuppressLint("MissingPermission")
    fun start() {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0) { "Microphone is not available" }
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, SAMPLE_RATE / 2),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Could not open the microphone (is another app using it?)")
        }
        record = rec
        running = true
        rec.startRecording()
        thread = Thread({ loop(rec) }, "AndroidFlow-Recorder").also { it.start() }
    }

    private fun loop(rec: AudioRecord) {
        val shorts = ShortArray(SAMPLE_RATE / 10)
        val floats = FloatArray(shorts.size)
        while (running) {
            val n = rec.read(shorts, 0, shorts.size)
            if (n <= 0) { if (n < 0) break else continue }
            for (i in 0 until n) floats[i] = shorts[i] / 32768f
            val room = maxSamples - buffer.size
            val take = minOf(n, room)
            buffer.append(floats, take)
            count = buffer.size
            smoothed = Level.smooth(smoothed, Level.meter(Level.rms(floats, take)))
            if (buffer.size >= maxSamples) {
                running = false
                onLimit()
                break
            }
        }
    }

    /** Stops capture and returns everything recorded. Safe to call more than once. */
    fun stop(): FloatArray {
        running = false
        runCatching { thread?.join(500) }
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
        smoothed = 0f
        return buffer.toArray()
    }
}
