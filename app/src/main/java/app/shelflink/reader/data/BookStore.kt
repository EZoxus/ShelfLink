package app.shelflink.reader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * The bookshelf: a small JSON index, with the book and cover files next to it.
 *
 * [books] is null until the index has been loaded.
 */
class BookStore(private val dir: File) {

    private val index =
        JsonFile(File(dir, "books.json"), ListSerializer(Book.serializer())) { emptyList() }
    private val mutex = Mutex()
    private val _books = MutableStateFlow<List<Book>?>(null)

    val books: StateFlow<List<Book>?> = _books.asStateFlow()

    fun bookFile(book: Book) = File(dir, "${book.id}.${book.format.extension}")

    fun coverFile(book: Book) = File(dir, "${book.id}.jpg")

    suspend fun load(): List<Book> = mutex.withLock { loaded() }

    suspend fun get(id: String): Book? = load().find { it.id == id }

    /** Moves [file] onto the shelf as [book]. [cover] is an encoded JPEG. */
    suspend fun add(book: Book, file: File, cover: ByteArray?) = edit { books ->
        val target = bookFile(book)
        if (!file.renameTo(target)) {
            file.copyTo(target, overwrite = true)
            file.delete()
        }
        if (cover != null) coverFile(book).writeBytes(cover)
        books.filterNot { it.id == book.id } + book
    }

    /** Adds a book from a backup, with its place and bookmarks. Its files must be there already. */
    suspend fun restore(book: Book) = edit { books ->
        if (books.any { it.id == book.id }) books else books + book
    }

    suspend fun update(id: String, change: (Book) -> Book) = edit { books ->
        books.map { if (it.id == id) change(it) else it }
    }

    suspend fun remove(id: String) {
        var removed: Book? = null
        edit { books ->
            removed = books.find { it.id == id }
            books.filterNot { it.id == id }
        }
        // Only after the index is saved, so the shelf never lists a book without a file.
        withContext(Dispatchers.IO) {
            removed?.let {
                bookFile(it).delete()
                coverFile(it).delete()
            }
        }
    }

    private suspend fun edit(change: (List<Book>) -> List<Book>) = mutex.withLock {
        val current = loaded()
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val updated = change(current)
            if (updated != current) index.write(updated)
            _books.value = updated
        }
    }

    private suspend fun loaded(): List<Book> =
        _books.value ?: withContext(Dispatchers.IO) { index.read() }.also { _books.value = it }
}
