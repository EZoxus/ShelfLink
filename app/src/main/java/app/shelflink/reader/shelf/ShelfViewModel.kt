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
import app.shelflink.reader.data.BookCollection
import app.shelflink.reader.data.ShelfSettings
import app.shelflink.reader.data.ShelfSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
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

/** Which books to show. */
sealed interface ShelfFilter {
    data object All : ShelfFilter
    data object Reading : ShelfFilter
    data object Unread : ShelfFilter
    data object Finished : ShelfFilter
    data object Favourites : ShelfFilter
    data class InCollection(val id: String) : ShelfFilter
    data class InSeries(val name: String) : ShelfFilter
}

/** One place on the shelf: a book, or the books of a series in their order. */
data class ShelfItem(val books: List<Book>) {
    val isStack get() = books.size > 1

    /** The book to show on top: the first one of a series that isn't finished yet. */
    val book get() = books.firstOrNull { !it.isFinished } ?: books.first()
}

data class ShelfState(
    /** Null while the shelf is loading. */
    val items: List<ShelfItem>? = null,
    /** True if there are no books at all, and not only none that match. */
    val isEmpty: Boolean = false,
    val collections: List<BookCollection> = emptyList(),
    val filter: ShelfFilter = ShelfFilter.All,
    val words: String = "",
    val settings: ShelfSettings = ShelfSettings(),
    /** The book to go on with, shown at the top. */
    val current: Book? = null,
    val importing: Boolean = false,
    val notices: List<Notice> = emptyList(),
)

private data class Choices(val filter: ShelfFilter = ShelfFilter.All, val words: String = "")

fun arrangeShelf(
    books: List<Book>,
    collections: List<BookCollection>,
    filter: ShelfFilter,
    words: String,
    settings: ShelfSettings,
): List<Book> {
    val collection = (filter as? ShelfFilter.InCollection)?.let { wanted -> collections.find { it.id == wanted.id } }
    val wanted = words.trim().lowercase()
    val shown = books.filter { book ->
        val matches = when (filter) {
            ShelfFilter.All -> true
            ShelfFilter.Reading -> book.isStarted
            ShelfFilter.Unread -> !book.isStarted && !book.isFinished
            ShelfFilter.Finished -> book.isFinished
            ShelfFilter.Favourites -> book.isFavourite
            is ShelfFilter.InCollection -> collection != null && book.id in collection.books
            is ShelfFilter.InSeries -> book.series.isSeries(filter.name)
        }
        matches && (wanted.isEmpty() || wanted in book.title.lowercase() || wanted in book.author.orEmpty().lowercase() ||
            wanted in book.series.orEmpty().lowercase())
    }
    // A series is always in its own order, however the shelf is sorted.
    if (filter is ShelfFilter.InSeries) return shown.sortedWith(SERIES_ORDER)
    val sorted = when (settings.sort) {
        ShelfSort.RECENT -> shown.sortedByDescending { it.lastOpenedAt ?: it.addedAt }
        ShelfSort.ADDED -> shown.sortedByDescending { it.addedAt }
        ShelfSort.TITLE -> shown.sortedBy { it.title.sortKey() }
        // By family name, as on a real shelf. Books without an author come last.
        ShelfSort.AUTHOR -> shown.sortedWith(
            compareBy({ it.author == null }, { it.author?.substringBefore(',')?.trim()?.substringAfterLast(' ')?.lowercase() }, { it.title.sortKey() })
        )
        ShelfSort.PROGRESS -> shown.sortedByDescending { if (it.isFinished) 1.0 else it.progress ?: 0.0 }
    }
    return if (settings.reversed) sorted.reversed() else sorted
}

private val SERIES_ORDER = compareBy<Book>({ it.seriesNumber ?: Double.MAX_VALUE }, { it.title.sortKey() })

private fun String?.isSeries(name: String) = this != null && trim().equals(name.trim(), ignoreCase = true)

/** Puts the books of a series together, where the first one of them was. */
fun stackSeries(books: List<Book>): List<ShelfItem> {
    val series = books.filter { !it.series.isNullOrBlank() }.groupBy { it.series.orEmpty().trim().lowercase() }.filterValues { it.size > 1 }
    val placed = mutableSetOf<String>()
    return books.mapNotNull { book ->
        val name = book.series.orEmpty().trim().lowercase()
        val stack = series[name] ?: return@mapNotNull ShelfItem(listOf(book))
        if (placed.add(name)) ShelfItem(stack.sortedWith(SERIES_ORDER)) else null
    }
}

