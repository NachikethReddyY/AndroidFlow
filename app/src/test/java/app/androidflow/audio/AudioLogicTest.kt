package app.androidflow.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLogicTest {
    @Test fun bufferGrowsAndKeepsOrder() {
        val b = SampleBuffer(4)
        b.append(floatArrayOf(1f, 2f, 3f), 3)
        b.append(floatArrayOf(4f, 5f, 6f), 2)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f, 5f), b.toArray(), 0f)
    }
    @Test fun silenceIsZeroAndLoudIsHigh() {
        assertEquals(0f, Level.meter(Level.rms(FloatArray(100), 100)), 0f)
        assertTrue(Level.meter(Level.rms(FloatArray(100) { 0.5f }, 100)) > 0.8f)
    }
    @Test fun smoothingRisesFasterThanItFalls() {
        val up = Level.smooth(0f, 1f); val down = Level.smooth(1f, 0f)
        assertTrue(up > 1f - down)
    }
    @Test fun wavRoundTrip() {
        val s = floatArrayOf(0f, 0.5f, -0.5f, 1f)
        val d = Wav.decode(Wav.encode(s, 16_000))
        assertEquals(16_000, d.sampleRate)
        assertArrayEquals(s, d.samples, 0.001f)
    }
}
