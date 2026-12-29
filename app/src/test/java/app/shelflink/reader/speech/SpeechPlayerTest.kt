package app.shelflink.reader.speech

import app.shelflink.reader.data.SpeechSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechPlayerTest {

    private val engine = FakeEngine()
    private val settings = MutableStateFlow(SpeechSettings())
    private val finished = mutableListOf<String>()
    private var seconds = 0
    private val book = SpeechBook("alice", "Alice", null, "en")

    private fun TestScope.player() = SpeechPlayer(
        backgroundScope, engine, settings,
        now = { testScheduler.currentTime },
        onProgress = { _, _, more -> seconds += more },
        onFinished = { finished += it },
    )

    private fun source(vararg parts: List<String>, before: List<String> = emptyList()) = FakeSource(parts.toList(), before)

    private fun SpeechPlayer.sentence() = state.value?.sentence?.text

    @Test
    fun `reads the whole book, with the next sentence always waiting`() = runTest {
        val player = player()
        player.start(book, source(listOf("One.", "Two."), emptyList(), listOf("Three.")))
        runCurrent()
        for ((said, next) in listOf("One." to "Two.", "Two." to "Three.")) {
            engine.begin()
            runCurrent()
            assertEquals(said, player.sentence())
            assertEquals(next, engine.waiting.last().second)
            advanceTimeBy(2_000)
            engine.end()
            runCurrent()
        }
        engine.begin()
        advanceTimeBy(2_000)
        engine.end()
        runCurrent()
        assertNull(player.state.value)
        assertEquals(listOf("alice"), finished)
        assertEquals(6, seconds)
    }

    @Test
    fun `pausing goes on with the same sentence`() = runTest {
        val player = player()
        player.start(book, source(listOf("One.", "Two.")))
        runCurrent()
        engine.begin()
        runCurrent()
        val old = engine.speaking
        player.pause()
        assertEquals(SpeechStatus.PAUSED, player.state.value?.status)
        // A late message from the interrupted sentence changes nothing.
        player.onDone(checkNotNull(old).first)
        runCurrent()
        assertEquals("One.", player.sentence())

        player.play()
        assertEquals("One.", engine.waiting.single().second)
    }

    @Test
    fun `skips forwards and back past the place it started`() = runTest {
        val player = player()
        player.start(book, source(listOf("One.", "Two."), before = listOf("Zero.")))
        runCurrent()
        engine.begin()
        player.next()
        runCurrent()
        assertEquals("Two.", engine.waiting.single().second)
        player.previous()
        runCurrent()
        player.previous()
        runCurrent()
        assertEquals("Zero.", engine.waiting.single().second)
        player.previous()
        runCurrent()
        assertEquals("Zero.", engine.waiting.single().second)
    }

    @Test
    fun `a new speed starts the same sentence again`() = runTest {
        val player = player()
        player.start(book, source(listOf("One.", "Two.")))
        runCurrent()
        engine.begin()
        runCurrent()
        settings.value = SpeechSettings(speed = 2f)
        runCurrent()
        assertEquals(2f, engine.settings?.speed)
        assertEquals("One.", engine.waiting.single().second)
    }

    @Test
    fun `the sleep timer pauses`() = runTest {
        val player = player()
        player.start(book, source(listOf("One.", "Two.")))
        runCurrent()
        player.sleepAfter(5)
        advanceTimeBy(4 * 60_000)
        runCurrent()
        assertEquals(SpeechStatus.PLAYING, player.state.value?.status)
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(SpeechStatus.PAUSED, player.state.value?.status)
        assertNull(player.state.value?.sleepAt)
    }

    @Test
    fun `says why it can't read`() = runTest {
        val player = player()
        player.start(book, source())
        runCurrent()
        assertEquals(SpeechProblem.NO_TEXT, player.problem.value)

        engine.problem = SpeechProblem.NO_VOICE
        val source = source(listOf("One."))
        player.start(book, source)
        runCurrent()
        assertEquals(SpeechProblem.NO_VOICE, player.problem.value)
        assertNull(player.state.value)
        assertTrue(source.isClosed)
    }

    private class FakeSource(parts: List<List<String>>, before: List<String>) : SpeechSource {
        private val after = ArrayDeque(parts)
        private val earlier = ArrayDeque(before)
        var isClosed = false

        override suspend fun next() = after.removeFirstOrNull()?.map { Sentence(it) }
        override suspend fun previous() = earlier.removeLastOrNull()?.let { listOf(Sentence(it)) }
        override suspend fun close() {
            isClosed = true
        }
    }

    private class FakeEngine : SpeechEngine {
        val waiting = ArrayDeque<Pair<String, String>>()
        var speaking: Pair<String, String>? = null
        var settings: SpeechSettings? = null
        var problem: SpeechProblem? = null
        private var listener: SpeechEngine.Listener? = null

        override suspend fun prepare(language: String?, settings: SpeechSettings, listener: SpeechEngine.Listener): SpeechProblem? {
            this.settings = settings
            this.listener = listener
            return problem
        }

        override fun speak(id: String, text: String, now: Boolean) {
            if (now) waiting.clear()
            waiting += id to text
        }

        fun begin() {
            speaking = waiting.removeFirst()
            listener?.onStart(checkNotNull(speaking).first)
        }

        fun end() {
            listener?.onDone(checkNotNull(speaking).first)
        }

        override fun stop() = waiting.clear()
        override fun close() = Unit
    }
}
