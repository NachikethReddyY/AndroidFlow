package app.androidflow.engine

import app.androidflow.core.ModelKind
import app.androidflow.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelChoiceTest {
    private val pack8 = listOf("silero-vad", "gtcrn", "parakeet-v3", "s1-mini", "qwen3-0.6b")
    private val pack4 = listOf("silero-vad", "gtcrn", "moonshine-tiny", "s1-mini")

    @Test fun fallsBackToPack() {
        val c = ModelChoice.choose(Settings(), pack8)
        assertEquals("parakeet-v3", c[ModelKind.ASR]); assertEquals("qwen3-0.6b", c[ModelKind.REFORMATTER])
        assertEquals("silero-vad", c[ModelKind.VAD]); assertEquals("gtcrn", c[ModelKind.DENOISER])
    }
    @Test fun settingsOverride() =
        assertEquals("moonshine-base", ModelChoice.choose(Settings(asrModelId = "moonshine-base"), pack8)[ModelKind.ASR])
    @Test fun wrongKindOrUnknownIdIsIgnored() {
        val c = ModelChoice.choose(Settings(asrModelId = "s1-mini", cleanupModelId = "nope"), pack8)
        assertEquals("parakeet-v3", c[ModelKind.ASR]); assertEquals("s1-mini", c[ModelKind.CLEANUP])
    }
    @Test fun smallPhoneHasNoReformatter() =
        assertNull(ModelChoice.choose(Settings(), pack4)[ModelKind.REFORMATTER])
}
