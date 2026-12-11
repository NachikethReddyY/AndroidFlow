package app.androidflow.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal 16-bit mono PCM WAV reader/writer, used to keep audio for Retry. */
object Wav {
    fun encode(samples: FloatArray, sampleRate: Int): ByteArray {
        val dataLen = samples.size * 2
        val b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
            .putInt(sampleRate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataLen)
        for (s in samples) b.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        return b.array()
    }

    class Decoded(val samples: FloatArray, val sampleRate: Int)

    fun decode(bytes: ByteArray): Decoded {
        require(bytes.size >= 44 && String(bytes, 0, 4) == "RIFF") { "Not a WAV file" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rate = b.getInt(24)
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = b.getInt(pos + 4)
            if (id == "data") {
                val n = minOf(len, bytes.size - pos - 8) / 2
                val out = FloatArray(n) { b.getShort(pos + 8 + it * 2) / 32768f }
                return Decoded(out, rate)
            }
            pos += 8 + len
        }
        throw IllegalArgumentException("No audio data in WAV")
    }

    fun write(file: File, samples: FloatArray, sampleRate: Int) {
        file.parentFile?.mkdirs()
        file.writeBytes(encode(samples, sampleRate))
    }

    fun read(file: File): Decoded = decode(file.readBytes())
}
