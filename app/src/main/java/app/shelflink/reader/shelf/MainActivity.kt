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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.browse.BrowseActivity
import app.shelflink.reader.browse.LibrariesScreen
import app.shelflink.reader.browse.LibrariesViewModel
import app.shelflink.reader.catalog.LibraryKind
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.notesAsMarkdown
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.settings.SettingsActivity
import app.shelflink.reader.ui.ShelfLinkTheme
import app.shelflink.reader.ui.shareFile
import app.shelflink.reader.ui.shareText
import app.shelflink.reader.web.WebActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val app get() = application as ShelfLinkApp
    private val model: ShelfViewModel by viewModels()
    private val librariesModel: LibrariesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // When Android restores the screen, the file was already handled the first time.
        if (savedInstanceState == null) {
            importFrom(intent)
            app.scope.launch {
                // Later, so that opening the app is as fast as ever.
                delay(8_000)
                app.autoBackup.saveIfDue()
            }
        }

        setContent {
            ShelfLinkTheme {
                var tab by rememberSaveable { mutableStateOf(Tab.SHELF) }
                val tabs = @Composable { TabBar(tab, onSelect = { tab = it }) }
                val screens = rememberSaveableStateHolder()
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments(),
                    model::import,
                )
                BackHandler(enabled = tab != Tab.SHELF) { tab = Tab.SHELF }
                screens.SaveableStateProvider(tab) {
                    when (tab) {
                        Tab.LIBRARIES -> LibrariesScreen(
                            model = librariesModel,
                            onOpen = { library, words ->
                                startActivity(
                                    when (library.kind) {
                                        LibraryKind.CATALOG -> BrowseActivity.intent(this, library, words)
                                        LibraryKind.WEBSITE -> WebActivity.intent(this, library.url, library.title)
                                    }
                                )
                            },
                            onOpenWebsite = { url, title -> startActivity(WebActivity.intent(this, url, title)) },
                            bottomBar = tabs,
                        )
                        Tab.SHELF -> ShelfScreen(
                            model = model,
                            // Some file managers don't know the EPUB type, so contents are checked later.
                            onAdd = { picker.launch(arrayOf("*/*")) },
                            onOpen = { startActivity(ReaderActivity.intent(this, it.id)) },
                            onFindBooks = { tab = Tab.LIBRARIES },
                            onOpenSettings = { startActivity(SettingsActivity.intent(this)) },
                            actions = bookActions,
                            bottomBar = tabs,
                        )
                        Tab.STATS -> StatsScreen(model, tabs)
                    }
                }
            }
        }
    }

    private val bookActions = object : BookActions {
        override fun shareBook(book: Book) {
            lifecycleScope.launch { shareFile(app.books.bookFile(book), "${book.title}.${book.format.extension}", book.format.mediaType) }
        }

        override fun shareNotes(book: Book) {
            lifecycleScope.launch { shareText(notesAsMarkdown(book, app.notes.notes(book.id).value), book.title) }
        }

        override fun openSource(book: Book) {
            book.source?.let { startActivity(WebActivity.intent(this@MainActivity, it, book.title)) }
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
        if (uri?.scheme == "content" && uri.authority?.startsWith(packageName) != true) model.import(listOf(uri))
    }
}

private enum class Tab(val label: Int, val icon: ImageVector) {
    SHELF(R.string.shelf, Icons.AutoMirrored.Filled.LibraryBooks),
    LIBRARIES(R.string.libraries, Icons.Filled.Public),
    STATS(R.string.reading_tab, Icons.Filled.BarChart),
}

@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar {
        for (tab in Tab.entries) {
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
