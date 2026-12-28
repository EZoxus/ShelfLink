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
enum class LibraryKind {
    /** Has a catalog, which the app shows in its own way. */
    CATALOG,

    /** Has no catalog, so its website opens in the app. */
    WEBSITE,
}

@Serializable
data class Library(
    val title: String,
    val url: String,
    val kind: LibraryKind = LibraryKind.CATALOG,
    /** The library's website, if it also has a catalog. */
    val website: String? = null,
)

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

    suspend fun remove(library: Library) = edit { libraries -> libraries.filterNot { it.url == library.url } }

    /** Puts a library back where it was. */
    suspend fun restore(library: Library, position: Int) = edit { libraries ->
        if (libraries.any { it.url == library.url }) {
            libraries
        } else {
            libraries.toMutableList().apply { add(position.coerceIn(0, size), library) }
        }
    }

    /** Opens a library's website from now on, in place of its catalog. */
    suspend fun useWebsite(url: String) = edit { libraries ->
        libraries.map {
            if (it.url == url && it.website != null) Library(it.title, it.website, LibraryKind.WEBSITE) else it
        }.distinctBy { it.url }
    }

    suspend fun rename(library: Library, title: String) = edit { libraries ->
        libraries.map { if (it.url == library.url) it.copy(title = title.trim()) else it }
    }

    /** Moves a library [by] places down the list, or up if it's negative. */
    suspend fun move(library: Library, by: Int) = edit { libraries ->
        val from = libraries.indexOfFirst { it.url == library.url }
        val to = from + by
        if (from < 0 || to !in libraries.indices) {
            libraries
        } else {
            libraries.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    private suspend fun edit(change: (List<Library>) -> List<Library>) = mutex.withLock {
        val updated = change(loaded())
        withContext(Dispatchers.IO) { file.write(updated) }
        _libraries.value = updated
    }

    private suspend fun loaded(): List<Library> =
        _libraries.value ?: withContext(Dispatchers.IO) { file.read() }.also { _libraries.value = it }

    companion object {
        /** Other free libraries that people can add with one tap. */
        val SUGGESTIONS = listOf(
            Library("Internet Archive", "https://archive.org/services/opds"),
            Library("Standard Ebooks", "https://standardebooks.org/ebooks", LibraryKind.WEBSITE),
            Library("Planet eBook", "https://www.planetebook.com/", LibraryKind.WEBSITE),
            Library("Global Grey", "https://www.globalgreyebooks.com/index.html", LibraryKind.WEBSITE),
            Library("ManyBooks", "https://manybooks.net/", LibraryKind.WEBSITE),
            Library("Faded Page", "https://www.fadedpage.com/", LibraryKind.WEBSITE),
            Library("Project Gutenberg Australia", "https://gutenberg.net.au/", LibraryKind.WEBSITE),
            Library("Ebooks libres et gratuits", "https://www.ebooksgratuits.com/opds/index.php"),
            Library("textos.info", "https://www.textos.info/catalogo.atom"),
        )

        val STARTERS = listOf(
            Library("Project Gutenberg", "https://www.gutenberg.org/ebooks.opds/"),
            Library("Open Library", "https://openlibrary.org/opds/"),
            Library("Unglue.it", "https://unglue.it/api/opds/"),
            Library("Wolne Lektury", "https://wolnelektury.pl/opds/"),
        )
    }
}
