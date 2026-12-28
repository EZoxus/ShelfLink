package app.shelflink.reader.browse

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.shelflink.reader.ShelfLinkApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_WIDTH = 480

/** Holds up to 16 MB of covers, so that scrolling back doesn't download them again. */
private val covers = object : LruCache<String, Bitmap>(16 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
}

@Composable
fun CatalogCover(url: String?, modifier: Modifier) {
    val app = LocalContext.current.applicationContext as ShelfLinkApp
    // Starts over for another book, so a reused row never shows the wrong cover.
    val cover by key(url) {
        produceState<Bitmap?>(url?.let { covers.get(it) }) {
            if (value == null && url != null) {
                val data = app.catalogs.image(url) ?: return@produceState
                value = withContext(Dispatchers.Default) { decode(data) }?.also { covers.put(url, it) }
            }
        }
    }
    Box(
        modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
    ) {
        // The title is always written next to the cover, so it needs no description.
        cover?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Some libraries send very large pictures, so read them at a smaller size. */
private fun decode(data: ByteArray): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    options.inSampleSize = (options.outWidth / MAX_WIDTH).coerceAtLeast(1)
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(data, 0, data.size, options)
}
