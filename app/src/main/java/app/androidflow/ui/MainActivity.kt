package app.androidflow.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.androidflow.ui.dictionary.DictionaryScreen
import app.androidflow.ui.history.HistoryScreen
import app.androidflow.ui.home.HomeScreen
import app.androidflow.ui.models.ModelsScreen
import app.androidflow.ui.settings.AboutScreen
import app.androidflow.ui.settings.SettingsScreen
import app.androidflow.ui.settings.StylesScreen
import app.androidflow.ui.theme.AndroidFlowTheme

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Home),
    Tab("models", "Models", Icons.Rounded.Memory),
    Tab("dictionary", "Dictionary", Icons.Rounded.Book),
    Tab("history", "History", Icons.Rounded.History),
    Tab("settings", "Settings", Icons.Rounded.Settings),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { app.androidflow.service.Dictation.pruneHistory() }
        enableEdgeToEdge()
        setContent { AndroidFlowTheme { AppRoot() } }
    }
}

@Composable
private fun AppRoot() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val imeUp = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Styles and About live under Settings, so Settings stays highlighted.
    val selectedRoute = when (dest?.route) { "styles", "about" -> "settings"; else -> dest?.route }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!imeUp) NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedRoute == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav, startDestination = "home",
            modifier = Modifier.fillMaxSize().padding(bottom = if (imeUp) 0.dp else padding.calculateBottomPadding()).imePadding(),
        ) {
            composable("home") { HomeScreen(onOpenModels = { nav.navigate("models") { launchSingleTop = true } }) }
            composable("models") { ModelsScreen() }
            composable("dictionary") { DictionaryScreen() }
            composable("history") { HistoryScreen() }
            composable("settings") { SettingsScreen(onStyles = { nav.navigate("styles") }, onAbout = { nav.navigate("about") }) }
            composable("styles") { StylesScreen(onBack = { nav.popBackStack() }) }
            composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
