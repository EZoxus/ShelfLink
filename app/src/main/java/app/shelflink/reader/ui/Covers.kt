package app.shelflink.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

private val CLOTHS = listOf(
    Color(0xFF2F5D50), Color(0xFF34506B), Color(0xFF6A3E5C), Color(0xFF8C4A2F),
    Color(0xFF5B5A33), Color(0xFF7A2F39), Color(0xFF3F4A54), Color(0xFF4B4275),
)

/**
 * A book's cover. [picture] can be a file or a web address.
 *
 * Until the picture is there, and for books that have none, this draws a plain cloth cover with the
 * title on it, so a list of books is never a row of empty boxes.
 */
@Composable
fun BookCover(picture: Any?, title: String, author: String?, modifier: Modifier = Modifier) {
    var loaded by remember(picture) { mutableStateOf(false) }
    val cloth = remember(title) { CLOTHS[Math.floorMod(title.hashCode(), CLOTHS.size)] }

    BoxWithConstraints(
        modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .background(cloth)
            .drawWithContent {
                drawContent()
                // The fold next to the spine.
                drawRect(Color.Black.copy(alpha = 0.10f), size = Size(size.width * 0.045f, size.height))
            }
            // The title is always written next to the cover.
            .clearAndSetSemantics { },
    ) {
        if (!loaded) {
            val large = maxWidth > 90.dp
            // Small enough for the longest word, because words shouldn't be split. As part of a
            // picture, the letters don't follow the phone's text size.
            val longest = title.split(' ', '-').maxOf { it.length }.coerceAtLeast(1)
            val letters = minOf(if (large) 15.dp else 7.dp, maxWidth * 0.76f / (longest * 0.7f))
            val size = with(LocalDensity.current) { letters.toSp() }
            Column(
                Modifier.fillMaxSize().padding(maxWidth * 0.12f),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    title,
                    color = Color(0xFFF6EFDF),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = size,
                        lineHeight = size * 1.27f,
                    ),
                    maxLines = if (large) 5 else 6,
                    overflow = TextOverflow.Ellipsis,
                )
                if (large && author != null) {
                    Text(
                        author,
                        color = Color(0xCCF6EFDF),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = with(LocalDensity.current) { 11.dp.toSp() },
                            lineHeight = with(LocalDensity.current) { 14.dp.toSp() },
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (picture != null) {
            AsyncImage(
                model = picture,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
            )
        }
    }
}
