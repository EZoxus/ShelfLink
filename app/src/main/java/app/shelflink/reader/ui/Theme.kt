package app.shelflink.reader.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.data.Accent
import app.shelflink.reader.data.AppMode

/** Each accent is one ink colour. Everything else is mixed from it, so the app stays calm. */
val Accent.ink: Color
    get() = when (this) {
        Accent.FOREST -> Color(0xFF1F5B49)
        Accent.OCEAN -> Color(0xFF1F5276)
        Accent.PLUM -> Color(0xFF6B3B63)
        Accent.EMBER -> Color(0xFF99431F)
        Accent.GRAPHITE, Accent.PHONE -> Color(0xFF44484C)
    }

private fun Color.over(base: Color, amount: Float) = copy(alpha = amount).compositeOver(base)

private fun lightScheme(ink: Color): ColorScheme {
    val paper = ink.over(Color(0xFFFCFCFB), 0.02f)
    val text = ink.over(Color(0xFF161616), 0.18f)
    return lightColorScheme(
        primary = ink,
        onPrimary = Color.White,
        primaryContainer = ink.over(paper, 0.16f),
        onPrimaryContainer = ink.over(Color.Black, 0.55f),
        secondary = ink,
        onSecondary = Color.White,
        secondaryContainer = ink.over(paper, 0.12f),
        onSecondaryContainer = text,
        tertiary = ink,
        background = paper,
        onBackground = text,
        surface = paper,
        onSurface = text,
        surfaceVariant = ink.over(paper, 0.09f),
        onSurfaceVariant = text.copy(alpha = 0.70f).compositeOver(paper),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = ink.over(paper, 0.03f),
        surfaceContainer = ink.over(paper, 0.05f),
        surfaceContainerHigh = ink.over(paper, 0.07f),
        surfaceContainerHighest = ink.over(paper, 0.09f),
        outline = text.copy(alpha = 0.45f).compositeOver(paper),
        outlineVariant = text.copy(alpha = 0.14f).compositeOver(paper),
        surfaceTint = ink,
    )
}

private fun darkScheme(ink: Color, base: Color): ColorScheme {
    val bright = Color.White.over(ink, 0.58f)
    val text = Color(0xFFE4E3DF)
    return darkColorScheme(
        primary = bright,
        onPrimary = ink.over(Color.Black, 0.45f),
        primaryContainer = ink.over(base, 0.62f),
        onPrimaryContainer = Color.White.over(ink, 0.85f),
        secondary = bright,
        onSecondary = ink.over(Color.Black, 0.45f),
        secondaryContainer = bright.over(base, 0.18f),
        onSecondaryContainer = text,
        tertiary = bright,
        background = base,
        onBackground = text,
        surface = base,
        onSurface = text,
        surfaceVariant = bright.over(base, 0.13f),
        onSurfaceVariant = text.copy(alpha = 0.70f).compositeOver(base),
        surfaceContainerLowest = base,
        surfaceContainerLow = bright.over(base, 0.05f),
        surfaceContainer = bright.over(base, 0.08f),
        surfaceContainerHigh = bright.over(base, 0.11f),
        surfaceContainerHighest = bright.over(base, 0.14f),
        outline = text.copy(alpha = 0.45f).compositeOver(base),
        outlineVariant = text.copy(alpha = 0.16f).compositeOver(base),
        surfaceTint = bright,
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** The app with the colours that the user chose. */
@Composable
fun ShelfLinkTheme(content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext as ShelfLinkApp
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val dark = when (settings.mode) {
        AppMode.SYSTEM -> isSystemInDarkTheme()
        AppMode.LIGHT -> false
        AppMode.DARK, AppMode.BLACK -> true
    }
    WindowBars(isLight = !dark)
    ShelfLinkTheme(settings.accent, dark, black = settings.mode == AppMode.BLACK, content)
}

@Composable
fun ShelfLinkTheme(accent: Accent, dark: Boolean, black: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val base = if (black) Color.Black else Color(0xFF131514)
    val colors = remember(accent, dark, black) {
        when {
            accent == Accent.PHONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) {
                    val scheme = dynamicDarkColorScheme(context)
                    if (black) scheme.copy(background = base, surface = base) else scheme
                } else {
                    dynamicLightColorScheme(context)
                }
            dark -> darkScheme(accent.ink, base)
            else -> lightScheme(accent.ink)
        }
    }
    val typography = remember {
        // Titles are set in the same typeface that the reader offers for books.
        val bookish = FontFamily(
            Font(
                "fonts/Literata.ttf",
                context.assets,
                weight = FontWeight.SemiBold,
                variationSettings = FontVariation.Settings(FontVariation.weight(600)),
            )
        )
        val usual = Typography()
        fun androidx.compose.ui.text.TextStyle.bookish() = copy(fontFamily = bookish, fontWeight = FontWeight.SemiBold)
        usual.copy(
            headlineLarge = usual.headlineLarge.bookish(),
            headlineMedium = usual.headlineMedium.bookish(),
            headlineSmall = usual.headlineSmall.bookish(),
            titleLarge = usual.titleLarge.bookish(),
        )
    }
    MaterialTheme(colors, AppShapes, typography, content)
}
