package app.androidflow.ui.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidflow.core.Compatibility
import app.androidflow.core.DeviceProfile
import app.androidflow.core.Fit
import app.androidflow.core.ModelCatalog
import app.androidflow.core.ModelKind
import app.androidflow.core.ModelSpec
import app.androidflow.core.Settings
import app.androidflow.engine.ModelState
import app.androidflow.ui.UiState
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.GroupCard
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.RowDivider
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.formatBytes
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil

private val kindTitles = listOf(
    ModelKind.VAD to "Silence trimming",
    ModelKind.DENOISER to "Noise removal",
    ModelKind.ASR to "Speech to text",
    ModelKind.CLEANUP to "Cleanup",
    ModelKind.REFORMATTER to "Reformatter",
)

private fun advertisedGb(d: DeviceProfile) = ceil(d.totalRamGb - 0.25).toInt()

@Composable
fun ModelsScreen() {
    val states by collectSafe(emptyMap<String, ModelState>()) { graph.models.states }
    val settings by collectSafe(Settings()) { graph.settings.settings }
    val last by UiState.lastResult.collectAsStateWithLifecycle()
    val device = remember { safe(DeviceProfile(6.0, 4, "arm64-v8a", 34, 0L)) { graph.models.deviceProfile() } }
    val pack = remember(device) { safe(emptyList<String>()) { Compatibility.recommendedPack(device) } }
    val packBytes = pack.sumOf { ModelCatalog.byId(it)?.totalBytes ?: 0L }
    val packMissing = pack.filter { states[it] !is ModelState.Ready && states[it] !is ModelState.Downloading }

    var onDisk by remember { mutableLongStateOf(0L) }
    LaunchedEffect(states) { onDisk = withContext(Dispatchers.IO) { safe(0L) { graph.models.bytesOnDisk() } } }

    LargeScreen(title = "Model library") { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                GroupCard {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(device.model.ifBlank { "This phone" }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${advertisedGb(device)} GB RAM  ·  ${device.cpuCores} cores  ·  ${device.abi}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${formatBytes(device.freeStorageBytes)} free  ·  ${formatBytes(onDisk)} used by models",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { safeRun { graph.models.download(packMissing) } },
                        enabled = packMissing.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Text(if (packMissing.isEmpty()) "Recommended pack ready" else "Download recommended for your phone")
                    }
                    Text(
                        "${pack.size} models, ${formatBytes(packBytes)} in total",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
            kindTitles.forEach { (kind, title) ->
                val specs = ModelCatalog.ofKind(kind)
                if (specs.isEmpty()) return@forEach
                item(key = "h-$kind") { SectionLabel(title) }
                item(key = "g-$kind") {
                    val selectedId = when (kind) {
                        ModelKind.ASR -> settings.asrModelId
                        ModelKind.CLEANUP -> settings.cleanupModelId
                        ModelKind.REFORMATTER -> settings.reformatModelId
                        else -> null
                    } ?: pack.firstOrNull { ModelCatalog.byId(it)?.kind == kind }
                    GroupCard {
                        specs.forEachIndexed { i, spec ->
                            if (i > 0) RowDivider()
                            ModelRow(
                                spec = spec, device = device, state = states[spec.id] ?: ModelState.NotDownloaded,
                                inUse = spec.id == selectedId,
                                selectable = kind == ModelKind.ASR || kind == ModelKind.CLEANUP || kind == ModelKind.REFORMATTER,
                                onSelect = {
                                    safeRun {
                                        graph.settings.update {
                                            when (kind) {
                                                ModelKind.ASR -> it.copy(asrModelId = spec.id)
                                                ModelKind.CLEANUP -> it.copy(cleanupModelId = spec.id)
                                                else -> it.copy(reformatModelId = spec.id)
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            item { SectionLabel("Last dictation") }
            item {
                GroupCard {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val t = last?.timingsMs.orEmpty()
                        if (t.isEmpty()) Text(
                            "Record a sample on Home and its stage timings show up here.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) else t.forEach { (k, v) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(k, style = MaterialTheme.typography.bodyMedium)
                                Text("$v ms", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    spec: ModelSpec, device: DeviceProfile, state: ModelState,
    inUse: Boolean, selectable: Boolean, onSelect: () -> Unit,
) {
    val fit = safe(Fit.WORKS) { Compatibility.fit(spec, device) }
    val blocked = fit == Fit.TOO_HEAVY || fit == Fit.UNSUPPORTED
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(spec.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            FitBadge(fit)
        }
        Text(spec.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "${formatBytes(spec.totalBytes)} download  ·  about ${spec.ramUseMb} MB RAM",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (state) {
            is ModelState.NotDownloaded -> {
                if (blocked) Text(
                    if (fit == Fit.UNSUPPORTED) "This phone's processor isn't supported."
                    else "Too heavy for this phone: needs at least ${spec.minRamGb} GB of RAM.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
                FilledTonalButton(
                    onClick = { safeRun { graph.models.download(listOf(spec.id)) } },
                    enabled = !blocked, modifier = Modifier.height(48.dp),
                ) { Text("Download") }
            }
            is ModelState.Downloading -> {
                val p = if (state.bytesTotal > 0) state.bytesDone.toFloat() / state.bytesTotal else 0f
                LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${formatBytes(state.bytesDone)} of ${formatBytes(state.bytesTotal)}",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { safeRun { graph.models.cancel(spec.id) } }, modifier = Modifier.height(48.dp)) { Text("Cancel") }
                }
            }
            is ModelState.Verifying -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Verifying download", style = MaterialTheme.typography.bodySmall)
            }
            is ModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectable) {
                    RadioButton(selected = inUse, onClick = onSelect)
                    Text(
                        if (inUse) "In use" else "Use this one",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                } else Text("Ready", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Delete ${spec.name}") }
            }
            is ModelState.Failed -> {
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { safeRun { graph.models.download(listOf(spec.id)) } }, modifier = Modifier.height(48.dp)) { Text("Retry") }
            }
        }
        Text(
            "License: ${spec.license}  ·  By ${spec.credit}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${spec.name}?") },
        text = { Text("You can download it again later.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; safeRun { graph.models.delete(spec.id) } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun FitBadge(fit: Fit) {
    val (label, bg, fg) = when (fit) {
        Fit.RECOMMENDED -> Triple("Recommended", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        Fit.WORKS -> Triple("Works", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
        Fit.TOO_HEAVY -> Triple("Too heavy", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        Fit.UNSUPPORTED -> Triple("Unsupported", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
    }
    Surface(color = bg, shape = MaterialTheme.shapes.small) {
        Text(label, color = fg, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}
