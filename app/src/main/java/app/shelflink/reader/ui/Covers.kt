package app.shelflink.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

private val CLOTHS = listOf(
    Color(0xFF2F5D50), Color(0xFF34506B), Color(0xFF6A3E5C), Color(0xFF8C4A2F),
    Color(0xFF5B5A33), Color(0xFF7A2F39), Color(0xFF3F4A54), Color(0xFF4B4275),
)

/**
 * A book's cover. [picture] can be a file or a web address.
 *
 * Until the picture is there, and for books that have none, this draws a cloth cover, with the title
 * on it where that helps, so a list of books is never a row of empty boxes.
 */
@Composable
fun BookCover(picture: Any?, title: String, author: String?, modifier: Modifier = Modifier, cloth: Color? = null) {
    var loaded by remember(picture) { mutableStateOf(false) }
    var failed by remember(picture) { mutableStateOf(false) }
    val background = cloth ?: remember(title) { CLOTHS[Math.floorMod(title.hashCode(), CLOTHS.size)] }

    val measurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.titleLarge.copy(color = Color(0xFFF6EFDF))
    val authorStyle = MaterialTheme.typography.labelSmall.copy(color = Color(0xCCF6EFDF))

    Box(
        modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .background(background)
            .drawWithCache {
                val large = size.width > 90.dp.toPx()
                // Small covers are in lists, next to their title. Writing it here too, for a moment,
                // would only make the list appear later.
                val isPlain = loaded || !large && picture != null && !failed
                val margin = size.width * 0.12f
                val width = (size.width - 2 * margin).toInt().coerceAtLeast(0)
                // The letters are part of a picture, so they don't follow the phone's text size.
                val writer = if (!isPlain && large && author != null) {
                    val style = authorStyle.copy(fontSize = 11.dp.toSp(), lineHeight = 14.dp.toSp())
                    measurer.measure(author, style, TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = width))
                } else {
                    null
                }
                val name = if (isPlain) {
                    null
                } else {
                    // Small enough for the longest word, because words shouldn't be split.
                    val longest = title.split(' ', '-').maxOf { it.length }.coerceAtLeast(1)
                    val letters = minOf(if (large) 15.dp else 7.dp, (size.width * 0.76f / (longest * 0.7f)).toDp()).toSp()
                    val height = (size.height - 2 * margin - (writer?.size?.height ?: 0)).toInt().coerceAtLeast(0)
                    measurer.measure(
                        title,
                        titleStyle.copy(fontSize = letters, lineHeight = letters * 1.27f),
                        TextOverflow.Ellipsis,
                        maxLines = if (large) 5 else 6,
                        constraints = Constraints(maxWidth = width, maxHeight = height),
                    )
                }
                onDrawWithContent {
                    name?.let { drawText(it, topLeft = Offset(margin, margin)) }
                    writer?.let { drawText(it, topLeft = Offset(margin, size.height - margin - it.size.height)) }
                    drawContent()
                    // The fold next to the spine.
                    drawRect(Color.Black.copy(alpha = 0.10f), size = Size(size.width * 0.045f, size.height))
                }
            }
            // The title is always written next to the cover.
            .clearAndSetSemantics { },
    ) {
        if (picture != null) {
            AsyncImage(
                model = picture,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { failed = true },
            )
        }
    }
}
