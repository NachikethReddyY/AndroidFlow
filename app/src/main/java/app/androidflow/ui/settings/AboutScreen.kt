package app.androidflow.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.androidflow.BuildConfig
import app.androidflow.core.ModelCatalog
import app.androidflow.ui.components.GroupCard
import app.androidflow.ui.components.LargeScreen
import app.androidflow.ui.components.RowDivider
import app.androidflow.ui.components.SectionLabel
import app.androidflow.ui.components.SettingRow

private const val REPO = "https://github.com/NachikethReddyY/AndroidFlow"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    LargeScreen(title = "About", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                GroupCard {
                    Column(Modifier.padding(20.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Text("Everything runs on your phone", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Speech recognition, noise removal, cleanup and formatting all happen on this device. Models are downloaded once; your voice and text are never sent to a server.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RowDivider()
                    SettingRow("Version", BuildConfig.VERSION_NAME)
                    RowDivider()
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Text("Source code", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            buildAnnotatedString {
                                withLink(
                                    LinkAnnotation.Url(
                                        REPO,
                                        TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)),
                                    ),
                                ) { append(REPO) }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                SectionLabel("Credits and licenses")
                GroupCard {
                    ModelCatalog.all.forEachIndexed { i, m ->
                        if (i > 0) RowDivider()
                        SettingRow(m.name, "${m.credit}  ·  ${m.license}")
                    }
                }
            }
        }
    }
}
