package app.shelflink.reader.reading

import app.shelflink.reader.data.PageBox
import app.shelflink.reader.speech.splitSentences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Searching and selecting on the pages of a PDF. */
class TextTest {

    @Test
    fun `finds words with any case, accents and kind of quotes`() {
        val text = "Café Noir. The CAFE’s door\nwas open."
        assertEquals(listOf(0..3, 15..18), text.findAll("cafe"))
        assertEquals(listOf(15..20), text.findAll("cafe's"))
        assertEquals(listOf(22..29), text.findAll("door was"))
        assertEquals(listOf(14..17), "İstanbul Işık sıcak".findAll("sica"))
        assertEquals(emptyList<IntRange>(), text.findAll("  "))
        assertEquals(emptyList<IntRange>(), text.findAll("tea"))
    }

    @Test
    fun `shows whole words around a search result`() {
        assertEquals("…brown fox", "the quick brown fox".lastWords(12))
        assertEquals("…brown fox", "the quick brown fox".lastWords(9))
        assertEquals("brown fox", " brown fox".lastWords(12))
        assertEquals("the quick…", "the quick brown fox".firstWords(12))
        assertEquals("the quick…", "the quick brown fox".firstWords(9))
        assertEquals("the quick", "the quick ".firstWords(12))
    }

    // Two lines of five letters. Each letter is a tenth of the page wide.
    private val page = PageText(
        "ab cd\nefghi",
        "ab cd\nefghi".mapIndexed { index, letter ->
            val row = if (index < 5) 0 else 1
            val column = if (index < 5) index else index - 6
            if (letter.isWhitespace()) null else PageBox(column * 0.1f, row * 0.1f, (column + 1) * 0.1f, row * 0.1f + 0.08f)
        },
    )

    @Test
    fun `marks one box on each line`() {
        val lines = page.lines(0..7)
        assertEquals(2, lines.size)
        assertEquals(0f, lines[0].left, 0.001f)
        assertEquals(0.5f, lines[0].right, 0.001f)
        assertEquals(0.2f, lines[1].right, 0.001f)
        assertEquals(emptyList<PageBox>(), page.lines(2..2))
    }

    @Test
    fun `finds the word under a finger`() {
        assertEquals(3, page.letterAt(0.35f, 0.04f))
        assertEquals(3..4, page.wordAt(3))
        assertEquals(6..10, page.wordAt(8))
        // Between the words, the closest one counts. Far away from the text, nothing does.
        assertEquals(1, page.letterAt(0.22f, 0.04f))
        assertNull(page.letterAt(0.9f, 0.9f))
    }

    @Test
    fun `splits a page into sentences`() {
        val text = "It was late. “Who’s there?” she asked.\n * * * \nNobody answered"
        assertEquals(
            listOf("It was late.", "Nobody answered"),
            splitSentences(text, "en").map { text.substring(it) }.let { listOf(it.first(), it.last()) },
        )
    }
}
