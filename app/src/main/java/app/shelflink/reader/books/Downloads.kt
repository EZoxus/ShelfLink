package app.shelflink.reader.books

import app.shelflink.reader.catalog.DownloadRequest
import app.shelflink.reader.catalog.Http
import app.shelflink.reader.catalog.HttpStatusException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import kotlinx.coroutines.withContext

data class DownloadItem(
    /** The address of the file. */
    val id: String,
    val title: String,
    val state: DownloadState,
)

sealed interface DownloadState {
    /** [progress] is from 0 to 1, or null if the size isn't known. */
    data class Running(val progress: Float? = null) : DownloadState
    data class Done(val bookId: String, val wasOnShelf: Boolean = false) : DownloadState
    data class Failed(val problem: DownloadProblem) : DownloadState
}

enum class DownloadProblem { LOCKED, NOT_A_BOOK, REFUSED, UNREADABLE, STORAGE, NETWORK }

/** Downloads books onto the shelf. Downloads go on when the screen that started them closes. */
class Downloads(
    private val scope: CoroutineScope,
    private val http: Http,
    private val tempDir: File,
    private val importBook: suspend (file: File, name: String, source: String?) -> ImportResult,
) {
    private val _items = MutableStateFlow(emptyList<DownloadItem>())
    private val jobs = mutableMapOf<String, Job>()

    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    /** [source] is the web page that the book is from. */
    fun start(request: DownloadRequest, title: String, source: String? = null) =
        start(request.url, title, source) { file, onProgress -> http.download(request, file, onProgress) }

    /**
     * Downloads a file that a website offered to the browser.
     *
     * Some sites only give it to the browser itself, for example after someone has ticked "I'm human"
     * there. The app's own request is then refused or gets a web page, so [throughPage] asks once
     * more, as a part of the page that is open.
     */
    suspend fun fetch(
        request: DownloadRequest,
        target: File,
        throughPage: suspend (File) -> Unit,
        onProgress: (Float?) -> Unit,
    ) {
        val refused = try {
            http.download(request, target, onProgress)
            if (!withContext(Dispatchers.IO) { FileInspector.isWebPage(target) }) return
            null
        } catch (e: HttpStatusException) {
            e
        }
        val second = File(target.path + ".page")
        try {
            onProgress(null)
            throughPage(second)
            withContext(Dispatchers.IO) { second.copyTo(target, overwrite = true) }
        } catch (e: IOException) {
            // The first answer says more about what is wrong.
            if (refused != null) throw refused
        } finally {
            second.delete()
        }
    }

    /** Adds a book that [fetch] writes to a file. */
    fun start(
        id: String,
        title: String,
        source: String? = null,
        fetch: suspend (file: File, onProgress: (Float?) -> Unit) -> Unit,
    ) {
        if (jobs[id]?.isActive == true) return
        set(DownloadItem(id, title, DownloadState.Running()))
        jobs[id] = scope.launch {
            var temp: File? = null
            val result = try {
                tempDir.mkdirs()
                val file = File.createTempFile("download", null, tempDir).also { temp = it }
                fetch(file) { setState(id, DownloadState.Running(it)) }
                importBook(file, title, source).toState()
            } catch (e: HttpStatusException) {
                DownloadState.Failed(DownloadProblem.REFUSED)
            } catch (e: IOException) {
                DownloadState.Failed(DownloadProblem.NETWORK)
            } finally {
                temp?.delete()
            }
            setState(id, result)
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        _items.update { items -> items.filterNot { it.id == id } }
    }

    /** Removes a finished download from the list. The book stays on the shelf. */
    fun dismiss(id: String) = _items.update { items ->
        items.filterNot { it.id == id && it.state !is DownloadState.Running }
    }

    private fun set(item: DownloadItem) = _items.update { items ->
        items.filterNot { it.id == item.id } + item
    }

    private fun setState(id: String, state: DownloadState) = _items.update { items ->
        items.map { if (it.id == id) it.copy(state = state) else it }
    }

    private fun ImportResult.toState(): DownloadState = when (this) {
        is ImportResult.Added -> DownloadState.Done(book.id)
        is ImportResult.AlreadyAdded -> DownloadState.Done(book.id, wasOnShelf = true)
        ImportResult.Locked -> DownloadState.Failed(DownloadProblem.LOCKED)
        ImportResult.Unsupported -> DownloadState.Failed(DownloadProblem.NOT_A_BOOK)
        ImportResult.Unreadable -> DownloadState.Failed(DownloadProblem.UNREADABLE)
        ImportResult.StorageProblem -> DownloadState.Failed(DownloadProblem.STORAGE)
    }
}
