package app.androidflow.engine

import android.content.Context
import app.androidflow.AppGraph
import app.androidflow.core.Compatibility
import app.androidflow.core.DictationPipeline
import app.androidflow.core.DictationStyle
import app.androidflow.core.ModelCatalog
import app.androidflow.core.ModelKind
import app.androidflow.core.PipelineResult
import app.androidflow.core.Refiner
import app.androidflow.core.Settings
import app.androidflow.core.SpeechRecognizer
import app.androidflow.core.Styles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

sealed interface EngineStatus {
    data object Idle : EngineStatus
    data class Loading(val what: String) : EngineStatus
    data object Ready : EngineStatus
    data class MissingModels(val ids: List<String>) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

data class StageTiming(val stage: String, val ms: Long)

/** Which model id is used for each kind: the user's choice if valid, else the phone's recommended pack. */
internal object ModelChoice {
    fun choose(settings: Settings, pack: List<String>): Map<ModelKind, String?> {
        fun pick(kind: ModelKind, chosen: String?): String? =
            chosen?.let { ModelCatalog.byId(it) }?.takeIf { it.kind == kind }?.id
                ?: pack.firstOrNull { ModelCatalog.byId(it)?.kind == kind }
        return linkedMapOf(
            ModelKind.VAD to pick(ModelKind.VAD, null),
            ModelKind.DENOISER to pick(ModelKind.DENOISER, null),
            ModelKind.ASR to pick(ModelKind.ASR, settings.asrModelId),
            ModelKind.CLEANUP to pick(ModelKind.CLEANUP, settings.cleanupModelId),
            ModelKind.REFORMATTER to pick(ModelKind.REFORMATTER, settings.reformatModelId),
        )
    }
}

/**
 * Owns loaded models chosen from Settings (or Compatibility.recommendedPack), keeps them warm for
 * Settings.keepWarmMinutes, and runs one dictation: front end → speech → DictationPipeline.
 */
class EngineHub(context: Context) {
    private val appContext = context.applicationContext
    private val graph: AppGraph get() = appContext as AppGraph
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Idle)
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    /** Guards the loaded-model fields. */
    private val mutex = Mutex()
    /** One dictation (or release) at a time. */
    private val runLock = Mutex()

    private var frontEnd: AudioFrontEnd? = null
    private var frontEndKey: Pair<String, String?>? = null
    private var recognizer: SpeechRecognizer? = null
    private var recognizerId: String? = null
    private val llms = HashMap<ModelKind, Pair<String, LlamaModel>>()
    private var releaseJob: Job? = null

