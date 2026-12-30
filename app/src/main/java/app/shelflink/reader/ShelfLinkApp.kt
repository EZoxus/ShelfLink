package app.shelflink.reader

import android.app.Application
import android.util.Log
import app.shelflink.reader.books.BookImporter
import app.shelflink.reader.books.BookOpener
import app.shelflink.reader.books.Downloads
import app.shelflink.reader.catalog.CatalogRepository
import app.shelflink.reader.catalog.LibraryStore
import app.shelflink.reader.catalog.OkHttp
import app.shelflink.reader.catalog.PageCache
import app.shelflink.reader.catalog.SignIns
import app.shelflink.reader.catalog.createHttpClient
import app.shelflink.reader.data.AutoBackup
import app.shelflink.reader.data.Backup
import app.shelflink.reader.data.BookStore
import app.shelflink.reader.data.CollectionStore
import app.shelflink.reader.data.NoteStore
import app.shelflink.reader.data.ReadingLogStore
import app.shelflink.reader.data.appSettingsStore
import app.shelflink.reader.data.readingSettingsStore
import app.shelflink.reader.speech.PhoneSpeechEngine
import app.shelflink.reader.speech.Sentence
import app.shelflink.reader.speech.SpeechPlayer
import app.shelflink.reader.speech.SpeechService
import app.shelflink.reader.words.Dictionary
import app.shelflink.reader.words.Translator
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.withContext

class ShelfLinkApp : Application(), SingletonImageLoader.Factory {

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

    val settings by lazy { appSettingsStore(this) }
    val readingSettings by lazy { readingSettingsStore(this) }

    val books by lazy { BookStore(File(filesDir, "library")) }
    val notes by lazy { NoteStore(File(filesDir, "notes")) }
    val collections by lazy { CollectionStore(File(filesDir, "collections.json")) }
    val readingLog by lazy { ReadingLogStore(File(filesDir, "reading-log.json")) }
    val opener by lazy { BookOpener(this) }
    val importer by lazy { BookImporter(this, books, opener) }
    val backup by lazy { Backup(books, notes, collections, readingLog, libraries, cacheDir) }

    val autoBackup by lazy { AutoBackup(contentResolver, backup, books, settings) }

    private val speechEngine by lazy { PhoneSpeechEngine(this) }

    /** Reads books aloud. It's here because it goes on when the reader closes. */
    val speech by lazy {
        SpeechPlayer(
            scope,
            speechEngine,
            readingSettings.settings.map { it.speech }.stateIn(scope, SharingStarted.Eagerly, readingSettings.settings.value.speech),
            onStarted = { SpeechService.start(this) },
            onProgress = { bookId, sentence, seconds -> saveListening(bookId, sentence, seconds) },
            onFinished = { bookId ->
                scope.launch {
                    books.update(bookId) { it.copy(progress = 1.0, finishedAt = it.finishedAt ?: System.currentTimeMillis()) }
                }
            },
        )
    }

    fun voicesFor(language: String?) = speechEngine.voicesFor(language)

    private fun saveListening(bookId: String, sentence: Sentence, seconds: Int) {
        scope.launch {
            readingLog.add(bookId, seconds)
            val place = sentence.place ?: return@launch
            books.update(bookId) { it.copy(locator = place.toJSON().toString(), progress = place.locations.totalProgression ?: it.progress) }
        }
    }

    val signIns by lazy { SignIns(this) }
    private val httpClient by lazy { createHttpClient(signIns::header) }
    private val http by lazy { OkHttp(httpClient) }
    val libraries by lazy { LibraryStore(File(filesDir, "libraries.json")) }
    val catalogs by lazy { CatalogRepository(http, scope, PageCache(File(cacheDir, "pages"))) }
    val downloads by lazy { Downloads(scope, http, File(cacheDir, "downloads"), importer::import) }

    val dictionary by lazy { Dictionary(http) }
    val translator by lazy { Translator(http) }

    /** Covers use the same connections as pages, and are kept on the phone once loaded. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { httpClient })) }
            .diskCache {
                DiskCache.Builder().directory(File(cacheDir, "covers")).maxSizeBytes(100L * 1024 * 1024).build()
            }
            .crossfade(120)
            .build()

    /** Opens the store of covers ahead of time, so the first list of books doesn't have to wait for it. */
    suspend fun warmCovers() = withContext(Dispatchers.IO) {
        SingletonImageLoader.get(this@ShelfLinkApp).diskCache?.openSnapshot("none")?.close()
    }

    /** Removes a book with everything that belongs to it. Its reading time stays in the statistics. */
    suspend fun removeBook(id: String) {
        if (speech.state.value?.book?.id == id) speech.stop()
        books.remove(id)
        notes.removeBook(id)
        collections.removeBook(id)
        File(cacheDir, "pdf-text/$id").deleteRecursively()
    }
}
