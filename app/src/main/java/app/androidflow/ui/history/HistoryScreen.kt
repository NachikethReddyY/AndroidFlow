package app.androidflow.ui.history

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidflow.core.DictationStyle
import app.androidflow.core.HistoryEntry
import app.androidflow.core.Settings
import app.androidflow.core.Styles
import app.androidflow.service.Dictation
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.AddWordDialog
import app.androidflow.ui.components.EmptyState
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.copyText
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun appLabel(context: Context, pkg: String?): String {
    if (pkg == null) return "AndroidFlow"
    val pm = context.packageManager
    return safe(pkg) { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
}

@Composable
fun HistoryScreen() {
    val context = LocalContext.current
    val entries by collectSafe(emptyList<HistoryEntry>()) { graph.history.entries }
    val daily by collectSafe(emptyMap<String, Int>()) { graph.history.dailyWords }
    val settings by collectSafe(Settings()) { graph.settings.settings }
    var addFrom by remember { mutableStateOf<HistoryEntry?>(null) }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val todayWords = daily[today.toString()] ?: 0
    val weekWords = (0..6).sumOf { daily[today.minusDays(it.toLong()).toString()] ?: 0 }
    val groups = entries.sortedByDescending { it.at }.groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
    val labels = remember { mutableMapOf<String?, String>() }

    LargeScreen(title = "History") { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat("Today", todayWords, Modifier.weight(1f))
                    Stat("This week", weekWords, Modifier.weight(1f))
                }
            }
            if (groups.isEmpty()) item {
                EmptyState("Nothing here yet", "Dictations appear here for ${settings.historyDays} day${if (settings.historyDays == 1) "" else "s"}, then are deleted automatically.")
            }
            groups.forEach { (day, list) ->
                item(key = "d-$day") {
                    SectionLabel(
                        when (day) {
                            today -> "Today"
                            today.minusDays(1) -> "Yesterday"
                            else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                        },
                    )
                }
                items(list.size, key = { list[it].id }) { i ->
                    val e = list[i]
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.padding(bottom = 10.dp),
                    ) {
                        EntryCard(
                            e, labels.getOrPut(e.appPackage) { appLabel(context, e.appPackage) },
                            styleName = safe(e.styleId) { Styles.byId(e.styleId, settings.customStyles).name },
                            zone = zone, onAddWord = { addFrom = e },
                        )
                    }
                }
            }
        }
    }
    addFrom?.let { e ->
        AddWordDialog(
            context = e.text, onDismiss = { addFrom = null },
            onAdd = { t, h -> safeRun { graph.vocabulary.add(t, h) } },
        )
    }
}

@Composable
private fun Stat(label: String, words: Int, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(20.dp)) {
            Text("$words", style = MaterialTheme.typography.headlineMedium)
            Text("$label, words", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EntryCard(e: HistoryEntry, app: String, styleName: String, zone: ZoneId, onAddWord: () -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val time = Instant.ofEpochMilli(e.at).atZone(zone).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    Column(
        Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Text(
            e.text.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodyLarge,
            maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 12.dp),
        )
        if (expanded) {
            Text("Raw", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Text(e.raw, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
            e.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp)) }
        }
        Text(
            "$app  ·  $styleName  ·  $time  ·  ${e.words} words", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { copyText(context, e.text) }) { Icon(Icons.Rounded.ContentCopy, "Copy") }
            IconButton(onClick = onAddWord) { Icon(Icons.Rounded.BookmarkAdd, "Add word to dictionary") }
            if (e.failedAudioPath != null) IconButton(onClick = { safeRun { Dictation.retry(context) } }) { Icon(Icons.Rounded.Refresh, "Retry") }
            Row(Modifier.weight(1f)) {}
            IconButton(onClick = { safeRun { graph.history.delete(e.id) } }) { Icon(Icons.Rounded.Delete, "Delete") }
        }
    }
}