    private val threads: Int get() = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)

    private fun choice(): Map<ModelKind, String?> =
        ModelChoice.choose(graph.settings.settings.value, Compatibility.recommendedPack(graph.models.deviceProfile()))

    fun activeModelIds(): List<String> = choice().values.filterNotNull()

    private fun missingRequired(c: Map<ModelKind, String?>): List<String> =
        listOfNotNull(c[ModelKind.VAD], c[ModelKind.ASR]).filter { !graph.models.isReady(it) }

    private fun keepAllWarm() = Compatibility.canKeepAllWarm(graph.models.deviceProfile())

    private fun llmId(c: Map<ModelKind, String?>, kind: ModelKind, enabled: Boolean): String? =
        c[kind]?.takeIf { enabled && graph.models.isReady(it) }

    // ── Loading ─────────────────────────────────────────────────────────────

    private suspend fun ensureFrontEnd(c: Map<ModelKind, String?>): AudioFrontEnd = mutex.withLock {
        val vad = c[ModelKind.VAD]!!
        val den = c[ModelKind.DENOISER]?.takeIf { graph.models.isReady(it) }
        val key = vad to den
        frontEnd?.takeIf { frontEndKey == key } ?: run {
            frontEnd?.let { runCatching { it.close() } }
            frontEnd = null
            _status.value = EngineStatus.Loading("noise removal and voice detection")
            val fe = withContext(Dispatchers.Default) {
                AudioFrontEnd(graph.models.dirFor(vad), den?.let { graph.models.dirFor(it) })
            }
            frontEnd = fe; frontEndKey = key
            fe
        }
    }

    private suspend fun ensureRecognizer(c: Map<ModelKind, String?>): SpeechRecognizer = mutex.withLock {
        val id = c[ModelKind.ASR]!!
        recognizer?.takeIf { recognizerId == id } ?: run {
            recognizer?.let { runCatching { it.close() } }
            recognizer = null
            _status.value = EngineStatus.Loading("speech model")
            val spec = ModelCatalog.byId(id)!!
            val r = withContext(Dispatchers.Default) { SpeechFactory.create(spec, graph.models.dirFor(id), threads) }
            recognizer = r; recognizerId = id
            r
        }
    }

    private suspend fun acquireLlm(kind: ModelKind, id: String): LlamaModel = mutex.withLock {
        llms[kind]?.takeIf { it.first == id }?.second ?: run {
            llms.remove(kind)?.let { runCatching { it.second.close() } }
            _status.value = EngineStatus.Loading(if (kind == ModelKind.CLEANUP) "cleanup model" else "formatting model")
            val spec = ModelCatalog.byId(id)!!
            val file = graph.models.dirFor(id).resolve(spec.files.first().name)
            // Never let a pipeline timeout interrupt a load: the model would be loaded but lost.
            withContext(NonCancellable + Dispatchers.Default) {
                val m = LlamaModel.load(file, 2048, threads)
                llms[kind] = id to m
                m
            }
        }
    }

    private suspend fun releaseLlm(kind: ModelKind) = withContext(NonCancellable) { mutex.withLock {
        llms.remove(kind)?.let { runCatching { it.second.close() } }
        Unit
    } }

    /** Loads the model on first use and, when memory is tight, closes it right after the pass. */
    private inner class LazyRefiner(val kind: ModelKind, val id: String, val keepWarm: Boolean) : Refiner {
        override suspend fun refine(text: String, style: DictationStyle, terms: List<String>): String {
            val model = acquireLlm(kind, id)
            try {
                val inner: Refiner = if (kind == ModelKind.CLEANUP) S1MiniRefiner(model) else ChatRefiner(model)
                return withContext(Dispatchers.Default) { inner.refine(text, style, terms) }
            } finally {
                if (!keepWarm) releaseLlm(kind)
            }
        }
    }

    private fun refinersFor(c: Map<ModelKind, String?>, s: Settings): Pair<Refiner?, Refiner?> {
        val warm = keepAllWarm()
        val cleanup = llmId(c, ModelKind.CLEANUP, s.cleanupEnabled)?.let { LazyRefiner(ModelKind.CLEANUP, it, warm) }
        val reformat = llmId(c, ModelKind.REFORMATTER, s.reformatEnabled)?.let { LazyRefiner(ModelKind.REFORMATTER, it, warm) }
        return cleanup to reformat
    }

    // ── Public API ──────────────────────────────────────────────────────────

    /** Preloads speech (and the cleanup model when everything may stay warm) so loading overlaps with speaking. */
    suspend fun warmUp() {
        val s = graph.settings.settings.value
        val c = choice()
        val missing = missingRequired(c)
        if (missing.isNotEmpty()) { _status.value = EngineStatus.MissingModels(missing); return }
        try {
            releaseJob?.cancel()
            ensureFrontEnd(c)
            ensureRecognizer(c)
            if (keepAllWarm()) llmId(c, ModelKind.CLEANUP, s.cleanupEnabled)?.let { acquireLlm(ModelKind.CLEANUP, it) }
            _status.value = EngineStatus.Ready
            scheduleRelease(s.keepWarmMinutes)
        } catch (t: Throwable) {
            _status.value = EngineStatus.Error(t.message ?: t.javaClass.simpleName)
        }
    }

    suspend fun dictate(samples: FloatArray, sampleRate: Int, styleId: String, appPackage: String?): PipelineResult =
        runLock.withLock {
            releaseJob?.cancel()
            val s = graph.settings.settings.value
            val c = choice()
            val missing = missingRequired(c)
            if (missing.isNotEmpty()) {
                _status.value = EngineStatus.MissingModels(missing)
                throw IllegalStateException("Speech models are not downloaded yet")
            }
            try {
                val t0 = System.nanoTime()
                val fe = ensureFrontEnd(c)
                val processed = withContext(Dispatchers.Default) { fe.process(samples, sampleRate, s.noise) }
                val t1 = System.nanoTime()
                val frontMs = (t1 - t0) / 1_000_000
                if (!processed.hasSpeech) {
                    _status.value = EngineStatus.Ready
                    scheduleRelease(s.keepWarmMinutes)
                    return@withLock PipelineResult("", "", "", false, false, "No speech heard", mapOf("denoise+vad" to frontMs))
                }
                val rec = ensureRecognizer(c)
                val raw = withContext(Dispatchers.Default) { rec.transcribe(processed.samples, sampleRate) }
                val speechMs = (System.nanoTime() - t1) / 1_000_000
                val (cleanup, reformat) = refinersFor(c, s)
                val style = Styles.byId(styleId, s.customStyles)
                // Load the cleanup model before the pipeline's clock starts, so the time limit covers only
                // the model's own work. The limit grows with the length of what was said.
                if (cleanup != null) llmId(c, ModelKind.CLEANUP, s.cleanupEnabled)?.let { id ->
                    runCatching { acquireLlm(ModelKind.CLEANUP, id) }
                }
                val words = raw.split(Regex("\\s+")).count { it.isNotBlank() }
                val timeoutMs = (10_000L + 300L * words).coerceAtMost(60_000L)
                val result = DictationPipeline(cleanup, reformat, timeoutMs).process(raw, style, graph.vocabulary.vocabulary())
                _status.value = EngineStatus.Ready
                scheduleRelease(s.keepWarmMinutes)
                result.copy(timingsMs = result.timingsMs + mapOf("denoise+vad" to frontMs, "speech" to speechMs))
            } catch (t: Throwable) {
                _status.value = EngineStatus.Error(t.message ?: t.javaClass.simpleName)
                throw t
            }
        }

    /** Times each stage on the given audio (for the Models screen). */
    suspend fun benchmark(samples: FloatArray, sampleRate: Int): List<StageTiming> = runLock.withLock {
        val s = graph.settings.settings.value
        val c = choice()
        val out = ArrayList<StageTiming>()
        suspend fun <T> timed(stage: String, block: suspend () -> T): T {
            val t = System.nanoTime()
            val r = block()
            out += StageTiming(stage, (System.nanoTime() - t) / 1_000_000)
            return r
        }
        val missing = missingRequired(c)
        if (missing.isNotEmpty()) { _status.value = EngineStatus.MissingModels(missing); return@withLock out }
        val fe = timed("load noise+vad") { ensureFrontEnd(c) }
        val processed = timed("denoise+vad") { withContext(Dispatchers.Default) { fe.process(samples, sampleRate, s.noise) } }
        val rec = timed("load speech") { ensureRecognizer(c) }
        val raw = timed("speech") { withContext(Dispatchers.Default) { rec.transcribe(processed.samples, sampleRate) } }
        val warm = keepAllWarm()
        val text = raw.ifBlank { "this is a test of the dictation pipeline" }
        llmId(c, ModelKind.CLEANUP, true)?.let { id ->
            timed("load cleanup") { acquireLlm(ModelKind.CLEANUP, id) }
            timed("cleanup") { LazyRefiner(ModelKind.CLEANUP, id, warm).refine(text, Styles.NATURAL, emptyList()) }
        }
        llmId(c, ModelKind.REFORMATTER, true)?.let { id ->
            timed("load reformatter") { acquireLlm(ModelKind.REFORMATTER, id) }
            timed("reformat") { LazyRefiner(ModelKind.REFORMATTER, id, warm).refine(text, Styles.EMAIL, emptyList()) }
        }
        if (!warm) mutex.withLock { closeLlms() }
        _status.value = EngineStatus.Ready
        scheduleRelease(s.keepWarmMinutes)
        out
    }

    fun releaseTextModels() {
        scope.launch { runLock.withLock { mutex.withLock { closeLlms() } } }
    }

    fun releaseAll() {
        releaseJob?.cancel()
        scope.launch { runLock.withLock { releaseEverything() } }
    }

    private fun scheduleRelease(minutes: Int) {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(minutes.coerceAtLeast(0) * 60_000L)
            runLock.withLock { releaseEverything() }
        }
    }

    private suspend fun releaseEverything() = mutex.withLock {
        closeLlms()
        recognizer?.let { runCatching { it.close() } }; recognizer = null; recognizerId = null
        frontEnd?.let { runCatching { it.close() } }; frontEnd = null; frontEndKey = null
        _status.value = EngineStatus.Idle
    }

    private fun closeLlms() {
        llms.values.forEach { runCatching { it.second.close() } }
        llms.clear()
    }
}
