package app.androidflow.ui.home

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.androidflow.core.Compatibility
import app.androidflow.core.DeviceProfile
import app.androidflow.core.ModelKind
import app.androidflow.core.ModelCatalog
import app.androidflow.core.Settings as FlowSettings
import app.androidflow.engine.ModelState
import app.androidflow.service.Dictation
import app.androidflow.service.DictationTarget
import app.androidflow.service.SessionState
import app.androidflow.ui.UiState
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.GroupCard
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.RowDivider
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.components.reduceMotion
import app.androidflow.ui.copyText
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import app.androidflow.ui.theme.Brand
import java.time.LocalDate

private const val A11Y_COMPONENT = "app.androidflow/app.androidflow.service.FlowAccessibilityService"

private fun hasPermission(c: Context, p: String) =
    ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

private fun accessibilityEnabled(c: Context): Boolean {
    val target = ComponentName.unflattenFromString(A11Y_COMPONENT)
    val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return list.split(':').any { ComponentName.unflattenFromString(it) == target }
}

@Composable
fun HomeScreen(onOpenModels: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }

    val micGranted = remember(tick) { hasPermission(context, Manifest.permission.RECORD_AUDIO) }
    val notifGranted = remember(tick) { hasPermission(context, Manifest.permission.POST_NOTIFICATIONS) }
    val a11yOn = remember(tick) { safe(false) { accessibilityEnabled(context) } }

    val states by collectSafe(emptyMap()) { graph.models.states }
    val device = remember {
        safe(DeviceProfile(6.0, 4, "arm64-v8a", 34, 0L)) { graph.models.deviceProfile() }
    }
    val pack = remember(device) { safe(emptyList()) { Compatibility.recommendedPack(device) } }
    val packReady = pack.count { states[it] is ModelState.Ready }
    val modelsDone = states["silero-vad"] is ModelState.Ready &&
        ModelCatalog.ofKind(ModelKind.ASR).any { states[it.id] is ModelState.Ready }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    val setupComplete = micGranted && notifGranted && modelsDone && a11yOn

    LargeScreen(title = "AndroidFlow") { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                TryItPanel(micGranted = micGranted, requestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) })
            }
            item { TodayWords() }
            item {
                AnimatedVisibility(visible = !setupComplete) {
                    Column {
                        SectionLabel("Finish setup")
                        GroupCard {
                            SetupRow("Microphone", "Needed to hear you.", micGranted, "Allow") {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                            RowDivider()
                            SetupRow("Notifications", "Shows download and recording status.", notifGranted, "Allow") {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            RowDivider()
                            SetupRow(
                                "Model pack", "$packReady of ${pack.size} recommended models downloaded.",
                                modelsDone, "Models", onAction = onOpenModels,
                            )
                            RowDivider()
                            SetupRow(
                                "Accessibility service", "Lets the bubble type into other apps.",
                                a11yOn, "Open",
                            ) {
                                safeRun { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                            if (!a11yOn) {
                                RowDivider()
                                SetupRow(
                                    "Allow restricted settings",
                                    "Android blocks accessibility for apps installed outside the Play Store. Open Settings, Apps, AndroidFlow, the three-dot menu, then Allow restricted settings.",
                                    false, "App info",
                                ) {
                                    safeRun {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupRow(title: String, body: String, done: Boolean, action: String, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = if (done) "Done" else "Not done",
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!done) FilledTonalButton(onClick = onAction, modifier = Modifier.height(48.dp)) { Text(action) }
    }
}

@Composable
private fun TodayWords() {
    val daily by collectSafe(emptyMap<String, Int>()) { graph.history.dailyWords }
    val today = daily[LocalDate.now().toString()] ?: 0
    Text(
        if (today == 0) "No words dictated today yet" else "$today words dictated today",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

private fun clock(seconds: Float): String {
    val s = seconds.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun TryItPanel(micGranted: Boolean, requestMic: () -> Unit) {
    val context = LocalContext.current
    val state by collectSafe<SessionState>(SessionState.Idle) { Dictation.state }
    val settings by collectSafe(FlowSettings()) { graph.settings.settings }
    val motion = !reduceMotion()

    val inApp = when (val s = state) {
        is SessionState.Recording -> s.target == DictationTarget.IN_APP
        is SessionState.Done -> s.target == DictationTarget.IN_APP
        else -> true
    }
    val effective = if (inApp) state else SessionState.Idle

    LaunchedEffect(effective) {
        (effective as? SessionState.Done)?.let { UiState.lastResult.value = it.result }
    }

    val recording = effective as? SessionState.Recording
    val level by animateFloatAsState(
        targetValue = recording?.level?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = tween(if (motion) 120 else 0), label = "level",
    )
    val buttonColor by animateColorAsState(
        if (recording != null) Brand.Red else MaterialTheme.colorScheme.primary,
        animationSpec = tween(if (motion) 250 else 0), label = "mic",
    )

    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            if (recording != null) {
                Box(
                    Modifier.size(176.dp).scale(0.62f + 0.38f * level).clip(CircleShape)
                        .background(Brand.Red.copy(alpha = 0.22f)),
                )
            }
            val busy = effective is SessionState.Processing
            Box(
                Modifier
                    .size(104.dp).clip(CircleShape).background(if (busy) MaterialTheme.colorScheme.surfaceContainerHigh else buttonColor)
                    .clickable(enabled = !busy, onClickLabel = if (recording != null) "Stop recording" else "Start dictation") {
                        if (!micGranted && recording == null) requestMic()
                        else safeRun { Dictation.toggle(context, DictationTarget.IN_APP) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    busy -> CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 3.dp)
                    recording != null -> Icon(Icons.Rounded.Stop, "Stop", Modifier.size(44.dp), tint = Color.White)
                    else -> Icon(Icons.Rounded.Mic, "Start dictation", Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }

        when (val s = effective) {
            is SessionState.Idle -> Text(
                "Tap to try dictation", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is SessionState.Recording -> {
                val remaining = settings.maxRecordingMinutes * 60f - s.seconds
                Text(clock(s.seconds), style = MaterialTheme.typography.titleLarge)
                if (remaining < 30f) Text(
                    "${remaining.coerceAtLeast(0f).toInt()} s left",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary,
                )
                TextButton(onClick = { safeRun { Dictation.cancel() } }, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Rounded.Close, null); Text("  Cancel")
                }
            }
            is SessionState.Processing -> Text("Cleaning up...", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is SessionState.Done -> ResultCard(s)
            is SessionState.Failed -> {
                Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.canRetry) Button(onClick = { safeRun { Dictation.retry(context) } }, modifier = Modifier.height(48.dp)) { Text("Retry") }
                    TextButton(onClick = { safeRun { Dictation.dismiss() } }, modifier = Modifier.height(48.dp)) { Text("Dismiss") }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(done: SessionState.Done) {
    val context = LocalContext.current
    var showRaw by remember(done) { mutableStateOf(false) }
    var edited by remember(done, showRaw) { mutableStateOf(if (showRaw) done.result.raw else done.result.text) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = edited, onValueChange = { edited = it },
            modifier = Modifier.fillMaxWidth(), minLines = 3,
            label = { Text(if (showRaw) "Raw transcript" else "Cleaned text") },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = showRaw, onCheckedChange = { showRaw = it })
            Text("Show raw", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { copyText(context, edited) }) { Icon(Icons.Rounded.ContentCopy, "Copy") }
            TextButton(onClick = { safeRun { Dictation.dismiss() } }, modifier = Modifier.height(48.dp)) { Text("Clear") }
        }
        val t = done.result.timingsMs
        if (t.isNotEmpty()) Text(
            t.entries.joinToString("  ·  ") { "${it.key} ${it.value} ms" },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        done.result.notice?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}
