package app.androidflow.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.StatFs
import app.androidflow.core.DeviceProfile
import app.androidflow.core.ModelCatalog
import app.androidflow.core.ModelSpec
import app.androidflow.engine.download.DownloadCancelled
import app.androidflow.engine.download.DownloadException
import app.androidflow.engine.download.ModelDownloader
import app.androidflow.service.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Downloading(val bytesDone: Long, val bytesTotal: Long) : ModelState
    data object Verifying : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

class ModelManager(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "models")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    private val one = Semaphore(1)

    private val _states = MutableStateFlow(ModelCatalog.all.associate { it.id to diskState(it) })

    /** State of every ModelCatalog id. */
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    fun deviceProfile(): DeviceProfile {
        val info = ActivityManager.MemoryInfo()
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return DeviceProfile(
            totalRamGb = info.totalMem / (1024.0 * 1024.0 * 1024.0),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "",
            sdk = Build.VERSION.SDK_INT,
            freeStorageBytes = StatFs(app.filesDir.path).availableBytes,
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
        )
    }

    fun dirFor(id: String): File = File(root, id)

    fun isReady(id: String): Boolean = _states.value[id] == ModelState.Ready

    /** Downloads (resuming partial files), checks size and SHA-256, then marks Ready. */
    fun download(ids: List<String>) {
        val todo = synchronized(jobs) {
            ids.mapNotNull { ModelCatalog.byId(it) }
                .filter { _states.value[it.id] != ModelState.Ready && jobs[it.id]?.isActive != true }
        }
        if (todo.isEmpty()) return
        todo.forEach { setState(it.id, ModelState.Downloading(0, it.totalBytes)) }
        runCatching {
            app.startForegroundService(Intent(app, DownloadService::class.java).setAction(DownloadService.ACTION_START))
        }
        synchronized(jobs) {
            for (spec in todo) {
                jobs[spec.id] = scope.launch { one.withPermit { run(spec) } }
            }
        }
    }

    private suspend fun run(spec: ModelSpec) {
        val job = coroutineContext[Job]!!
        val dir = dirFor(spec.id)
        val downloader = ModelDownloader(freeSpace = { StatFs(app.filesDir.path).availableBytes })
        val listener = object : ModelDownloader.Listener {
            override fun onProgress(bytesDone: Long, bytesTotal: Long) = setState(spec.id, ModelState.Downloading(bytesDone, bytesTotal))
            override fun onVerifying() = setState(spec.id, ModelState.Verifying)
        }
        setState(spec.id, ModelState.Downloading(0, spec.totalBytes))
        try {
            withContext(Dispatchers.IO) { downloader.download(spec.files, dir, listener) { !job.isActive } }
            setState(spec.id, ModelState.Ready)
        } catch (e: DownloadCancelled) {
            setState(spec.id, diskState(spec))
        } catch (e: kotlinx.coroutines.CancellationException) {
            setState(spec.id, diskState(spec))
            throw e
        } catch (e: DownloadException) {
            setState(spec.id, ModelState.Failed(e.userMessage))
        } catch (e: Exception) {
            setState(spec.id, ModelState.Failed(e.message ?: "The download failed."))
        } finally {
            synchronized(jobs) { jobs.remove(spec.id) }
        }
    }

    /** Stops the download of one model and keeps its `.part` file so it can resume. */
    fun cancel(id: String) {
        val job = synchronized(jobs) { jobs.remove(id) }
        job?.cancel()
        ModelCatalog.byId(id)?.let { setState(id, diskState(it)) }
    }

    fun cancelAll() {
        val active = synchronized(jobs) { jobs.keys.toList() }
        active.forEach { cancel(it) }
    }

    fun delete(id: String) {
        cancel(id)
        dirFor(id).deleteRecursively()
        setState(id, ModelState.NotDownloaded)
    }

    fun bytesOnDisk(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun setState(id: String, s: ModelState) = _states.update { it + (id to s) }

    private fun diskState(spec: ModelSpec): ModelState {
        val dir = dirFor(spec.id)
        val ready = spec.files.all { f -> File(dir, f.name).let { it.isFile && it.length() == f.bytes } }
        return if (ready) ModelState.Ready else ModelState.NotDownloaded
    }
}
