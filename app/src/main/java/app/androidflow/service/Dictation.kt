package app.androidflow.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import app.androidflow.AppGraph
import app.androidflow.audio.Recorder
import app.androidflow.audio.Wav
import app.androidflow.core.AppRules
import app.androidflow.core.HistoryEntry
import app.androidflow.core.PipelineResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

// Starting and stopping a dictation from the bubble, the tile or the app.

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
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Short messages such as "No speech heard" for the bubble to show as a toast. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val _autoStopped = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    /** Emits when a recording hit settings.maxRecordingMinutes and was stopped automatically. */
    val autoStopped: SharedFlow<Unit> = _autoStopped.asSharedFlow()

    /** Package of the app being dictated into; set by the accessibility service before [start]. */
    @Volatile var targetPackage: String? = null

    private val lock = Any()
    private var appContext: Context? = null
    private var recorder: Recorder? = null
    private var pendingStart = false
    private var target = DictationTarget.FOCUSED_FIELD
    private var job: Job? = null
    private var ticker: Job? = null
    private var session = 0
    private var packageForSession: String? = null
    private var maxSeconds = 0

    private class FailedJob(val entryId: String, val path: String, val target: DictationTarget, val pkg: String?)
    private var failed: FailedJob? = null

    private val graph get() = AppGraph.get()

    fun isRecording() = _state.value is SessionState.Recording

    fun toggle(context: Context, target: DictationTarget) {
        when (_state.value) {
            is SessionState.Recording -> stop()
            SessionState.Processing -> Unit
            else -> start(context, target)
        }
    }

    fun start(context: Context, target: DictationTarget) {
        val app = context.applicationContext
        synchronized(lock) {
            if (_state.value is SessionState.Recording || _state.value == SessionState.Processing) return
            appContext = app
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                _state.value = SessionState.Failed("Microphone permission is missing. Open AndroidFlow and allow the microphone.", false)
                return
            }
            this.target = target
            packageForSession = if (target == DictationTarget.FOCUSED_FIELD) targetPackage else null
            val s = graph.settings.settings.value
            maxSeconds = RecordingLimit.maxSeconds(s.maxRecordingMinutes)
            val mySession = ++session
            pendingStart = true
            _state.value = SessionState.Recording(0f, 0f, target)
            try {
                ContextCompat.startForegroundService(app, Intent(app, DictationService::class.java).setAction(DictationService.ACTION_START))
            } catch (t: Throwable) { // ForegroundServiceStartNotAllowedException, SecurityException
                fail("Could not start the microphone: ${t.message ?: t.javaClass.simpleName}")
                return
            }
            graph.scope.launch { runCatching { graph.engine.warmUp() } }
            graph.scope.launch {
                delay(4_000)
                synchronized(lock) {
                    if (session == mySession && pendingStart) fail("The microphone service did not start. Try again.")
                }
            }
        }
    }

    /** Called by [DictationService] once it is in the foreground; opens the microphone. */
    internal fun onServiceReady() {
        synchronized(lock) {
            if (!pendingStart) return
            pendingStart = false
            val mySession = session
            val rec = Recorder(maxSeconds) {
                graph.scope.launch { if (session == mySession) autoStop() }
            }
            try {
                rec.start()
            } catch (t: Throwable) {
                fail(t.message ?: "Could not open the microphone")
                return
            }
            recorder = rec
            appContext?.let { Haptics.tick(it) }
            ticker = graph.scope.launch {
                while (isActive) {
                    val r = recorder ?: break
                    if (_state.value !is SessionState.Recording) break
                    _state.value = SessionState.Recording(r.level, r.seconds, target)
                    delay(60)
                }
            }
        }
    }

    /** Called by [DictationService] when it could not enter the foreground. */
    internal fun onServiceFailed(message: String) = synchronized(lock) { fail(message) }

    private fun autoStop() {
        _autoStopped.tryEmit(Unit)
        appContext?.let { Haptics.tick(it, strong = true) }
        stop()
    }

    fun stop() {
        val samples: FloatArray
        val tgt: DictationTarget
        val pkg: String?
        synchronized(lock) {
            if (_state.value !is SessionState.Recording) return
            val rec = recorder
            if (rec == null) { cancel(); return }
            ticker?.cancel()
            samples = rec.stop()
            recorder = null
            tgt = target
            pkg = packageForSession
            appContext?.let { Haptics.tick(it) }
            if (samples.size < 16_000 * 3 / 10) {
                _state.value = SessionState.Idle
                _notices.tryEmit("Too short, nothing recorded")
                return
            }
            _state.value = SessionState.Processing
        }
        process(samples, tgt, pkg, null)
    }

    private fun process(samples: FloatArray, tgt: DictationTarget, pkg: String?, retryEntryId: String?) {
        val mySession = synchronized(lock) { session }
        job = graph.scope.launch {
            val g = graph
            val s = g.settings.settings.value
            val styleId = AppRules.styleIdFor(pkg, s.appRules + AppRules.defaults, s.defaultStyleId)
            val id = retryEntryId ?: UUID.randomUUID().toString()
            val result = try {
                g.engine.dictate(samples, Recorder.SAMPLE_RATE, styleId, pkg)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                saveFailed(id, samples, tgt, pkg, styleId, t, retryEntryId != null, mySession)
                return@launch
            }
            if (session != mySession) return@launch
            if (result.text.isBlank()) {
                finishEmpty(result.notice ?: "Nothing to insert", retryEntryId)
                return@launch
            }
            val entry = HistoryEntry(
                id = id, at = System.currentTimeMillis(), raw = result.raw, text = result.text,
                appPackage = pkg, styleId = styleId,
                words = result.text.trim().split(Regex("\\s+")).size, notice = result.notice,
            )
            if (retryEntryId != null) {
                g.history.update(entry)
                failed?.let { runCatching { java.io.File(it.path).delete() } }
                failed = null
            } else g.history.add(entry)
            pruneHistory()
            synchronized(lock) {
                if (session == mySession) _state.value = SessionState.Done(result, inserted = false, target = tgt)
            }
        }
    }

    private fun finishEmpty(notice: String, retryEntryId: String?) {
        if (retryEntryId != null) {
            graph.history.delete(retryEntryId)
            failed?.let { runCatching { java.io.File(it.path).delete() } }
            failed = null
        }
        _notices.tryEmit(notice)
        _state.value = SessionState.Idle
    }

    private fun saveFailed(id: String, samples: FloatArray, tgt: DictationTarget, pkg: String?, styleId: String,
                           t: Throwable, isRetry: Boolean, mySession: Int) {
        val g = graph
        val msg = t.message ?: t.javaClass.simpleName
        val path = runCatching {
            val f = (appContext ?: g).filesDir.resolve("failed").resolve("$id.wav")
            Wav.write(f, samples, Recorder.SAMPLE_RATE)
            f.absolutePath
        }.getOrNull()
        if (!isRetry) {
            g.history.add(HistoryEntry(id = id, at = System.currentTimeMillis(), raw = "", text = "", appPackage = pkg,
                styleId = styleId, words = 0, failedAudioPath = path, notice = msg))
        }
        synchronized(lock) {
            if (session != mySession) return
            failed = path?.let { FailedJob(id, it, tgt, pkg) }
            _state.value = SessionState.Failed("Transcription failed: $msg", canRetry = path != null)
        }
    }

    fun cancel() {
        synchronized(lock) {
            session++
            pendingStart = false
            ticker?.cancel()
            job?.cancel()
            recorder?.let { runCatching { it.stop() } }
            recorder = null
            appContext?.let { it.stopService(Intent(it, DictationService::class.java)) }
            _state.value = SessionState.Idle
        }
    }

    /** Re-runs the last failed recording. */
    fun retry(context: Context) {
        val f: FailedJob
        synchronized(lock) {
            f = failed ?: return
            if (_state.value == SessionState.Processing) return
            appContext = context.applicationContext
            _state.value = SessionState.Processing
        }
        val samples = runCatching { Wav.read(java.io.File(f.path)).samples }.getOrNull()
        if (samples == null) {
            _state.value = SessionState.Failed("The saved recording could not be read", false)
            return
        }
        target = f.target
        process(samples, f.target, f.pkg, f.entryId)
    }

    fun dismiss() {
        synchronized(lock) {
            val s = _state.value
            if (s is SessionState.Done || s is SessionState.Failed) _state.value = SessionState.Idle
        }
    }

    /** The bubble reports whether it managed to insert [result]. */
    fun reportInserted(result: PipelineResult, inserted: Boolean) {
        synchronized(lock) {
            val s = _state.value
            if (s is SessionState.Done && s.result === result) _state.value = s.copy(inserted = inserted)
        }
    }

    /** Drops history text older than settings.historyDays. Call on app/service start. */
    fun pruneHistory() {
        runCatching { graph.history.prune(System.currentTimeMillis(), graph.settings.settings.value.historyDays) }
    }

    private fun fail(message: String) {
        pendingStart = false
        ticker?.cancel()
        recorder?.let { runCatching { it.stop() } }
        recorder = null
        appContext?.let { it.stopService(Intent(it, DictationService::class.java)) }
        _state.value = SessionState.Failed(message, false)
    }
}
