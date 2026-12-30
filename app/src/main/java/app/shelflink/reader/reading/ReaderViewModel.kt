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
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.Bookmark
import app.shelflink.reader.data.Note
import app.shelflink.reader.data.NoteColor
import app.shelflink.reader.data.ReadingSettings
import app.shelflink.reader.data.ReadingTimer
import app.shelflink.reader.speech.EpubSpeechSource
import app.shelflink.reader.speech.PdfSpeechSource
import app.shelflink.reader.speech.SpeechBook
import app.shelflink.reader.speech.SpeechStatus
import app.shelflink.reader.words.LookUpModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.getOrElse
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(
        val book: Book,
        val publication: Publication,
        /** Places all through the book. In a PDF there is one for each page. */
        val positions: List<Locator>,
    ) : ReaderState
    data class Failed(@StringRes val message: Int) : ReaderState
}

/** One place where the words were found. */
data class Hit(
    val locator: Locator,
    val before: String,
    val match: String,
    val after: String,
    /** In a PDF: the page from 0, and the place in its text. */
    val page: Int? = null,
    val range: IntRange? = null,
)

data class SearchState(
    val words: String = "",
    val hits: List<Hit> = emptyList(),
    val isRunning: Boolean = false,
    /** How much of the book has been searched, from 0 to 1. */
    val progress: Float = 0f,
    /** The place that is on screen now. */
    val shown: Int? = null,
    /** True if the book is only made of pictures. */
    val hasNoText: Boolean = false,
)

/** The page within the chapter, for books without fixed pages. */
data class ChapterPage(val index: Int = 0, val count: Int = 1)

