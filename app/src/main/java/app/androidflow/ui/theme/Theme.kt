package app.androidflow.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

/** Brand palette: a calm "signal chain" look on deep navy. */
object Brand {
    val Navy = Color(0xFF0B1433)
    val Surface = Color(0xFF121D45)
    val SurfaceHigh = Color(0xFF1A2756)
    val Outline = Color(0xFF24306A)
    val Text = Color(0xFFEEF1FF)
    val Muted = Color(0xFFA9B3D9)
    val Teal = Color(0xFF4FC1C6)
    val Yellow = Color(0xFFF7E463)
    val Red = Color(0xFFE8452C)
    val Blue = Color(0xFF3B4FD8)

    val LightBg = Color(0xFFF4F6FC)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceHigh = Color(0xFFE7EBF8)
    val LightOutline = Color(0xFFC9D0EA)
    val LightMuted = Color(0xFF4A5580)
    val LightTeal = Color(0xFF0E7C82)
}

private val DarkScheme = darkColorScheme(
    primary = Brand.Teal,
    onPrimary = Brand.Navy,
    primaryContainer = Color(0xFF16424F),
    onPrimaryContainer = Brand.Text,
    secondary = Brand.Yellow,
    onSecondary = Brand.Navy,
    secondaryContainer = Color(0xFF4A4520),
    onSecondaryContainer = Brand.Yellow,
    tertiary = Color(0xFF8E9CFF),
    onTertiary = Brand.Navy,
    background = Brand.Navy,
    onBackground = Brand.Text,
    surface = Brand.Navy,
    onSurface = Brand.Text,
    surfaceVariant = Brand.Surface,
    onSurfaceVariant = Brand.Muted,
    surfaceContainer = Brand.Surface,
    surfaceContainerLow = Brand.Surface,
    surfaceContainerHigh = Brand.SurfaceHigh,
    surfaceContainerHighest = Brand.SurfaceHigh,
    outline = Brand.Muted,
    outlineVariant = Brand.Outline,
    error = Brand.Red,
    onError = Color.White,
    errorContainer = Color(0xFF5A1D14),
    onErrorContainer = Color(0xFFFFDAD3),
)

private val LightScheme = lightColorScheme(
    primary = Brand.LightTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC7F0F2),
    onPrimaryContainer = Brand.Navy,
    secondary = Color(0xFF6B5F00),
    onSecondary = Color.White,
    secondaryContainer = Brand.Yellow,
    onSecondaryContainer = Brand.Navy,
    tertiary = Brand.Blue,
    onTertiary = Color.White,
    background = Brand.LightBg,
    onBackground = Brand.Navy,
    surface = Brand.LightBg,
    onSurface = Brand.Navy,
    surfaceVariant = Brand.LightSurface,
    onSurfaceVariant = Brand.LightMuted,
    surfaceContainer = Brand.LightSurface,
    surfaceContainerLow = Brand.LightSurface,
    surfaceContainerHigh = Brand.LightSurfaceHigh,
    surfaceContainerHighest = Brand.LightSurfaceHigh,
    outline = Brand.LightMuted,
    outlineVariant = Brand.LightOutline,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD3),
    onErrorContainer = Color(0xFF410002),
)

private val AppTypography: Typography = Typography().let { base ->
    fun TextStyle.bold() = copy(fontWeight = FontWeight.Bold)
    base.copy(
        headlineLarge = base.headlineLarge.bold(),
        headlineMedium = base.headlineMedium.bold(),
        headlineSmall = base.headlineSmall.bold(),
        titleLarge = base.titleLarge.bold(),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun AndroidFlowTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = AppTypography,
        content = content,
    )
}
