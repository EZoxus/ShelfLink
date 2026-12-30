package app.shelflink.reader.browse

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.catalog.CatalogBook
import app.shelflink.reader.catalog.CatalogPage
import app.shelflink.reader.catalog.Download
import app.shelflink.reader.catalog.DownloadRequest
import app.shelflink.reader.catalog.Folder
import app.shelflink.reader.catalog.PageResult
import app.shelflink.reader.catalog.PageState
import app.shelflink.reader.catalog.Search
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A screen that was opened while browsing. Going back closes the last one. */
data class Stop(val id: Int, val title: String, val url: String?, val content: Content)

sealed interface Content {
    /** [preview] is what's already known about a book, if a book is being opened. */
    data class Loading(val preview: CatalogBook? = null) : Content
    data class Failed(@StringRes val title: Int, @StringRes val message: Int) : Content
    data class SignIn(val url: String, val wasRefused: Boolean) : Content
    data class Page(
        val page: CatalogPage,
        val state: PageState = PageState.CURRENT,
        val more: More = More.IDLE,
        /** True once later pages of the list have been added to it. */
        val extended: Boolean = false,
    ) : Content
    data class Book(val book: CatalogBook, val details: Details = Details.COMPLETE) : Content
}

/** Whether the book's own pages, which can have more downloads, have been loaded. */
enum class Details { COMPLETE, LOADING, FAILED }

enum class More { IDLE, LOADING, FAILED }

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
    val downloads = app.downloads.items

    init {
        val title: String = checkNotNull(savedState[BrowseActivity.EXTRA_TITLE])
        val url: String = checkNotNull(savedState[BrowseActivity.EXTRA_URL])
        val words: String? = savedState[BrowseActivity.EXTRA_WORDS]
        openPage(title, url)
        app.scope.launch { app.warmCovers() }
        if (words != null) viewModelScope.launch {
            // Opened from a search of all libraries, so go straight on to the results.
            val home = app.catalogs.page(url) as? PageResult.Success
            home?.page?.search?.let {
                _search.value = it
                searchFor(words)
            }
        }
    }

    fun open(folder: Folder) = openPage(
        folder.title,
        folder.url,
        // A link with a picture is a book, so show what the list said about it straight away.
        preview = folder.thumbnail?.let {
            CatalogBook(folder.title, listOfNotNull(folder.subtitle), cover = it)
        },
    )

    fun open(book: CatalogBook) = showBook(push(book.title, null, Content.Loading(book)), book)

    fun searchFor(words: String) {
        val search = _search.value ?: return
        if (words.isBlank()) return
        val id = push(words.trim(), null, Content.Loading())
        run(id) {
            val url = app.catalogs.searchUrl(search, words)
            if (url == null) {
                setContent(id, Content.Failed(R.string.problem_title, R.string.page_unreachable))
            } else {
                _stops.update { stops -> stops.map { if (it.id == id) it.copy(url = url) else it } }
                show(id, url, refresh = false)
            }
        }
    }

    /** Closes the last screen. Returns false if it was the only one. */
    fun back(): Boolean {
        val last = _stops.value.last()
        if (_stops.value.size == 1) return false
        jobs.remove(last.id)?.cancel()
        _stops.update { it - last }
        return true
    }

    fun refresh(stop: Stop) {
        val url = stop.url ?: return
        if (stop.content !is Content.Page) setContent(stop.id, Content.Loading())
        run(stop.id) { show(stop.id, url, refresh = true) }
    }

    fun signIn(stop: Stop, name: String, password: String) {
        val url = (stop.content as? Content.SignIn)?.url ?: return
        app.signIns.save(url, name, password)
        setContent(stop.id, Content.Loading())
        run(stop.id) { show(stop.id, url, refresh = true, signedIn = true) }
    }

    fun loadMore(stop: Stop) {
        val content = stop.content as? Content.Page ?: return
        val next = content.page.next ?: return
        // While the list itself is being replaced, there is nothing to add to yet.
        if (content.more == More.LOADING || content.state == PageState.REFRESHING) return
        setContent(stop.id, content.copy(more = More.LOADING))
        run(stop.id) {
            val result = app.catalogs.page(next)
            val updated = if (result is PageResult.Success) {
                // Some libraries always link to a next page, even after the last one.
                val following = result.page.next.takeIf { result.page.sections.isNotEmpty() && it != next }
                content.copy(
                    page = content.page.copy(sections = content.page.sections + result.page.sections, next = following),
                    more = More.IDLE,
                    extended = true,
                )
            } else {
                content.copy(more = More.FAILED)
            }
            setContent(stop.id, updated)
        }
    }

    fun retryDetails(stop: Stop) {
        (stop.content as? Content.Book)?.let { showBook(stop.id, it.book) }
    }

    fun download(book: CatalogBook, download: Download) =
        app.downloads.start(DownloadRequest(download.url), book.title, source = book.webPage)

    fun cancelDownload(download: Download) = app.downloads.cancel(download.url)

    private fun openPage(title: String, url: String, preview: CatalogBook? = null) {
        val id = push(title, url, Content.Loading(preview))
        android.util.Log.i("ShelfLinkTime", "open $title")
        run(id) { show(id, url, refresh = false) }
    }

    private suspend fun show(id: Int, url: String, refresh: Boolean, signedIn: Boolean = false) {
        app.catalogs.pages(url, refresh).collect { result ->
            val content = when (result) {
                is PageResult.Success -> {
                    result.page.search?.let { _search.value = it }
                    val book = result.page.singleBook
                    if (book != null) {
                        showBook(id, book)
                        return@collect
                    }
                    val shown = _stops.value.find { it.id == id }?.content as? Content.Page
                    // Someone who has scrolled on keeps their list. The new copy is used next time.
                    if (shown?.extended == true && !refresh) {
                        shown.copy(state = result.state)
                    } else {
                        Content.Page(result.page, result.state)
                    }
                }
                PageResult.NeedsSignIn -> Content.SignIn(url, wasRefused = signedIn)
                PageResult.NotACatalog -> Content.Failed(R.string.problem_title, R.string.page_not_catalog)
                PageResult.Unreachable -> Content.Failed(R.string.offline_title, R.string.page_unreachable)
            }
            setContent(id, content)
        }
    }

    private fun showBook(id: Int, book: CatalogBook) {
        val incomplete = book.downloads.isEmpty() && book.details.isNotEmpty()
        setContent(id, Content.Book(book, if (incomplete) Details.LOADING else Details.COMPLETE))
        if (incomplete) run(id) {
            var latest: CatalogBook? = null
            app.catalogs.details(book).collect {
                latest = it
                setContent(id, Content.Book(it, Details.LOADING))
            }
            setContent(id, Content.Book(latest ?: book, if (latest == null) Details.FAILED else Details.COMPLETE))
        }
    }

    private fun push(title: String, url: String?, content: Content): Int {
        val id = nextId++
        _stops.update { it + Stop(id, title, url, content) }
        return id
    }

    /** Runs work for one screen. It stops when the screen is closed. */
    private fun run(id: Int, work: suspend () -> Unit) {
        jobs[id] = viewModelScope.launch { work() }
    }

    private fun setContent(id: Int, content: Content) {
        android.util.Log.i("ShelfLinkTime", "content ${content::class.simpleName}")
        _stops.update { stops -> stops.map { if (it.id == id) it.copy(content = content) else it } }
    }
}
