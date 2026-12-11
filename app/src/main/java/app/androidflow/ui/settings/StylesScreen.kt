package app.androidflow.ui.settings

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.androidflow.core.AppRule
import app.androidflow.core.AppRules
import app.androidflow.core.DictationStyle
import app.androidflow.core.Settings
import app.androidflow.core.Styles
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.GroupCard
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.RowDivider
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

private fun update(t: (Settings) -> Settings) = safeRun { graph.settings.update(t) }

private data class AppInfo(val pkg: String, val label: String)

private fun launchableApps(pm: PackageManager): List<AppInfo> = safe(emptyList()) {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    pm.queryIntentActivities(intent, 0)
        .map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}

@Composable
fun StylesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val s by collectSafe(Settings()) { graph.settings.settings }
    val all = remember(s.customStyles) { safe(s.customStyles) { Styles.builtIns + s.customStyles } }
    val defaults = remember { safe(emptyList<AppRule>()) { AppRules.defaults } }
    fun styleName(id: String) = all.firstOrNull { it.id == id }?.name ?: id
    fun appName(pkg: String) = safe(pkg) {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }

    var pickingApp by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<DictationStyle?>(null) }
    var creating by remember { mutableStateOf(false) }

    LargeScreen(title = "Styles", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item { SectionLabel("Default style") }
            item {
                GroupCard {
                    all.forEachIndexed { i, st ->
                        if (i > 0) RowDivider()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { update { it.copy(defaultStyleId = st.id) } }
                                .padding(start = 8.dp, end = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = st.id == s.defaultStyleId, onClick = { update { it.copy(defaultStyleId = st.id) } })
                            Text(st.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            item { SectionLabel("Per-app styles") }
            item {
                GroupCard {
                    s.appRules.forEach { rule ->
                        RuleRow(appName(rule.packageName), rule.styleId, all, styleName(rule.styleId),
                            onPick = { id -> update { st -> st.copy(appRules = st.appRules.map { if (it.packageName == rule.packageName) it.copy(styleId = id) else it }) } },
                            onRemove = { update { st -> st.copy(appRules = st.appRules.filterNot { it.packageName == rule.packageName }) } })
                        RowDivider()
                    }
                    defaults.filter { d -> s.appRules.none { it.packageName == d.packageName } }.forEach { d ->
                        RuleRow(appName(d.packageName), d.styleId, all, styleName(d.styleId) + " (built in)",
                            onPick = { id -> update { st -> st.copy(appRules = st.appRules + AppRule(d.packageName, id)) } },
                            onRemove = null)
                        RowDivider()
                    }
                    TextButton(onClick = { pickingApp = true }, modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp)) {
                        Icon(Icons.Rounded.Add, null); Text("  Add app rule")
                    }
                }
            }

            item { SectionLabel("Custom styles") }
            item {
                GroupCard {
                    s.customStyles.forEach { st ->
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(st.name, style = MaterialTheme.typography.bodyLarge)
                                Text(st.instructions, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { editing = st }) { Icon(Icons.Rounded.Edit, "Edit ${st.name}") }
                            IconButton(onClick = {
                                update { cur ->
                                    cur.copy(
                                        customStyles = cur.customStyles.filterNot { it.id == st.id },
                                        defaultStyleId = if (cur.defaultStyleId == st.id) "natural" else cur.defaultStyleId,
                                        appRules = cur.appRules.filterNot { it.styleId == st.id },
                                    )
                                }
                            }) { Icon(Icons.Rounded.Delete, "Delete ${st.name}") }
                        }
                        RowDivider()
                    }
                    TextButton(onClick = { creating = true }, modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp)) {
                        Icon(Icons.Rounded.Add, null); Text("  New style")
                    }
                }
            }
        }
    }

    if (pickingApp) AppPickerDialog(
        onDismiss = { pickingApp = false },
        onPick = { pkg ->
            pickingApp = false
            update { st -> if (st.appRules.any { it.packageName == pkg }) st else st.copy(appRules = st.appRules + AppRule(pkg, st.defaultStyleId)) }
        },
    )
    if (creating || editing != null) StyleDialog(
        initial = editing,
        onDismiss = { creating = false; editing = null },
        onSave = { name, instr, rewrite ->
            val old = editing
            val style = DictationStyle(
                id = old?.id ?: "custom-" + UUID.randomUUID().toString().take(8),
                name = name, instructions = instr, allowRewrite = rewrite, builtIn = false,
            )
            update { st ->
                st.copy(customStyles = if (old == null) st.customStyles + style else st.customStyles.map { if (it.id == old.id) style else it })
            }
            creating = false; editing = null
        },
    )
}

@Composable
private fun RuleRow(
    app: String, styleId: String, styles: List<DictationStyle>, label: String,
    onPick: (String) -> Unit, onRemove: (() -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(app, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(label); Icon(Icons.Rounded.ExpandMore, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            styles.forEach { st -> DropdownMenuItem(text = { Text(st.name) }, onClick = { open = false; onPick(st.id) }) }
        }
        if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Rounded.Delete, "Remove rule for $app") }
    }
}

@Composable
private fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val pm = LocalContext.current.packageManager
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { launchableApps(pm) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose an app") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Search apps") }, modifier = Modifier.fillMaxWidth())
                val list = apps?.filter { q.isBlank() || it.label.contains(q, true) }
                when {
                    list == null -> Text("Loading apps...", modifier = Modifier.padding(16.dp))
                    list.isEmpty() -> Text(
                        "No apps found. If the list is empty, the app may need permission to see installed apps.",
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    )
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.pkg }) { a ->
                            Text(
                                a.label, style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(a.pkg) }
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun StyleDialog(initial: DictationStyle?, onDismiss: () -> Unit, onSave: (String, String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var instr by remember { mutableStateOf(initial?.instructions.orEmpty()) }
    var rewrite by remember { mutableStateOf(initial?.allowRewrite ?: false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New style" else "Edit style") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    instr, { instr = it }, label = { Text("Instructions") }, minLines = 3,
                    supportingText = { Text("For example: write like a friendly note to a colleague.") },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow rewriting", style = MaterialTheme.typography.bodyLarge)
                        Text("Lets the model rephrase freely, not just tidy.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(rewrite, { rewrite = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && instr.isNotBlank(), onClick = { onSave(name.trim(), instr.trim(), rewrite) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
