package app.shelflink.reader.shelf

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.books.ImportResult
import app.shelflink.reader.data.Book
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** A short message for the user. [title] fills the message's placeholder, if it has one. */
data class Notice(
    @StringRes val message: Int,
    val title: String? = null,
    /** Tells apart two notices with the same text, so that both are shown. */
    val id: String = UUID.randomUUID().toString(),
)

data class ShelfState(
    /** Null while the shelf is loading. */
    val books: List<Book>? = null,
    val importing: Boolean = false,
    val notices: List<Notice> = emptyList(),
)

class ShelfViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val importsRunning = MutableStateFlow(0)
    private val notices = MutableStateFlow(emptyList<Notice>())

    val state = combine(app.books.books, importsRunning, notices) { books, running, notices ->
        ShelfState(
            books = books?.sortedByDescending { it.lastOpenedAt ?: it.addedAt },
            importing = running > 0,
            notices = notices,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShelfState())

    init {
        viewModelScope.launch { app.books.load() }
    }

    fun coverFile(book: Book) = app.books.coverFile(book)

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            importsRunning.update { it + 1 }
            try {
                for (uri in uris) {
                    val notice = app.importer.import(uri).toNotice()
                    notices.update { it + notice }
                }
            } finally {
                importsRunning.update { it - 1 }
            }
        }
    }

    fun remove(book: Book) {
        app.scope.launch { app.books.remove(book.id) }
    }

    fun noticeShown(notice: Notice) {
        notices.update { it - notice }
    }

    private fun ImportResult.toNotice() = when (this) {
        is ImportResult.Added -> Notice(R.string.book_added, book.title)
        is ImportResult.AlreadyAdded -> Notice(R.string.book_already_added, book.title)
        ImportResult.Locked -> Notice(R.string.error_locked)
        ImportResult.Unsupported -> Notice(R.string.error_unsupported)
        ImportResult.Unreadable -> Notice(R.string.error_unreadable)
        ImportResult.StorageProblem -> Notice(R.string.error_storage)
    }
}
