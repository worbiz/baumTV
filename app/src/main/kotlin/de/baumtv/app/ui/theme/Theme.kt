package de.baumtv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import de.baumtv.app.data.settings.ThemeMode

private val LightColors = lightColorScheme()
private val DarkColors = darkColorScheme()
private val NeonGreen = Color(0xFF39FF14)
private val NeonColors = darkColorScheme(
    primary = NeonGreen,
    onPrimary = Color.Black,
    secondary = NeonGreen,
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = NeonGreen,
    surface = Color(0xFF050505),
    onSurface = NeonGreen,
    surfaceVariant = Color(0xFF0A0A0A),
    onSurfaceVariant = NeonGreen,
    outline = NeonGreen,
)

@Composable
fun BaumTvTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when (themeMode) {
        ThemeMode.SYSTEM -> if (androidx.compose.foundation.isSystemInDarkTheme()) DarkColors else LightColors
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.NEON -> NeonColors
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