@OptIn(FlowPreview::class)
class ReaderViewModel(
    application: Application,
    savedState: SavedStateHandle,
) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val bookId: String = checkNotNull(savedState[ReaderActivity.EXTRA_BOOK_ID])
    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    private val _location = MutableStateFlow<Locator?>(null)
    private val _search = MutableStateFlow(SearchState())
    private val _returnTo = MutableStateFlow<Locator?>(null)
    private val timer = ReadingTimer()
    private var searching: Job? = null
    private var turnsSinceJump = 0
    private var newlyRead = 0.0

    val state: StateFlow<ReaderState> = _state.asStateFlow()

    /** Where the reader is now. Null until the book is on screen. */
    val location: StateFlow<Locator?> = _location.asStateFlow()
    val search: StateFlow<SearchState> = _search.asStateFlow()

    /** The place before a jump, such as to a search result, so that there's a way back. */
    val returnTo: StateFlow<Locator?> = _returnTo.asStateFlow()
    val chapterPage = MutableStateFlow(ChapterPage())

    val settings = app.readingSettings.settings
    val appSettings = app.settings.settings
    val speech = app.speech.state
    val speechProblem = app.speech.problem

    val book: StateFlow<Book?> = app.books.books
        .map { books -> books?.find { it.id == bookId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val notes: StateFlow<List<Note>> = flow { emitAll(app.notes.notes(bookId)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The dictionary and the translator, for words in this book. */
    val words = LookUpModel(viewModelScope, app.dictionary, app.translator, app.settings)

    /** The text inside a PDF. Null for an EPUB. */
    var pdfText: PdfText? = null
        private set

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
                if (book.format == BookFormat.PDF) pdfText = newPdfText(file)
                app.scope.launch {
                    app.books.update(bookId) { it.copy(lastOpenedAt = System.currentTimeMillis()) }
                }
                ReaderState.Ready(book, result.publication, result.publication.positions())
            }
            OpenResult.Locked -> ReaderState.Failed(R.string.error_locked)
            OpenResult.Unreadable -> ReaderState.Failed(R.string.error_unreadable)
        }
    }

    private fun newPdfText(file: File) = PdfText(app, file, File(app.cacheDir, "pdf-text/$bookId"))

    /** Where to start: the place that's being read aloud or that was on screen, or the saved one. */
    fun startLocation(book: Book): Locator? =
        speech.value?.takeIf { it.book.id == bookId }?.sentence?.place ?: _location.value ?: book.locator?.toLocator()

    fun onLocationChanged(locator: Locator) {
        val old = _location.value
        _location.value = locator
        timer.activity(System.currentTimeMillis())
        if (old == null) return
        val step = progressOf(locator) - progressOf(old)
        // A big step is a jump and not reading.
        if (step in 0.0..0.03) newlyRead += step
        if (_returnTo.value != null && ++turnsSinceJump > 6) _returnTo.value = null
    }

    /** From 0 to 1. The last page of a PDF counts as the end. */
    fun progressOf(locator: Locator): Double {
        val ready = _state.value as? ReaderState.Ready
        val page = locator.locations.position
        return if (ready?.book?.format == BookFormat.PDF && page != null && ready.positions.isNotEmpty()) {
            page.toDouble() / ready.positions.size
        } else {
            locator.locations.totalProgression ?: 0.0
        }
    }

    fun startTimer() = timer.start(System.currentTimeMillis())

    fun stopTimer() {
        timer.stop(System.currentTimeMillis())
        saveLocation()
    }

    /** Runs in the app's scope, so it also finishes when the reader is being closed. */
    fun saveLocation() {
        val locator = _location.value ?: return
        val progress = progressOf(locator)
        // Listening is counted by the player.
        val isListening = speech.value?.let { it.book.id == bookId && it.status == SpeechStatus.PLAYING } == true
        val seconds = timer.takeSeconds().takeUnless { isListening } ?: 0
        val read = newlyRead.takeUnless { isListening } ?: 0.0
        newlyRead = 0.0
        app.scope.launch {
            app.books.update(bookId) {
                it.copy(
                    locator = locator.toJSON().toString(),
                    progress = progress,
                    finishedAt = it.finishedAt ?: if (progress >= 0.995 && (it.progress ?: 0.0) < 0.995) System.currentTimeMillis() else null,
                    measuredProgress = it.measuredProgress + read,
                    measuredSeconds = it.measuredSeconds + seconds,
                )
            }
            app.readingLog.add(bookId, seconds)
        }
    }

    // Jumps

    fun rememberPlace() {
        turnsSinceJump = 0
        _returnTo.value = _location.value
    }

    fun forgetPlace() {
        _returnTo.value = null
    }

    suspend fun locate(progress: Double): Locator? {
        val ready = _state.value as? ReaderState.Ready ?: return null
        if (ready.book.format == BookFormat.PDF) {
            return ready.positions.getOrNull((progress * ready.positions.size).roundToInt().coerceAtLeast(1) - 1)
        }
        return ready.publication.locateProgression(progress.coerceIn(0.0, 1.0))
    }

    // Bookmarks

    /** The bookmark on the page that's on screen. */
    fun bookmarkHere(location: Locator?, bookmarks: List<Bookmark>, page: ChapterPage): Bookmark? {
        location ?: return null
        return bookmarks.find { bookmark ->
            val place = bookmark.locator.toLocator() ?: return@find false
            if (place.href != location.href) return@find false
            if (pdfText != null) return@find place.locations.position == location.locations.position
            // From the start of this page to the start of the next one. With another text size, the
            // bookmark can be anywhere in between.
            val distance = (place.locations.progression ?: 0.0) - (location.locations.progression ?: 0.0)
            distance > -0.002 && distance < 1.0 / page.count - 0.002
        }
    }

    fun addBookmark() {
        val locator = _location.value ?: return
        if (bookmarkHere(locator, book.value?.bookmarks.orEmpty(), chapterPage.value) != null) return
        val bookmark = Bookmark(
            locator = locator.toJSON().toString(),
            chapter = locator.title,
            progress = progressOf(locator),
            createdAt = System.currentTimeMillis(),
        )
        app.scope.launch {
            app.books.update(bookId) { it.copy(bookmarks = it.bookmarks + bookmark) }
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        app.scope.launch {
            app.books.update(bookId) { it.copy(bookmarks = it.bookmarks - bookmark) }
        }
    }

    // Highlights and notes

    private var lastColor = NoteColor.YELLOW

    /** Highlights words in an EPUB. */
    fun highlight(selection: Locator): Note = newNote(selection, selection.text.highlight).also(::saveNote)

    /** Highlights words in a PDF. */
    fun highlight(selection: PdfSelection): Note? {
        val place = (_state.value as? ReaderState.Ready)?.positions?.getOrNull(selection.page) ?: return null
        return newNote(place, selection.text).copy(page = selection.page + 1, boxes = selection.boxes).also(::saveNote)
    }

    /** A note about the whole page, for example in a scanned book without text to select. */
    fun notePage(): Note? {
        val place = _location.value ?: return null
        return newNote(place, null).copy(page = place.locations.position.takeIf { pdfText != null }).also(::saveNote)
    }

    private fun newNote(place: Locator, quote: String?) = Note(
        id = UUID.randomUUID().toString(),
        locator = place.toJSON().toString(),
        quote = quote?.trim(),
        color = lastColor,
        chapter = place.title ?: _location.value?.title,
        progress = progressOf(place),
        createdAt = System.currentTimeMillis(),
    )

    fun saveNote(note: Note) {
        lastColor = note.color
        app.scope.launch { app.notes.save(bookId, note) }
    }

    fun deleteNote(note: Note) {
        app.scope.launch { app.notes.remove(bookId, note.id) }
    }

    // Search

    fun startSearch(words: String) {
        searching?.cancel()
        val ready = _state.value as? ReaderState.Ready ?: return
        if (words.isBlank()) return
        _search.value = SearchState(words.trim(), isRunning = true)
        searching = viewModelScope.launch {
            if (ready.book.format == BookFormat.PDF) searchPdf(ready, words) else searchEpub(ready, words)
            _search.update { it.copy(isRunning = false, progress = 1f) }
        }
    }

    private suspend fun searchPdf(ready: ReaderState.Ready, words: String) {
        val text = pdfText ?: return
        var letters = 0
        ready.positions.forEachIndexed { page, place ->
            currentCoroutineContext().ensureActive()
            val content = text.text(page)
            letters += content.length
            val hits = content.findAll(words).map { range ->
                Hit(
                    locator = place,
                    before = content.substring(0, range.first).lastWords(40),
                    match = content.substring(range),
                    after = content.substring(range.last + 1).firstWords(80),
                    page = page,
                    range = range,
                )
            }
            _search.update { it.copy(hits = it.hits + hits, progress = (page + 1f) / ready.positions.size) }
        }
        if (letters < 20) _search.update { it.copy(hasNoText = true) }
    }

    private suspend fun searchEpub(ready: ReaderState.Ready, words: String) {
        val results = ready.publication.search(words.trim()) ?: return
        try {
            while (_search.value.hits.size < MAX_HITS) {
                val part = results.next().getOrElse { null } ?: break
                val hits = part.locators.map {
                    Hit(it, it.text.before.orEmpty().lastWords(40), it.text.highlight.orEmpty(), it.text.after.orEmpty().firstWords(80))
                }
                val last = hits.lastOrNull()?.locator?.locations?.totalProgression
                _search.update { it.copy(hits = it.hits + hits, progress = last?.toFloat() ?: it.progress) }
            }
        } finally {
            results.close()
        }
    }

    fun showHit(index: Int?) = _search.update { it.copy(shown = index) }

    fun stopSearch() {
        searching?.cancel()
        _search.value = SearchState()
    }

    // Reading aloud

    /** Starts at [from], or at the place that's on screen. */
    fun readAloud(from: Locator? = null) {
        val ready = _state.value as? ReaderState.Ready ?: return
        val start = from ?: _location.value
        viewModelScope.launch {
            val book = SpeechBook(bookId, ready.book.title, ready.book.author, ready.book.language)
            val file = app.books.bookFile(ready.book)
            val source = if (ready.book.format == BookFormat.PDF) {
                PdfSpeechSource(newPdfText(file), ready.positions, (start?.locations?.position ?: 1) - 1, book.language)
            } else {
                // The player keeps its own copy open, so that it can go on without the reader.
                val copy = app.opener.open(file, ready.book.format) as? OpenResult.Opened ?: return@launch
                EpubSpeechSource(copy.publication, start, book.language)
            }
            app.speech.start(book, source)
        }
    }

    val isReadingThis: Boolean get() = speech.value?.book?.id == bookId

    fun player() = app.speech

    fun voices() = app.voicesFor(book.value?.language)

    fun updateSettings(change: (ReadingSettings) -> ReadingSettings) = app.readingSettings.update(change)

    override fun onCleared() {
        (_state.value as? ReaderState.Ready)?.publication?.close()
        pdfText?.let { app.scope.launch { it.close() } }
    }

    private companion object {
        const val MAX_HITS = 1000
    }
}

/** Null if it was saved in a way that can't be read any more. */
fun String.toLocator(): Locator? = try {
    Locator.fromJSON(JSONObject(this))
} catch (e: JSONException) {
    null
}
