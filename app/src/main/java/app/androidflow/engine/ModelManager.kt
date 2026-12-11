package app.androidflow.engine

import android.content.Context
import app.androidflow.core.DeviceProfile
import kotlinx.coroutines.flow.StateFlow
import java.io.File

sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Downloading(val bytesDone: Long, val bytesTotal: Long) : ModelState
    data object Verifying : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

class ModelManager(context: Context) {
    /** State of every ModelCatalog id. */
    val states: StateFlow<Map<String, ModelState>> get() = TODO()
    fun deviceProfile(): DeviceProfile = TODO()
    fun dirFor(id: String): File = TODO()
    fun isReady(id: String): Boolean = TODO()
    /** Downloads (resuming partial files), checks size and SHA-256, then marks Ready. */
    fun download(ids: List<String>): Unit = TODO()
    fun cancel(id: String): Unit = TODO()
    fun delete(id: String): Unit = TODO()
    fun bytesOnDisk(): Long = TODO()
}
