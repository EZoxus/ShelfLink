package app.shelflink.reader.data

import app.shelflink.reader.catalog.Library
import app.shelflink.reader.catalog.LibraryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
private data class BackupIndex(
    val version: Int = 1,
    val books: List<Book> = emptyList(),
    val notes: Map<String, List<Note>> = emptyMap(),
    val collections: List<BookCollection> = emptyList(),
    val log: ReadingLog = ReadingLog(),
    val libraries: List<Library> = emptyList(),
)

/** Saves the whole shelf in one zip file. Passwords are never in it. */
class Backup(
    private val books: BookStore,
    private val notes: NoteStore,
    private val collections: CollectionStore,
    private val log: ReadingLogStore,
    private val libraries: LibraryStore,
    private val tempDir: File,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** Changes when there is something new to save. */
    suspend fun contents(): Int = json.encodeToString(BackupIndex.serializer(), index()).hashCode()

    private suspend fun index(): BackupIndex {
        val all = books.load()
        return BackupIndex(
            books = all,
            notes = all.associate { it.id to notes.notes(it.id).value }.filterValues { it.isNotEmpty() },
            collections = collections.load(),
            log = log.load(),
            libraries = libraries.load(),
        )
    }

    suspend fun save(output: OutputStream) {
        val index = index()
        withContext(Dispatchers.IO) {
            ZipOutputStream(output.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(INDEX))
                zip.write(json.encodeToString(BackupIndex.serializer(), index).toByteArray())
                for (book in index.books) {
                    for (file in listOf(books.bookFile(book), books.coverFile(book))) {
                        if (!file.exists()) continue
                        zip.putNextEntry(ZipEntry(file.name))
                        file.inputStream().use { it.copyTo(zip) }
                    }
                }
            }
        }
    }

    /** Adds what's in the backup to what's already here. Returns how many books were added. */
    suspend fun restore(input: InputStream): Int {
        val folder = File(tempDir, "restore").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val index = withContext(Dispatchers.IO) { unpack(input, folder) }
            val here = books.load().map { it.id }.toSet()
            var added = 0
            for (book in index.books.filter { it.id !in here && BOOK_ID.matches(it.id) }) {
                val packed = File(folder, books.bookFile(book).name)
                if (!packed.exists()) continue
                withContext(Dispatchers.IO) {
                    packed.copyTo(books.bookFile(book), overwrite = true)
                    val cover = File(folder, books.coverFile(book).name)
                    if (cover.exists()) cover.copyTo(books.coverFile(book), overwrite = true)
                }
                books.restore(book)
                added++
            }
            index.notes.filterKeys(BOOK_ID::matches).forEach { (id, list) -> notes.merge(id, list) }
            collections.merge(index.collections)
            log.merge(index.log)
            index.libraries.forEach { libraries.add(it) }
            return added
        } finally {
            withContext(Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    private fun unpack(input: InputStream, folder: File): BackupIndex {
        var index: BackupIndex? = null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when {
                    entry.name == INDEX -> index = try {
                        json.decodeFromString(BackupIndex.serializer(), zip.readBytes().decodeToString())
                    } catch (e: SerializationException) {
                        throw IOException(e)
                    }
                    // Only plain names of our own kind, so a crafted file can't write elsewhere.
                    FILE_NAME.matches(entry.name) -> File(folder, entry.name).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        return index ?: throw IOException("This isn't a ShelfLink backup")
    }

    private companion object {
        const val INDEX = "shelflink.json"
        val BOOK_ID = Regex("[0-9a-f]{64}")
        val FILE_NAME = Regex("[0-9a-f]{64}\\.(epub|pdf|jpg)")
    }
}
