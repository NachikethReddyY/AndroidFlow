package app.androidflow.service

import android.content.Context
import app.androidflow.core.PipelineResult
import kotlinx.coroutines.flow.StateFlow

// Contract for starting and stopping a dictation from the bubble, the tile or the app (service work).

enum class DictationTarget { FOCUSED_FIELD, IN_APP }

sealed interface SessionState {
    data object Idle : SessionState
    data class Recording(val level: Float, val seconds: Float, val target: DictationTarget) : SessionState
    data object Processing : SessionState
    /** [inserted] false means the text is waiting on a Copy card (field changed, password, refused). */
    data class Done(val result: PipelineResult, val inserted: Boolean, val target: DictationTarget) : SessionState
    data class Failed(val message: String, val canRetry: Boolean) : SessionState
}

object Dictation {
    val state: StateFlow<SessionState> get() = TODO()
    /** Starts recording (via the microphone foreground service) or, if recording, stops and processes. */
    fun toggle(context: Context, target: DictationTarget): Unit = TODO()
    fun start(context: Context, target: DictationTarget): Unit = TODO()
    fun stop(): Unit = TODO()
    fun cancel(): Unit = TODO()
    /** Re-runs the last failed recording. */
    fun retry(context: Context): Unit = TODO()
    fun dismiss(): Unit = TODO()
}
