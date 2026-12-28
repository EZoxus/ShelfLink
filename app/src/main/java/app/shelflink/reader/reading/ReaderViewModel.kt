package app.shelflink.reader.reading

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.books.OpenResult
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.Bookmark
import app.shelflink.reader.data.ReadingSettings
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(val book: Book, val publication: Publication) : ReaderState
    data class Failed(@StringRes val message: Int) : ReaderState
}

@OptIn(FlowPreview::class)
class ReaderViewModel(
    application: Application,
    savedState: SavedStateHandle,
) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val bookId: String = checkNotNull(savedState[ReaderActivity.EXTRA_BOOK_ID])
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    private val _location = MutableStateFlow<Locator?>(null)

    val state: StateFlow<ReaderState> = _state.asStateFlow()

    /** Where the reader is now. Null until the book is on screen. */
    val location: StateFlow<Locator?> = _location.asStateFlow()

    val settings = app.readingSettings.settings

    val bookmarks = app.books.books
        .map { books -> books?.find { it.id == bookId }?.bookmarks.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch { _state.value = open() }
        viewModelScope.launch {
            // Turning pages quickly shouldn't write to storage for every page.
            _location.debounce(500).collect { saveLocation() }
        }
    }

    private suspend fun open(): ReaderState {
        val book = app.books.get(bookId)
        val file = book?.let(app.books::bookFile)
        if (book == null || file?.exists() != true) return ReaderState.Failed(R.string.error_missing)

        return when (val result = app.opener.open(file, book.format)) {
            is OpenResult.Opened -> {
                app.scope.launch {
                    app.books.update(bookId) { it.copy(lastOpenedAt = System.currentTimeMillis()) }
                }
                ReaderState.Ready(book, result.publication)
            }
            OpenResult.Locked -> ReaderState.Failed(R.string.error_locked)
            OpenResult.Unreadable -> ReaderState.Failed(R.string.error_unreadable)
        }
    }

    /** Where to start: the current place if the screen was recreated, else the saved one. */
    fun startLocation(book: Book): Locator? = _location.value ?: book.locator?.toLocator()

    fun onLocationChanged(locator: Locator) {
        _location.value = locator
    }

    /** Runs in the app's scope, so it also finishes when the reader is being closed. */
    fun saveLocation() {
        val locator = _location.value ?: return
        app.scope.launch {
            app.books.update(bookId) {
                it.copy(
                    locator = locator.toJSON().toString(),
                    progress = locator.locations.totalProgression ?: it.progress,
                )
            }
        }
    }

    fun addBookmark() {
        val locator = _location.value ?: return
        val bookmark = Bookmark(
            locator = locator.toJSON().toString(),
            chapter = locator.title,
            progress = locator.locations.totalProgression,
            createdAt = System.currentTimeMillis(),
        )
        app.scope.launch {
            app.books.update(bookId) { book ->
                if (book.bookmarks.any { it.locator == bookmark.locator }) {
                    book
                } else {
                    book.copy(bookmarks = book.bookmarks + bookmark)
                }
            }
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        app.scope.launch {
            app.books.update(bookId) { it.copy(bookmarks = it.bookmarks - bookmark) }
        }
    }

    fun updateSettings(settings: ReadingSettings) =
        app.readingSettings.update { settings }

    override fun onCleared() {
        (_state.value as? ReaderState.Ready)?.publication?.close()
    }
}

fun String.toLocator(): Locator? = Locator.fromJSON(JSONObject(this))
