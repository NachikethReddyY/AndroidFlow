package app.androidflow.ui.dictionary

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.androidflow.core.VocabEntry
import app.androidflow.core.VocabularyCsv
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.AddWordDialog
import app.androidflow.ui.components.EmptyState
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.reduceMotion
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DictionaryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val entries by collectSafe(emptyList<VocabEntry>()) { graph.vocabulary.entries }
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val motion = !reduceMotion()

    val learnedThisWeek = entries.count { it.learned && it.addedAt > System.currentTimeMillis() - WEEK_MS }
    val shown = entries
        .filter { query.isBlank() || it.term.contains(query, true) || it.heardAs.any { h -> h.text.contains(query, true) } }
        .sortedByDescending { it.addedAt }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                safe(false) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(VocabularyCsv.export(entries).toByteArray()) }
                    true
                }
            }
            snackbar.showSnackbar(if (ok) "Exported ${entries.size} words" else "Could not export")
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val count = withContext(Dispatchers.IO) {
                safe(-1) {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }.orEmpty()
                    val incoming = VocabularyCsv.import(text)
                    val merged = LinkedHashMap<String, VocabEntry>()
                    (entries + incoming).forEach { e ->
                        val key = e.term.lowercase()
                        val old = merged[key]
                        merged[key] = if (old == null) e else old.copy(
                            heardAs = (old.heardAs + e.heardAs).distinctBy { it.text.lowercase() },
                        )
                    }
                    graph.vocabulary.replaceAll(merged.values.toList())
                    incoming.size
                }
            }
            snackbar.showSnackbar(if (count >= 0) "Imported $count words" else "Could not read that file")
        }
    }

    LargeScreen(
        title = "Dictionary",
        snackbarHost = { SnackbarHost(snackbar) },
        actions = {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Import CSV") }, onClick = {
                    menu = false
                    import.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/vnd.ms-excel"))
                })
                DropdownMenuItem(text = { Text("Export CSV") }, onClick = { menu = false; export.launch("androidflow-dictionary.csv") })
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Add word") },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(
                        "AndroidFlow learns from your corrections: when you fix a misheard name or term after dictating, it's added here automatically.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (learnedThisWeek == 1) "1 word learned this week" else "$learnedThisWeek words learned this week",
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search words") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search") }
                        },
                    )
                }
            }
            if (shown.isEmpty()) item {
                EmptyState(
                    if (entries.isEmpty()) "No words yet" else "No matches",
                    if (entries.isEmpty()) "Add names and terms you use often, or just keep dictating and correcting." else "Try a different search.",
                )
            }
            items(shown, key = { it.term.lowercase() }) { entry ->
                val spec: FiniteAnimationSpec<IntOffset>? = if (motion) androidx.compose.animation.core.spring() else null
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.animateItem(
                        fadeInSpec = if (motion) androidx.compose.animation.core.tween(400) else null,
                        placementSpec = spec,
                        fadeOutSpec = if (motion) androidx.compose.animation.core.tween(200) else null,
                    ),
                ) { EntryCard(entry) }
            }
        }
    }
    if (adding) AddWordDialog(onDismiss = { adding = false }, onAdd = { t, h -> safeRun { graph.vocabulary.add(t, h) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryCard(entry: VocabEntry) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(entry.term, style = MaterialTheme.typography.titleMedium)
            if (entry.learned) Surface(
                color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(start = 10.dp),
            ) {
                Text(
                    "Learned", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Row(Modifier.weight(1f)) {}
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${entry.term}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Delete") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                    onClick = { menu = false; safeRun { graph.vocabulary.remove(entry.term) } },
                )
            }
        }
        if (entry.heardAs.isNotEmpty()) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(end = 12.dp),
        ) {
            entry.heardAs.forEach { v ->
                InputChip(
                    selected = false,
                    onClick = { safeRun { graph.vocabulary.removeVariant(entry.term, v.text) } },
                    label = { Text(if (v.count > 1) "${v.text}  ×${v.count}" else v.text) },
                    trailingIcon = { Icon(Icons.Rounded.Close, "Remove ${v.text}", Modifier.padding(0.dp)) },
                )
            }
        }
    }
}
