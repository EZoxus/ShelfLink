package app.shelflink.reader.ui

import android.graphics.Matrix
import androidx.annotation.DrawableRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.dp
import app.shelflink.reader.R
import app.shelflink.reader.data.ShelfBackground

/** The wood that a bookshelf is made of. The pictures come from tools/wood.py. */
enum class Wood(
    @DrawableRes val picture: Int,
    val isDark: Boolean,
    /** Laid over the grain on the front of a shelf, so it stands out from the wall. */
    val front: Color,
    val edge: Color,
    val shadow: Color,
    val colors: ColorScheme,
) {
    NATURAL(
        R.drawable.wood_natural,
        isDark = false,
        front = Color(0x8C7A4A22),
        edge = Color(0xFFF1CF9E),
        shadow = Color(0xFF2A1608),
        colors = lightColorScheme(
            primary = Color(0xFF55300F),
            onPrimary = Color(0xFFFFF4E4),
            primaryContainer = Color(0xFFF8E9D2),
            onPrimaryContainer = Color(0xFF3B210C),
            secondary = Color(0xFF55300F),
            onSecondary = Color(0xFFFFF4E4),
            secondaryContainer = Color(0xFFF8E9D2),
            onSecondaryContainer = Color(0xFF3B210C),
            background = Color(0xFFF8E9D2),
            onBackground = Color(0xFF24130A),
            surface = Color(0xFFF8E9D2),
            onSurface = Color(0xFF24130A),
            surfaceVariant = Color(0xFFEBD3B0),
            onSurfaceVariant = Color(0xFF3A2212),
            surfaceContainerLowest = Color(0xFFFFF6E9),
            surfaceContainerLow = Color(0xFFF8E9D2),
            surfaceContainer = Color(0xFFE6C598),
            surfaceContainerHigh = Color(0xFFF5E4CA),
            surfaceContainerHighest = Color(0xFFEEDABB),
            outline = Color(0xFF5E3C20),
            outlineVariant = Color(0xFF6E4A2B),
            surfaceTint = Color(0xFF55300F),
        ),
    ),
    BLACK(
        R.drawable.wood_black,
        isDark = true,
        front = Color(0x26D9C3A6),
        edge = Color(0xFF6F6256),
        shadow = Color.Black,
        colors = darkColorScheme(
            primary = Color(0xFFE6C89F),
            onPrimary = Color(0xFF2E1F0F),
            primaryContainer = Color(0xFF453A31),
            onPrimaryContainer = Color(0xFFF6E8D4),
            secondary = Color(0xFFE6C89F),
            onSecondary = Color(0xFF2E1F0F),
            secondaryContainer = Color(0xFF574839),
            onSecondaryContainer = Color(0xFFF9EDDC),
            background = Color(0xFF1D1916),
            onBackground = Color(0xFFF3EADF),
            surface = Color(0xFF1D1916),
            onSurface = Color(0xFFF3EADF),
            surfaceVariant = Color(0xFF3A322B),
            onSurfaceVariant = Color(0xFFD3C7B8),
            surfaceContainerLowest = Color(0xFF141110),
            surfaceContainerLow = Color(0xFF231E1A),
            surfaceContainer = Color(0xFF191614),
            surfaceContainerHigh = Color(0xFF2D2722),
            surfaceContainerHighest = Color(0xFF38302A),
            outline = Color(0xFF9B8E7F),
            outlineVariant = Color(0xFF7A6E62),
            surfaceTint = Color(0xFFE6C89F),
        ),
    ),
}

/** The wood for the user's choice, or null for a plain shelf. */
fun ShelfBackground.wood(appIsDark: Boolean): Wood? = when (this) {
    ShelfBackground.AUTOMATIC -> if (appIsDark) Wood.BLACK else Wood.NATURAL
    ShelfBackground.NATURAL -> Wood.NATURAL
    ShelfBackground.BLACK -> Wood.BLACK
    ShelfBackground.PLAIN -> null
}

/** Colours that can be read on [wood], for everything inside. */
@Composable
fun WoodTheme(wood: Wood?, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = wood?.colors ?: MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
        content = content,
    )
}

/** Draws the wall and the planks of a wooden bookshelf. */
class WoodPainter(val wood: Wood, picture: ImageBitmap, scale: Float) {

    private val wall = grain(picture, Matrix().apply { setScale(scale, scale) })

    // The same picture on its side, because the grain follows the length of a plank.
    private val plank = grain(picture, Matrix().apply {
        setRotate(90f)
        postScale(scale, scale * 0.6f)
    })

    fun DrawScope.drawWall() = drawRect(wall)

    /** A shelf across the whole screen, with its top at [y]. */
    fun DrawScope.drawPlank(y: Float) {
        val height = PLANK.toPx()
        val fall = 14.dp.toPx()
        drawRect(
            Brush.verticalGradient(
                listOf(wood.shadow.copy(alpha = if (wood.isDark) 0.60f else 0.34f), Color.Transparent),
                startY = y + height,
                endY = y + height + fall,
            ),
            Offset(0f, y + height),
            Size(size.width, fall),
        )
        drawRect(plank, Offset(0f, y), Size(size.width, height))
        drawRect(wood.front, Offset(0f, y), Size(size.width, height))
        // Light on the front edge of the plank, and the dark line under it.
        drawRect(wood.edge, Offset(0f, y), Size(size.width, 1.5.dp.toPx()), alpha = 0.85f)
        drawRect(wood.shadow, Offset(0f, y + height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()), alpha = 0.45f)
    }

    /** The soft shadow of a book on the wall behind it. */
    fun DrawScope.drawBookShadow(book: Offset, bookSize: Size) {
        val reach = 9.dp.toPx()
        val strong = wood.shadow.copy(alpha = if (wood.isDark) 0.55f else 0.36f)
        val right = book.x + bookSize.width
        val top = book.y + reach * 0.7f
        drawRect(
            Brush.horizontalGradient(listOf(strong, Color.Transparent), right, right + reach),
            Offset(right, top),
            Size(reach, bookSize.height - reach * 0.7f),
        )
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, strong.copy(alpha = strong.alpha * 0.5f)), book.x - reach * 0.5f, book.x),
            Offset(book.x - reach * 0.5f, top),
            Size(reach * 0.5f, bookSize.height - reach * 0.7f),
        )
    }

    private fun grain(picture: ImageBitmap, matrix: Matrix) = ShaderBrush(
        ImageShader(picture, TileMode.Repeated, TileMode.Repeated).apply { setLocalMatrix(matrix) }
    )

    companion object {
        /** How thick a shelf is. */
        val PLANK = 13.dp
    }
}

@Composable
fun rememberWoodPainter(wood: Wood): WoodPainter {
    val resources = LocalResources.current
    val density = LocalDensity.current.density
    return remember(wood, density) {
        // A board is as wide as a thumb is long, on any screen.
        WoodPainter(wood, ImageBitmap.imageResource(resources, wood.picture), density / 2f)
    }
}
