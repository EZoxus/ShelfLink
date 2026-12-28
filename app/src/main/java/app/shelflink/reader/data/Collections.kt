package app.shelflink.reader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

/** A group of books that the user made. A book can be in several. */
@Serializable
data class BookCollection(val id: String, val name: String, val books: Set<String> = emptySet())

class CollectionStore(file: File) {

    private val file = JsonFile(file, ListSerializer(BookCollection.serializer())) { emptyList() }
    private val mutex = Mutex()
    private val _collections = MutableStateFlow<List<BookCollection>?>(null)

    val collections: StateFlow<List<BookCollection>?> = _collections.asStateFlow()

    suspend fun load(): List<BookCollection> = mutex.withLock { loaded() }

    /** Makes a collection, or returns the one that already has this name. */
    suspend fun create(name: String): BookCollection {
        var result: BookCollection? = null
        edit { collections ->
            result = collections.find { it.name.equals(name.trim(), ignoreCase = true) }
            if (result != null) {
                collections
            } else {
                collections + BookCollection(UUID.randomUUID().toString(), name.trim()).also { result = it }
            }
        }
        return checkNotNull(result)
    }

    suspend fun rename(id: String, name: String) = edit { collections ->
        collections.map { if (it.id == id) it.copy(name = name.trim()) else it }
    }

    suspend fun remove(id: String) = edit { collections -> collections.filterNot { it.id == id } }

    suspend fun setMember(id: String, bookId: String, isMember: Boolean) = edit { collections ->
        collections.map {
            if (it.id != id) it else it.copy(books = if (isMember) it.books + bookId else it.books - bookId)
        }
    }

    suspend fun removeBook(bookId: String) = edit { collections ->
        collections.map { it.copy(books = it.books - bookId) }
    }

    suspend fun merge(other: List<BookCollection>) {
        for (collection in other) {
            val target = create(collection.name)
            edit { all -> all.map { if (it.id == target.id) it.copy(books = it.books + collection.books) else it } }
        }
    }

    private suspend fun edit(change: (List<BookCollection>) -> List<BookCollection>) = mutex.withLock {
        val updated = change(loaded())
        if (updated != _collections.value) withContext(Dispatchers.IO) { file.write(updated) }
        _collections.value = updated
    }

    private suspend fun loaded(): List<BookCollection> =
        _collections.value ?: withContext(Dispatchers.IO) { file.read() }.also { _collections.value = it }
}
