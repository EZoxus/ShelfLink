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

/** A highlight, a note, or both. */
@Serializable
data class Note(
    val id: String,
    /** The position, in Readium's locator JSON format. */
    val locator: String,
    /** The highlighted words. Null for a note about a page. */
    val quote: String? = null,
    val text: String = "",
    val color: NoteColor = NoteColor.YELLOW,
    val underline: Boolean = false,
    val chapter: String? = null,
    val progress: Double? = null,
    /** The page of a PDF, counted from 1. */
    val page: Int? = null,
    /** Where the words are on the page of a PDF, one box for each line. */
    val boxes: List<PageBox> = emptyList(),
    val createdAt: Long,
)

/** A rectangle on a page. All values are parts of the page's size, from 0 to 1. */
@Serializable
data class PageBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

@Serializable
enum class NoteColor(val rgb: Int) {
    YELLOW(0xFFF2C94C.toInt()),
    GREEN(0xFF7BC67E.toInt()),
    BLUE(0xFF6FB1E8.toInt()),
    PINK(0xFFEB87A8.toInt()),
    PURPLE(0xFFA98BE0.toInt()),
}

/** Notes are kept in one small file for each book, apart from the shelf's index. */
class NoteStore(private val dir: File) {

    private val mutex = Mutex()
    private val open = mutableMapOf<String, MutableStateFlow<List<Note>>>()

    suspend fun notes(bookId: String): StateFlow<List<Note>> = mutex.withLock { flow(bookId).asStateFlow() }

    /** Adds the note, or replaces the one with the same id. */
    suspend fun save(bookId: String, note: Note) = edit(bookId) { notes ->
        (notes.filterNot { it.id == note.id } + note).sortedBy { it.progress ?: 0.0 }
    }

    suspend fun remove(bookId: String, id: String) = edit(bookId) { notes -> notes.filterNot { it.id == id } }

    suspend fun removeBook(bookId: String) = mutex.withLock {
        open.remove(bookId)
        withContext(Dispatchers.IO) { path(bookId).delete() }
    }

    /** Adds notes from a backup, and keeps the ones that are already here. */
    suspend fun merge(bookId: String, notes: List<Note>) = edit(bookId) { current ->
        (current + notes).distinctBy { it.id }.sortedBy { it.progress ?: 0.0 }
    }

    private suspend fun edit(bookId: String, change: (List<Note>) -> List<Note>) = mutex.withLock {
        val flow = flow(bookId)
        val updated = change(flow.value)
        if (updated != flow.value) {
            withContext(Dispatchers.IO) { file(bookId).write(updated) }
            flow.value = updated
        }
    }

    private suspend fun flow(bookId: String) = open.getOrPut(bookId) {
        MutableStateFlow(withContext(Dispatchers.IO) { file(bookId).read() })
    }

    private fun path(bookId: String) = File(dir, "$bookId.json")

    private fun file(bookId: String) = JsonFile(path(bookId), ListSerializer(Note.serializer())) { emptyList() }
}

/** Writes a book's highlights and notes as Markdown, which most note apps can read. */
fun notesAsMarkdown(book: Book, notes: List<Note>): String = buildString {
    appendLine("# ${book.title}")
    book.author?.let { appendLine("*$it*") }
    var chapter: String? = null
    for (note in notes) {
        if (note.chapter != null && note.chapter != chapter) {
            chapter = note.chapter
            appendLine().appendLine("## $chapter")
        }
        appendLine()
        note.quote?.let { quote -> quote.lines().forEach { appendLine("> $it") } }
        if (note.quote == null && note.page != null) appendLine("**Page ${note.page}**")
        if (note.text.isNotEmpty()) {
            if (note.quote != null) appendLine()
            appendLine(note.text)
        }
    }
}
