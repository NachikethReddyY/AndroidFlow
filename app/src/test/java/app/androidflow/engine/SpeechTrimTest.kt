package app.androidflow.engine

import app.androidflow.core.NoiseMode
import org.junit.Assert.*
import org.junit.Test

class SpeechTrimTest {
    private val seg = SpeechTrim::Segment

    @Test fun noSegmentsGivesNull() = assertNull(SpeechTrim.keepRange(emptyList(), 16000, 16000))

    @Test fun padsBothSidesAndKeepsGaps() {
        val r = SpeechTrim.keepRange(listOf(seg(16000, 8000), seg(40000, 8000)), 100000, 16000)!!
        assertEquals(16000 - 4000, r.start)
        assertEquals(48000 + 4000, r.end)
    }

    @Test fun clampsToBounds() {
        val r = SpeechTrim.keepRange(listOf(seg(1000, 3000), seg(5000, 5000)), 10500, 16000)!!
        assertEquals(0, r.start)
        assertEquals(10500, r.end)
    }

    @Test fun segmentsOutOfOrder() {
        val r = SpeechTrim.keepRange(listOf(seg(40000, 100), seg(20000, 100)), 100000, 16000)!!
        assertEquals(16000, r.start)
        assertEquals(44100, r.end)
    }

    @Test fun alignPadsAndTrims() {
        assertEquals(5, SpeechTrim.align(floatArrayOf(1f, 2f, 3f), 5).size)
        assertArrayEquals(floatArrayOf(1f, 2f), SpeechTrim.align(floatArrayOf(1f, 2f, 3f), 2), 0f)
    }

    @Test fun mixModes() {
        val o = floatArrayOf(1f, 1f, 1f)
        val d = floatArrayOf(0f, 0f)
        assertArrayEquals(o, SpeechTrim.mix(o, d, NoiseMode.OFF), 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), SpeechTrim.mix(o, d, NoiseMode.FULL), 0f)
        assertArrayEquals(floatArrayOf(.5f, .5f, .5f), SpeechTrim.mix(o, d, NoiseMode.GENTLE), 1e-6f)
    }

    @Test fun rms() {
        assertEquals(0f, SpeechTrim.rms(FloatArray(0)), 0f)
        assertEquals(0.5f, SpeechTrim.rms(floatArrayOf(.5f, -.5f)), 1e-6f)
    }
}
