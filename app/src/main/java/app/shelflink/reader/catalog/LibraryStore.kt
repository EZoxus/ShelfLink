package app.shelflink.reader.catalog

import app.shelflink.reader.data.JsonFile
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

@Serializable
data class Library(val title: String, val url: String)

/** The libraries that the user can browse. [libraries] is null until they have been loaded. */
class LibraryStore(file: File) {

    private val file = JsonFile(file, ListSerializer(Library.serializer())) { STARTERS }
    private val mutex = Mutex()
    private val _libraries = MutableStateFlow<List<Library>?>(null)

    val libraries: StateFlow<List<Library>?> = _libraries.asStateFlow()

    suspend fun load(): List<Library> = mutex.withLock { loaded() }

    suspend fun add(library: Library) = edit { libraries ->
        if (libraries.any { it.url == library.url }) libraries else libraries + library
    }

    suspend fun remove(library: Library) = edit { it - library }

    private suspend fun edit(change: (List<Library>) -> List<Library>) = mutex.withLock {
        val updated = change(loaded())
        withContext(Dispatchers.IO) { file.write(updated) }
        _libraries.value = updated
    }

    private suspend fun loaded(): List<Library> =
        _libraries.value ?: withContext(Dispatchers.IO) { file.read() }.also { _libraries.value = it }

    companion object {
        val STARTERS = listOf(
            Library("Project Gutenberg", "https://www.gutenberg.org/ebooks.opds/"),
            Library("Open Library", "https://openlibrary.org/opds/"),
            Library("Unglue.it", "https://unglue.it/api/opds/"),
            Library("Wolne Lektury", "https://wolnelektury.pl/opds/"),
        )
    }
}
