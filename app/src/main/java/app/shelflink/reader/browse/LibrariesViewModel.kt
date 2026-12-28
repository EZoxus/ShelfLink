package app.shelflink.reader.browse

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.catalog.CatalogItem
import app.shelflink.reader.catalog.FindResult
import app.shelflink.reader.catalog.Library
import app.shelflink.reader.catalog.LibraryKind
import app.shelflink.reader.catalog.PageResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The "Add library" dialog. */
data class AddLibraryState(
    val searching: Boolean = false,
    @StringRes val problem: Int? = null,
)

/** What one library found, in a search of all of them. */
data class LibraryResults(
    val library: Library,
    /** Null while the library is still searching. */
    val items: List<CatalogItem>? = null,
    val failed: Boolean = false,
)

data class AllResults(val words: String, val libraries: List<LibraryResults>)

class LibrariesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val _adding = MutableStateFlow<AddLibraryState?>(null)
    private val _opened = MutableStateFlow<Library?>(null)
    private val _results = MutableStateFlow<AllResults?>(null)
    private var finding: Job? = null
    private var searching: Job? = null
    private var prepared = false

    val libraries = app.libraries.libraries

    /** Null while the dialog is closed. */
    val adding: StateFlow<AddLibraryState?> = _adding.asStateFlow()

    /** A library that was just added, and should open now. */
    val opened: StateFlow<Library?> = _opened.asStateFlow()

    /** Null when nothing is being searched for. */
    val results: StateFlow<AllResults?> = _results.asStateFlow()

    init {
        viewModelScope.launch { app.libraries.load() }
    }

    /** Loads the first page of each library ahead of time, so that they open at once. */
    fun prepare() {
        if (prepared) return
        prepared = true
        viewModelScope.launch {
            app.catalogs.prepare(app.libraries.load().filter { it.kind == LibraryKind.CATALOG }.map { it.url })
        }
    }

    fun startAdding() {
        _adding.value = AddLibraryState()
    }

    fun stopAdding() {
        finding?.cancel()
        _adding.value = null
    }

    fun add(address: String) {
        finding?.cancel()
        _adding.value = AddLibraryState(searching = true)
        finding = viewModelScope.launch {
            when (val result = app.catalogs.find(address)) {
                is FindResult.Found -> finishAdding(result.library)
                is FindResult.Website -> finishAdding(result.library)
                is FindResult.NeedsSignIn -> finishAdding(result.library)
                FindResult.InvalidAddress -> _adding.value = AddLibraryState(problem = R.string.find_invalid)
                FindResult.Unreachable -> _adding.value = AddLibraryState(problem = R.string.find_unreachable)
            }
        }
    }

    fun addSuggestion(library: Library) {
        app.scope.launch { app.libraries.add(library) }
    }

    private suspend fun finishAdding(library: Library) {
        app.libraries.add(library)
        _adding.value = null
        _opened.value = library
    }

    fun openedShown() {
        _opened.value = null
    }

    fun remove(library: Library) {
        app.scope.launch {
            app.libraries.remove(library)
            app.signIns.remove(library.url)
        }
    }

    fun restore(library: Library, position: Int) {
        app.scope.launch { app.libraries.restore(library, position) }
    }

    fun rename(library: Library, title: String) {
        app.scope.launch { app.libraries.rename(library, title) }
    }

    fun move(library: Library, by: Int) {
        app.scope.launch { app.libraries.move(library, by) }
    }

    fun isSignedIn(library: Library) = app.signIns.has(library.url)

    fun signOut(library: Library) {
        app.signIns.remove(library.url)
        app.scope.launch { app.catalogs.forgetPages() }
    }

    /** Searches every library that has a search, and shows each one's results as they arrive. */
    fun search(words: String) {
        searching?.cancel()
        if (words.isBlank()) {
            _results.value = null
            return
        }
        val asked = libraries.value.orEmpty().filter { it.kind == LibraryKind.CATALOG }
        _results.value = AllResults(words.trim(), asked.map { LibraryResults(it) })
        searching = viewModelScope.launch {
            for (library in asked) launch {
                val found = searchOne(library, words)
                _results.update { results ->
                    results?.copy(libraries = results.libraries.map { if (it.library == library) found else it })
                }
            }
        }
    }

    private suspend fun searchOne(library: Library, words: String): LibraryResults {
        val home = app.catalogs.page(library.url) as? PageResult.Success
            ?: return LibraryResults(library, emptyList(), failed = true)
        val url = home.page.search?.let { app.catalogs.searchUrl(it, words) }
            // Leave out libraries that can't be searched.
            ?: return LibraryResults(library, emptyList())
        // The saved copy of a search is good enough to show, so take whichever comes first.
        val result = app.catalogs.pages(url).first()
        if (result !is PageResult.Success) return LibraryResults(library, emptyList(), failed = true)
        val items = result.page.sections.flatMap { it.items }.filter { it.title != "No records found." }
        return LibraryResults(library, items)
    }
}
