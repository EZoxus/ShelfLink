package app.shelflink.reader.speech

import app.shelflink.reader.data.ReadingTimer
import app.shelflink.reader.data.SpeechSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator

/** A sentence to read aloud, and where it is in the book. */
data class Sentence(
    val text: String,
    val place: Locator? = null,
    /** For a PDF: the place of the sentence in the text of its page. */
    val range: IntRange? = null,
)

/** The text of a book, in parts. Null means that there is no more in that direction. */
interface SpeechSource {
    suspend fun next(): List<Sentence>?
    suspend fun previous(): List<Sentence>?
    suspend fun close()
}

/** The phone's speech engine. The callbacks come on the main thread. */
interface SpeechEngine {
    interface Listener {
        fun onStart(id: String)
        fun onDone(id: String)
        fun onError(id: String)
    }

    /** Gets ready to speak [language]. Returns null, or what's wrong. */
    suspend fun prepare(language: String?, settings: SpeechSettings, listener: Listener): SpeechProblem?

    /** Speaks after what's already waiting, or right away if [now] is set. */
    fun speak(id: String, text: String, now: Boolean)
    fun stop()
    fun close()
}

enum class SpeechProblem { NO_ENGINE, NO_VOICE, NO_TEXT, FAILED }

enum class SpeechStatus { PREPARING, PLAYING, PAUSED }

data class SpeechBook(val id: String, val title: String, val author: String?, val language: String?)

data class SpeechState(
    val book: SpeechBook,
    val status: SpeechStatus,
    val sentence: Sentence? = null,
    /** When the sleep timer stops the reading, as a time in milliseconds. */
    val sleepAt: Long? = null,
)

/**
 * Reads a book aloud, one sentence at a time.
 *
 * It belongs to the app and not to a screen, so it goes on when the reader closes or the phone is
 * locked. The next sentence is always handed to the engine early, so there's no gap in between.
 */
