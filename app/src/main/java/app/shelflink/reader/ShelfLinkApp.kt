package app.shelflink.reader

import android.app.Application
import android.util.Log
import app.shelflink.reader.books.BookImporter
import app.shelflink.reader.books.BookOpener
import app.shelflink.reader.catalog.CatalogRepository
import app.shelflink.reader.catalog.LibraryStore
import app.shelflink.reader.catalog.UrlConnectionHttp
import app.shelflink.reader.data.BookStore
import app.shelflink.reader.data.ReadingSettingsStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class ShelfLinkApp : Application() {

    /**
     * For work that must finish even if the screen that started it closes.
     *
     * A failed save, such as when storage is full, is logged and doesn't crash the app.
     */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            Log.e("ShelfLink", "Background work failed", error)
        }
    )

    val books by lazy { BookStore(File(filesDir, "library")) }
    val opener by lazy { BookOpener(this) }
    val importer by lazy { BookImporter(this, books, opener) }
    val libraries by lazy { LibraryStore(File(filesDir, "libraries.json")) }
    val catalogs by lazy { CatalogRepository(UrlConnectionHttp()) }
    val settings by lazy { ReadingSettingsStore(this) }
}
