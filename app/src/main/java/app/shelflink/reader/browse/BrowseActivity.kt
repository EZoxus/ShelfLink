package app.shelflink.reader.browse

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.catalog.Library
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.ui.ShelfLinkTheme
import app.shelflink.reader.web.WebActivity
import kotlinx.coroutines.launch

/** Browses one online library that has a catalog. */
class BrowseActivity : AppCompatActivity() {

    private val model: BrowseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val website = intent.getStringExtra(EXTRA_WEBSITE)
        setContent {
            ShelfLinkTheme {
                BrowseScreen(
                    model = model,
                    onClose = ::finish,
                    onRead = { startActivity(ReaderActivity.intent(this, it)) },
                    onOpenWebPage = { url, title -> startActivity(WebActivity.intent(this, url, title)) },
                    website = website,
                    onUseWebsite = ::useWebsite,
                )
            }
        }
    }

    private fun useWebsite() {
        val website = intent.getStringExtra(EXTRA_WEBSITE) ?: return
        val url = intent.getStringExtra(EXTRA_URL) ?: return
        val app = application as ShelfLinkApp
        app.scope.launch { app.libraries.useWebsite(url) }
        startActivity(WebActivity.intent(this, website, intent.getStringExtra(EXTRA_TITLE).orEmpty()))
        finish()
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_URL = "url"
        const val EXTRA_WORDS = "words"
        private const val EXTRA_WEBSITE = "website"

        /** [words] opens the results of a search in the library. */
        fun intent(context: Context, library: Library, words: String? = null) =
            Intent(context, BrowseActivity::class.java)
                .putExtra(EXTRA_TITLE, library.title)
                .putExtra(EXTRA_URL, library.url)
                .putExtra(EXTRA_WORDS, words)
                .putExtra(EXTRA_WEBSITE, library.website)
    }
}