private val ARTICLES = Regex("^(the|a|an)\\s+")

private fun String.sortKey() = lowercase().replace(ARTICLES, "")

class ShelfViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val importsRunning = MutableStateFlow(0)
    private val notices = MutableStateFlow(emptyList<Notice>())
    private val choices = MutableStateFlow(Choices())

    private val shelf = combine(
        app.books.books, app.collections.collections, choices, app.settings.settings,
    ) { books, collections, choices, settings ->
        val all = collections.orEmpty()
        ShelfState(
            items = books?.let {
                val arranged = arrangeShelf(it, all, choices.filter, choices.words, settings.shelf)
                // Someone who searches wants to see the book itself.
                if (settings.shelf.groupSeries && choices == Choices()) stackSeries(arranged) else arranged.map { book -> ShelfItem(listOf(book)) }
            },
            isEmpty = books?.isEmpty() == true,
            collections = all,
            filter = choices.filter,
            words = choices.words,
            settings = settings.shelf,
            current = books?.filter { it.isStarted }?.maxByOrNull { it.lastOpenedAt ?: 0 }
                ?.takeIf { settings.shelf.showContinue && choices == Choices() },
        )
    }

    val state = combine(shelf, importsRunning, notices) { shelf, running, notices ->
        shelf.copy(importing = running > 0, notices = notices)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShelfState(settings = app.settings.settings.value.shelf))

    init {
        viewModelScope.launch { app.books.load() }
        viewModelScope.launch { app.collections.load() }
        viewModelScope.launch { app.readingLog.load() }
        app.scope.launch { app.importer.updateOldBooks() }
    }

    val books = app.books.books
    val readingLog = app.readingLog.log
    val appSettings = app.settings.settings

    /** Null if the book has no picture on its cover. */
    fun cover(book: Book) = if (book.hasCover) app.books.coverFile(book) else null

    fun notes(bookId: String) = flow { emitAll(app.notes.notes(bookId)) }

    fun setGoal(minutes: Int) = app.settings.update { it.copy(dailyGoal = minutes) }

    fun show(filter: ShelfFilter) = choices.update { it.copy(filter = filter) }

    fun search(words: String) = choices.update { it.copy(words = words) }

    fun changeSettings(change: (ShelfSettings) -> ShelfSettings) =
        app.settings.update { it.copy(shelf = change(it.shelf)) }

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
        app.scope.launch { app.removeBook(book.id) }
    }

    fun changeDetails(book: Book, title: String, author: String, series: String, number: String) = edit(book) {
        val name = series.trim().ifEmpty { null }
        it.copy(
            title = title.trim(),
            author = author.trim().ifEmpty { null },
            series = name,
            seriesNumber = if (name == null) null else number.trim().replace(',', '.').toDoubleOrNull(),
        )
    }

    fun setFavourite(book: Book, favourite: Boolean) = edit(book) { it.copy(isFavourite = favourite) }

    fun setFinished(book: Book, finished: Boolean) = edit(book) {
        it.copy(finishedAt = if (finished) System.currentTimeMillis() else null)
    }

    fun startOver(book: Book) = edit(book) { it.copy(locator = null, progress = null, finishedAt = null) }

    fun setInCollection(collection: BookCollection, book: Book, isMember: Boolean) {
        app.scope.launch { app.collections.setMember(collection.id, book.id, isMember) }
    }

    fun createCollection(name: String, book: Book?) {
        app.scope.launch {
            val collection = app.collections.create(name)
            if (book != null) app.collections.setMember(collection.id, book.id, true)
        }
    }

    fun renameCollection(collection: BookCollection, name: String) {
        app.scope.launch { app.collections.rename(collection.id, name) }
    }

    fun removeCollection(collection: BookCollection) {
        show(ShelfFilter.All)
        app.scope.launch { app.collections.remove(collection.id) }
    }

    fun noticeShown(notice: Notice) {
        notices.update { it - notice }
    }

    private fun edit(book: Book, change: (Book) -> Book) {
        app.scope.launch { app.books.update(book.id, change) }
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
