package app.androidflow.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingLimitTest {
    @Test fun clampsToCeiling() {
        assertEquals(300, RecordingLimit.maxSeconds(5))
        assertEquals(600, RecordingLimit.maxSeconds(60))
        assertEquals(10, RecordingLimit.maxSeconds(0))
    }
    @Test fun countdownOnlyInLast30s() {
        assertNull(RecordingLimit.countdown(300, 100f))
        assertEquals(30, RecordingLimit.countdown(300, 270f))
        assertEquals(1, RecordingLimit.countdown(300, 299f))
        assertEquals(0, RecordingLimit.countdown(300, 300f))
    }
    @Test fun passwordInputTypes() {
        assertTrue(InputKinds.isPasswordInputType(0x81))
        assertTrue(InputKinds.isPasswordInputType(0x91))
        assertTrue(InputKinds.isPasswordInputType(0xe1))
        assertTrue(InputKinds.isPasswordInputType(0x12))
        assertFalse(InputKinds.isPasswordInputType(0x1))
        assertFalse(InputKinds.isPasswordInputType(0xa1)) // email address
        assertFalse(InputKinds.isPasswordInputType(0x2))
    }
}
