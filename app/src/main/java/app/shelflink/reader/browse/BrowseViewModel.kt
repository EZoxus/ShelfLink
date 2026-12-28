package app.shelflink.reader.browse

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.books.ImportResult
import app.shelflink.reader.catalog.CatalogBook
import app.shelflink.reader.catalog.CatalogPage
import app.shelflink.reader.catalog.Download
import app.shelflink.reader.catalog.Folder
import app.shelflink.reader.catalog.PageResult
import app.shelflink.reader.catalog.Search
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** A screen that was opened while browsing. Going back closes the last one. */
data class Stop(val id: Int, val title: String, val content: Content)

sealed interface Content {
    data object Loading : Content
    data class Failed(@StringRes val message: Int, val retry: () -> Unit) : Content
    data class Page(val page: CatalogPage, val more: More = More.IDLE) : Content
    data class Book(
        val book: CatalogBook,
        val details: Details = Details.COMPLETE,
        val download: DownloadState = DownloadState.Idle,
    ) : Content
}

/** Whether the book's own pages, which can have more downloads, have been loaded. */
enum class Details { COMPLETE, LOADING, FAILED }

enum class More { IDLE, LOADING, FAILED }

sealed interface DownloadState {
    data object Idle : DownloadState

    /** [progress] is from 0 to 1, or null if the size isn't known. */
    data class Running(val progress: Float?) : DownloadState
    data class Done(val bookId: String) : DownloadState
    data class Failed(@StringRes val message: Int) : DownloadState
}

class BrowseViewModel(
    application: Application,
    savedState: SavedStateHandle,
) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val _stops = MutableStateFlow(emptyList<Stop>())
    private val _search = MutableStateFlow<Search?>(null)
    private val jobs = mutableMapOf<Int, Job>()
    private var nextId = 0

    val stops: StateFlow<List<Stop>> = _stops.asStateFlow()

    /** How to search this library. Null until a page says so, or if it has no search. */
    val search: StateFlow<Search?> = _search.asStateFlow()

    init {
        val title: String = checkNotNull(savedState[BrowseActivity.EXTRA_TITLE])
        val url: String = checkNotNull(savedState[BrowseActivity.EXTRA_URL])
        open(title) { app.catalogs.page(url) }
    }

    fun open(folder: Folder) = open(folder.title) { app.catalogs.page(folder.url) }

    fun searchFor(words: String) {
        val search = _search.value ?: return
        if (words.isNotBlank()) open(words.trim()) { app.catalogs.search(search, words) }
    }

    fun open(book: CatalogBook) = showBook(push(book.title), book)

    fun retryDetails(stop: Stop) {
        (stop.content as? Content.Book)?.let { showBook(stop.id, it.book) }
    }

    /** Closes the last screen. Returns false if it was the only one. */
    fun back(): Boolean {
        val last = _stops.value.last()
        if (_stops.value.size == 1) return false
        jobs.remove(last.id)?.cancel()
        _stops.update { it - last }
        return true
    }

    fun loadMore(stop: Stop) {
        val content = stop.content as? Content.Page ?: return
        val next = content.page.next ?: return
        if (content.more == More.LOADING) return
        setContent(stop.id, content.copy(more = More.LOADING))
        run(stop.id) {
            val result = app.catalogs.page(next)
            val updated = if (result is PageResult.Success) {
                val added = content.page.sections + result.page.sections
                // Some libraries always link to a next page, even after the last one.
                val following = result.page.next.takeIf { result.page.sections.isNotEmpty() && it != next }
                Content.Page(content.page.copy(sections = added, next = following))
            } else {
                content.copy(more = More.FAILED)
            }
            setContent(stop.id, updated)
        }
    }

    fun download(stop: Stop, download: Download) {
        val book = (stop.content as? Content.Book)?.book ?: return
        run(stop.id) {
            setDownload(stop.id, DownloadState.Running(null))
            setDownload(stop.id, fetch(book, download) { setDownload(stop.id, DownloadState.Running(it)) })
        }
    }

    private suspend fun fetch(book: CatalogBook, download: Download, onProgress: (Float?) -> Unit): DownloadState {
        var temp: File? = null
        return try {
            temp = File.createTempFile("download", null, app.cacheDir)
            app.catalogs.download(download, temp, onProgress)
            when (val result = app.importer.import(temp, book.title)) {
                is ImportResult.Added -> DownloadState.Done(result.book.id)
                is ImportResult.AlreadyAdded -> DownloadState.Done(result.book.id)
                ImportResult.Locked -> DownloadState.Failed(R.string.error_locked)
                ImportResult.Unsupported -> DownloadState.Failed(R.string.download_not_a_book)
                ImportResult.Unreadable -> DownloadState.Failed(R.string.error_unreadable)
                ImportResult.StorageProblem -> DownloadState.Failed(R.string.error_storage)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            DownloadState.Failed(R.string.download_failed)
        } finally {
            temp?.delete()
        }
    }

    private fun open(title: String, fetch: suspend () -> PageResult) = load(push(title), fetch)

    private fun load(id: Int, fetch: suspend () -> PageResult) {
        setContent(id, Content.Loading)
        run(id) {
            val message = when (val result = fetch()) {
                is PageResult.Success -> {
                    result.page.search?.let { _search.value = it }
                    val book = result.page.singleBook
                    if (book != null) showBook(id, book) else setContent(id, Content.Page(result.page))
                    return@run
                }
                PageResult.NeedsSignIn -> R.string.page_sign_in
                PageResult.NotACatalog -> R.string.page_not_catalog
                PageResult.Unreachable -> R.string.page_unreachable
            }
            setContent(id, Content.Failed(message) { load(id, fetch) })
        }
    }

    private fun showBook(id: Int, book: CatalogBook) {
        val incomplete = book.downloads.isEmpty() && book.details.isNotEmpty()
        setContent(id, Content.Book(book, if (incomplete) Details.LOADING else Details.COMPLETE))
        if (incomplete) run(id) {
            val complete = app.catalogs.details(book)
            setContent(id, complete?.let { Content.Book(it) } ?: Content.Book(book, Details.FAILED))
        }
    }

    private fun push(title: String): Int {
        val id = nextId++
        _stops.update { it + Stop(id, title, Content.Loading) }
        return id
    }

    /** Runs work for one screen. It stops when the screen is closed. */
    private fun run(id: Int, work: suspend () -> Unit) {
        jobs[id] = viewModelScope.launch { work() }
    }

    private fun setContent(id: Int, content: Content) = _stops.update { stops ->
        stops.map { if (it.id == id) it.copy(content = content) else it }
    }

    private fun setDownload(id: Int, state: DownloadState) = _stops.update { stops ->
        stops.map {
            val content = it.content
            if (it.id == id && content is Content.Book) it.copy(content = content.copy(download = state)) else it
        }
    }
}