class SpeechPlayer(
    private val scope: CoroutineScope,
    private val engine: SpeechEngine,
    private val settings: StateFlow<SpeechSettings>,
    private val now: () -> Long = System::currentTimeMillis,
    /** Called when reading starts, to keep the app running in the background. */
    private val onStarted: () -> Unit = {},
    /** Called for each sentence, with the seconds that were listened to since the last call. */
    private val onProgress: (bookId: String, sentence: Sentence, seconds: Int) -> Unit = { _, _, _ -> },
    private val onFinished: (bookId: String) -> Unit = {},
) : SpeechEngine.Listener {

    private val _state = MutableStateFlow<SpeechState?>(null)
    private val _problem = MutableStateFlow<SpeechProblem?>(null)

    /** Null while nothing is being read. */
    val state: StateFlow<SpeechState?> = _state.asStateFlow()
    val problem: StateFlow<SpeechProblem?> = _problem.asStateFlow()

    private var source: SpeechSource? = null
    private val sentences = mutableListOf<Sentence>()
    private var index = 0

    /** Changes whenever the engine is interrupted, so that late messages about old sentences are ignored. */
    private var round = 0
    private var queued = -1
    private var job: Job? = null
    private var sleep: Job? = null
    private var timer = ReadingTimer()

    init {
        // Speed and voice should change while listening, not with the next book.
        scope.launch {
            settings.drop(1).collect {
                val state = _state.value ?: return@collect
                if (state.status != SpeechStatus.PREPARING && prepare(state.book) && state.status == SpeechStatus.PLAYING) speak()
            }
        }
    }

    fun start(book: SpeechBook, source: SpeechSource) {
        stop()
        this.source = source
        _problem.value = null
        _state.value = SpeechState(book, SpeechStatus.PREPARING)
        job = scope.launch {
            if (!prepare(book)) return@launch
            val first = nextPart()
            if (first == null) return@launch fail(SpeechProblem.NO_TEXT)
            sentences += first
            index = 0
            onStarted()
            speak()
        }
    }

    fun play() {
        if (_state.value?.status == SpeechStatus.PAUSED) speak()
    }

    fun pause() {
        if (_state.value?.status != SpeechStatus.PLAYING) return
        interrupt()
        timer.stop(now())
        report()
        _state.update { it?.copy(status = SpeechStatus.PAUSED) }
    }

    fun next() = move { if (index < sentences.lastIndex || extend()) index++ }

    fun previous() = move {
        if (index > 0) {
            index--
        } else {
            var part = source?.previous()
            while (part != null && part.isEmpty()) part = source?.previous()
            if (part != null) {
                sentences.addAll(0, part)
                index = part.lastIndex
            }
        }
    }

    /** Stops after [minutes], or never if it's null. */
    fun sleepAfter(minutes: Int?) {
        sleep?.cancel()
        val time = minutes?.let { now() + it * 60_000L }
        _state.update { it?.copy(sleepAt = time) }
        if (minutes != null) sleep = scope.launch {
            delay(minutes * 60_000L)
            _state.update { it?.copy(sleepAt = null) }
            pause()
        }
    }

    fun stop() {
        if (_state.value == null) return
        job?.cancel()
        sleep?.cancel()
        interrupt()
        if (_state.value?.status == SpeechStatus.PLAYING) timer.stop(now())
        report()
        timer = ReadingTimer()
        source?.let { scope.launch { it.close() } }
        source = null
        sentences.clear()
        _state.value = null
    }

    fun problemShown() {
        _problem.value = null
    }

    private fun move(step: suspend () -> Unit) {
        val status = _state.value?.status ?: return
        if (status == SpeechStatus.PREPARING) return
        interrupt()
        job?.cancel()
        job = scope.launch {
            step()
            if (status == SpeechStatus.PLAYING) speak() else show(sentences[index])
        }
    }

    private suspend fun prepare(book: SpeechBook): Boolean {
        val problem = engine.prepare(book.language, settings.value, this)
        if (problem != null) fail(problem)
        return problem == null
    }

    private fun fail(problem: SpeechProblem) {
        stop()
        _problem.value = problem
    }

    private fun speak() {
        interrupt()
        timer.start(now())
        _state.update { it?.copy(status = SpeechStatus.PLAYING) }
        engine.speak("$round:$index", sentences[index].text, now = true)
        queued = index
    }

    private fun interrupt() {
        round++
        engine.stop()
    }

    override fun onStart(id: String) {
        val started = indexOf(id) ?: return
        index = started
        show(sentences[started])
        if (queued > started) return
        val thisRound = round
        scope.launch {
            val more = started < sentences.lastIndex || extend()
            if (more && thisRound == round && queued == started) {
                queued = started + 1
                engine.speak("$round:$queued", sentences[queued].text, now = false)
            }
        }
    }

    override fun onDone(id: String) {
        val done = indexOf(id) ?: return
        timer.activity(now())
        report()
        if (done < sentences.lastIndex) {
            // Usually the next one is already waiting. If loading it took longer, start it now.
            if (queued == done) {
                index = done + 1
                speak()
            }
        } else {
            val thisRound = round
            scope.launch {
                val more = extend()
                if (thisRound != round || queued != done) return@launch
                if (more) {
                    index = done + 1
                    speak()
                } else {
                    _state.value?.let { onFinished(it.book.id) }
                    stop()
                }
            }
        }
    }

    override fun onError(id: String) {
        if (indexOf(id) != null) fail(SpeechProblem.FAILED)
    }

    private fun indexOf(id: String): Int? {
        val (idRound, idIndex) = id.split(':').map { it.toInt() }
        return idIndex.takeIf { idRound == round && it in sentences.indices }
    }

    private fun show(sentence: Sentence) = _state.update { it?.copy(sentence = sentence) }

    private fun report() {
        val state = _state.value ?: return
        onProgress(state.book.id, state.sentence ?: return, timer.takeSeconds())
    }

    private suspend fun extend(): Boolean {
        val size = sentences.size
        val part = nextPart() ?: return false
        // Two calls can overlap when the next sentence is asked for twice.
        if (sentences.size >= size) sentences += part
        return true
    }

    private suspend fun nextPart(): List<Sentence>? {
        while (true) {
            val part = source?.next() ?: return null
            if (part.isNotEmpty()) return part
        }
    }
}
