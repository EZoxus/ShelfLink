package app.shelflink.reader.shelf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.ui.ShelfLinkTheme

class MainActivity : AppCompatActivity() {

    private val model: ShelfViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // When Android restores the screen, the file was already handled the first time.
        if (savedInstanceState == null) importFrom(intent)

        setContent {
            ShelfLinkTheme {
                val state by model.state.collectAsStateWithLifecycle()
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments(),
                    model::import,
                )
                ShelfScreen(
                    state = state,
                    coverFile = model::coverFile,
                    // Some file managers don't know the EPUB type, so contents are checked later.
                    onAdd = { picker.launch(arrayOf("*/*")) },
                    onOpen = { startActivity(ReaderActivity.intent(this, it.id)) },
                    onRemove = model::remove,
                    onNoticeShown = model::noticeShown,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        importFrom(intent)
    }

    private fun importFrom(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        // Another app must not be able to point us at our own private files.
        if (uri?.scheme == "content") model.import(listOf(uri))
    }
}
