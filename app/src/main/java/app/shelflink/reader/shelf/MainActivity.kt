package app.shelflink.reader.shelf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.browse.BrowseActivity
import app.shelflink.reader.browse.LibrariesScreen
import app.shelflink.reader.browse.LibrariesViewModel
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.ui.ShelfLinkTheme

class MainActivity : AppCompatActivity() {

    private val model: ShelfViewModel by viewModels()
    private val librariesModel: LibrariesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // When Android restores the screen, the file was already handled the first time.
        if (savedInstanceState == null) importFrom(intent)

        setContent {
            ShelfLinkTheme {
                var tab by rememberSaveable { mutableStateOf(Tab.SHELF) }
                val tabs = @Composable { TabBar(tab, onSelect = { tab = it }) }
                val state by model.state.collectAsStateWithLifecycle()
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments(),
                    model::import,
                )
                BackHandler(enabled = tab != Tab.SHELF) { tab = Tab.SHELF }
                when (tab) {
                    Tab.LIBRARIES -> LibrariesScreen(
                        model = librariesModel,
                        onOpen = { startActivity(BrowseActivity.intent(this, it)) },
                        bottomBar = tabs,
                    )
                    Tab.SHELF -> ShelfScreen(
                        state = state,
                        coverFile = model::coverFile,
                        // Some file managers don't know the EPUB type, so contents are checked later.
                        onAdd = { picker.launch(arrayOf("*/*")) },
                        onOpen = { startActivity(ReaderActivity.intent(this, it.id)) },
                        onRemove = model::remove,
                        onNoticeShown = model::noticeShown,
                        bottomBar = tabs,
                    )
                }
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

private enum class Tab(val label: Int, val icon: Int) {
    SHELF(R.string.shelf, R.drawable.ic_shelf),
    LIBRARIES(R.string.libraries, R.drawable.ic_globe),
}

@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar {
        for (tab in Tab.entries) {
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
