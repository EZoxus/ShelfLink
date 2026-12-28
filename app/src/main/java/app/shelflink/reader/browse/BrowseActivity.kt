package app.shelflink.reader.browse

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import app.shelflink.reader.catalog.Library
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.ui.ShelfLinkTheme

/** Browses one online library. */
class BrowseActivity : AppCompatActivity() {

    private val model: BrowseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShelfLinkTheme {
                BrowseScreen(
                    model = model,
                    onClose = ::finish,
                    onRead = { startActivity(ReaderActivity.intent(this, it)) },
                    onOpenWebPage = ::openWebPage,
                )
            }
        }
    }

    private fun openWebPage(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            // No browser is installed, so there is nowhere to open the page.
        }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_URL = "url"

        fun intent(context: Context, library: Library) =
            Intent(context, BrowseActivity::class.java)
                .putExtra(EXTRA_TITLE, library.title)
                .putExtra(EXTRA_URL, library.url)
    }
}
