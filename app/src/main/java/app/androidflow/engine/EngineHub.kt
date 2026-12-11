package app.androidflow.engine

import android.content.Context
import app.androidflow.core.PipelineResult
import kotlinx.coroutines.flow.StateFlow

sealed interface EngineStatus {
    data object Idle : EngineStatus
    data class Loading(val what: String) : EngineStatus
    data object Ready : EngineStatus
    data class MissingModels(val ids: List<String>) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

data class StageTiming(val stage: String, val ms: Long)

/**
 * Owns loaded models chosen from Settings (or Compatibility.recommendedPack), keeps them warm for
 * Settings.keepWarmMinutes, and runs one dictation: front end → speech → DictationPipeline.
 */
class EngineHub(context: Context) {
    val status: StateFlow<EngineStatus> get() = TODO()
    /** Model ids in use per kind after applying settings and the phone's recommended pack. */
    fun activeModelIds(): List<String> = TODO()
    suspend fun warmUp(): Unit = TODO()
    suspend fun dictate(samples: FloatArray, sampleRate: Int, styleId: String, appPackage: String?): PipelineResult = TODO()
    /** Times each stage on the given audio (for the Models screen). */
    suspend fun benchmark(samples: FloatArray, sampleRate: Int): List<StageTiming> = TODO()
    fun releaseTextModels(): Unit = TODO()
    fun releaseAll(): Unit = TODO()
}
