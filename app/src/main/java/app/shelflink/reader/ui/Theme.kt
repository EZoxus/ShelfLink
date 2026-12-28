package app.shelflink.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F4D3F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE5DB),
    onPrimaryContainer = Color(0xFF0B2A20),
    secondaryContainer = Color(0xFFDCE8E2),
    onSecondaryContainer = Color(0xFF14211C),
    background = Color(0xFFF7F9F8),
    onBackground = Color(0xFF17201C),
    surface = Color(0xFFF7F9F8),
    onSurface = Color(0xFF17201C),
    surfaceVariant = Color(0xFFE1E8E4),
    onSurfaceVariant = Color(0xFF4A5750),
    surfaceContainer = Color(0xFFEDF2EF),
    surfaceContainerLow = Color(0xFFF1F5F3),
    surfaceContainerHigh = Color(0xFFE7EDEA),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CD0BC),
    onPrimary = Color(0xFF07382A),
    primaryContainer = Color(0xFF1F4D3F),
    onPrimaryContainer = Color(0xFFCFE5DB),
    secondaryContainer = Color(0xFF2B3A33),
    onSecondaryContainer = Color(0xFFDCE8E2),
    background = Color(0xFF101513),
    onBackground = Color(0xFFE0E6E3),
    surface = Color(0xFF101513),
    onSurface = Color(0xFFE0E6E3),
    surfaceVariant = Color(0xFF2A322E),
    onSurfaceVariant = Color(0xFFAEBAB4),
    surfaceContainer = Color(0xFF1A211E),
    surfaceContainerLow = Color(0xFF161C19),
    surfaceContainerHigh = Color(0xFF232B27),
)

@Composable
fun ShelfLinkTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}
