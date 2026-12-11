package app.androidflow.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidflow.AppGraph
import app.androidflow.core.PipelineResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Runs [block]; during development contract calls may throw NotImplementedError, so any Throwable falls back. */
inline fun <T> safe(default: T, block: () -> T): T =
    try { block() } catch (t: Throwable) { default }

inline fun safeRun(block: () -> Unit) {
    try { block() } catch (t: Throwable) { /* contract not ready yet */ }
}

val graph: AppGraph get() = AppGraph.get()

/** Collects a contract StateFlow, falling back to a constant when the getter throws. */
@Composable
fun <T> collectSafe(default: T, get: () -> StateFlow<T>): State<T> {
    val flow = remember { safe<StateFlow<T>>(MutableStateFlow(default)) { get() } }
    return flow.collectAsStateWithLifecycle()
}

/** State shared between screens (the Try-it result is read by the Models screen). */
object UiState {
    val lastResult = MutableStateFlow<PipelineResult?>(null)
}

fun copyText(context: Context, text: String) {
    safeRun {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AndroidFlow", text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

fun formatBytes(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return if (mb >= 1000) String.format(Locale.US, "%.2f GB", mb / 1000) else String.format(Locale.US, "%.0f MB", mb)
}
