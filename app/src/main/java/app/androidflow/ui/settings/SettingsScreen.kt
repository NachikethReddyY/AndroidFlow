package app.androidflow.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.androidflow.core.NoiseMode
import app.androidflow.core.Settings
import app.androidflow.core.Styles
import app.androidflow.ui.collectSafe
import app.androidflow.ui.components.GroupCard
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.NavRow
import app.androidflow.ui.components.RowDivider
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.components.SegmentedRow
import app.androidflow.ui.components.SwitchRow
import app.androidflow.ui.graph
import app.androidflow.ui.safe
import app.androidflow.ui.safeRun
import kotlin.math.roundToInt

private fun update(t: (Settings) -> Settings) = safeRun { graph.settings.update(t) }

@Composable
fun SettingsScreen(onStyles: () -> Unit, onAbout: () -> Unit) {
    val s by collectSafe(Settings()) { graph.settings.settings }
    val styleName = safe(s.defaultStyleId) { Styles.byId(s.defaultStyleId, s.customStyles).name }

    LargeScreen(title = "Settings") { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                SectionLabel("Audio")
                GroupCard {
                    SegmentedRow(
                        "Noise removal",
                        listOf(NoiseMode.OFF to "Off", NoiseMode.GENTLE to "Gentle", NoiseMode.FULL to "Full"),
                        s.noise, { m -> update { it.copy(noise = m) } },
                        note = "Gentle is recommended. Gentle blends cleaned and original audio; it helped in noisy rooms and never hurt in our tests. Full strength can remove sounds the recogniser needs.",
                    )
                    RowDivider()
                    SegmentedRow(
                        "Longest recording",
                        listOf(2 to "2 min", 5 to "5 min", 10 to "10 min"),
                        s.maxRecordingMinutes, { m -> update { it.copy(maxRecordingMinutes = m) } },
                        note = "Recording stops at this length and transcribes; tap again to keep going.",
                    )
                }

                SectionLabel("Text")
                GroupCard {
                    SwitchRow("Cleanup", "Removes fillers and fixes self-corrections.", s.cleanupEnabled) { v -> update { it.copy(cleanupEnabled = v) } }
                    RowDivider()
                    SwitchRow("Reformatter", "Used for custom styles and rewrites.", s.reformatEnabled) { v -> update { it.copy(reformatEnabled = v) } }
                    RowDivider()
                    SwitchRow("Learn words automatically", "Adds names and terms you correct after dictating.", s.autoLearn) { v -> update { it.copy(autoLearn = v) } }
                    RowDivider()
                    NavRow("Default style", styleName, onStyles)
                }

                SectionLabel("Bubble")
                GroupCard {
                    SwitchRow("Show bubble", null, s.bubbleEnabled) { v -> update { it.copy(bubbleEnabled = v) } }
                    RowDivider()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Text("Size: ${s.bubbleSizeDp} dp", style = MaterialTheme.typography.bodyLarge)
                        Slider(
                            value = s.bubbleSizeDp.toFloat(), onValueChange = { v -> update { it.copy(bubbleSizeDp = v.roundToInt()) } },
                            valueRange = 44f..72f, steps = 27,
                        )
                    }
                    RowDivider()
                    SwitchRow("Hold to talk", "Off means tap once to start and again to stop.", s.holdToTalk) { v -> update { it.copy(holdToTalk = v) } }
                    RowDivider()
                    SwitchRow("Haptics", null, s.haptics) { v -> update { it.copy(haptics = v) } }
                    RowDivider()
                    SwitchRow("Sounds", null, s.sounds) { v -> update { it.copy(sounds = v) } }
                }

                SectionLabel("Memory and storage")
                GroupCard {
                    SegmentedRow(
                        "Keep models ready",
                        listOf(1 to "1 min", 3 to "3 min", 10 to "10 min"),
                        s.keepWarmMinutes, { m -> update { it.copy(keepWarmMinutes = m) } },
                        note = "How long models stay loaded after you stop dictating. Longer is faster to start but uses more memory.",
                    )
                    RowDivider()
                    SegmentedRow(
                        "Keep history for",
                        listOf(1 to "1 day", 3 to "3 days", 7 to "7 days", 30 to "30 days"),
                        s.historyDays, { m -> update { it.copy(historyDays = m) } },
                        note = "Older dictations are deleted automatically to save space. Daily word counts are kept.",
                    )
                }

                SectionLabel("About")
                GroupCard { NavRow("About AndroidFlow", "Privacy, credits and licenses", onAbout) }
            }
        }
    }
}
