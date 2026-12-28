package app.shelflink.reader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDate

/** How long was read, for each day and book. It never leaves the phone. */
@Serializable
data class ReadingLog(
    /** Seconds of reading: day (such as 2026-12-28), then book id. */
    val days: Map<String, Map<String, Int>> = emptyMap(),
) {
    fun secondsOn(day: LocalDate): Int = days[day.toString()]?.values?.sum() ?: 0

    fun secondsIn(bookId: String): Int = days.values.sumOf { it[bookId] ?: 0 }

    val totalSeconds: Int get() = days.values.sumOf { it.values.sum() }

    /** Days in a row with some reading. Today doesn't break it, because today isn't over yet. */
    fun streak(today: LocalDate): Int {
        var day = if (secondsOn(today) >= STREAK_SECONDS) today else today.minusDays(1)
        var count = 0
        while (secondsOn(day) >= STREAK_SECONDS) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    fun plus(day: LocalDate, bookId: String, seconds: Int): ReadingLog {
        val books = days[day.toString()].orEmpty()
        return copy(days = days + (day.toString() to books + (bookId to (books[bookId] ?: 0) + seconds)))
    }

    companion object {
        private const val STREAK_SECONDS = 60
    }
}

class ReadingLogStore(file: File) {

    private val file = JsonFile(file, ReadingLog.serializer()) { ReadingLog() }
    private val mutex = Mutex()
    private val _log = MutableStateFlow<ReadingLog?>(null)

    val log: StateFlow<ReadingLog?> = _log.asStateFlow()

    suspend fun load(): ReadingLog = mutex.withLock { loaded() }

    suspend fun add(bookId: String, seconds: Int, day: LocalDate = LocalDate.now()) {
        if (seconds > 0) edit { it.plus(day, bookId, seconds) }
    }

    /** Adds a backup. Where both have the same day and book, the longer time is right. */
    suspend fun merge(other: ReadingLog) = edit { log ->
        ReadingLog(
            (log.days.keys + other.days.keys).associateWith { day ->
                val mine = log.days[day].orEmpty()
                val theirs = other.days[day].orEmpty()
                (mine.keys + theirs.keys).associateWith { maxOf(mine[it] ?: 0, theirs[it] ?: 0) }
            }
        )
    }

    private suspend fun edit(change: (ReadingLog) -> ReadingLog) = mutex.withLock {
        val updated = change(loaded())
        withContext(Dispatchers.IO) { file.write(updated) }
        _log.value = updated
    }

    private suspend fun loaded(): ReadingLog =
        _log.value ?: withContext(Dispatchers.IO) { file.read() }.also { _log.value = it }
}

/**
 * Counts reading time from the moments that the reader does something, such as turning a page.
 *
 * A long pause only counts up to a limit, because the phone was probably put down.
 */
class ReadingTimer(private val longestPause: Long = 3 * 60_000L) {

    private var last: Long? = null
    private var counted = 0L

    fun start(now: Long) {
        last = now
    }

    fun activity(now: Long) {
        last?.let { counted += (now - it).coerceIn(0, longestPause) }
        last = now
    }

    fun stop(now: Long) {
        activity(now)
        last = null
    }

    /** Returns the whole seconds since the last call, and keeps the rest for the next one. */
    fun takeSeconds(): Int {
        val seconds = counted / 1000
        counted -= seconds * 1000
        return seconds.toInt()
    }
}
