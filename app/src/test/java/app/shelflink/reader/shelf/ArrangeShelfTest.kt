package app.shelflink.reader.shelf

import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookCollection
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.ShelfSettings
import app.shelflink.reader.data.ShelfSort
import org.junit.Assert.assertEquals
import org.junit.Test

class ArrangeShelfTest {

    private val books = listOf(
        Book("alice", "Alice", "Lewis Carroll", BookFormat.EPUB, addedAt = 1, lastOpenedAt = 50, progress = 0.5),
        Book("time", "The Time Machine", "Wells, H. G.", BookFormat.EPUB, addedAt = 2, finishedAt = 9, progress = 0.1, isFavourite = true),
        Book("manual", "Manual", null, BookFormat.PDF, addedAt = 3),
    )
    private val collections = listOf(BookCollection("c", "Holiday", setOf("manual", "gone")))

    private fun ids(
        filter: ShelfFilter = ShelfFilter.All,
        words: String = "",
        settings: ShelfSettings = ShelfSettings(),
    ) = arrangeShelf(books, collections, filter, words, settings).map { it.id }

    @Test
    fun `sorts in every way`() {
        assertEquals(listOf("alice", "manual", "time"), ids())
        assertEquals(listOf("manual", "time", "alice"), ids(settings = ShelfSettings(sort = ShelfSort.ADDED)))
        assertEquals(listOf("alice", "manual", "time"), ids(settings = ShelfSettings(sort = ShelfSort.TITLE)))
        assertEquals(listOf("alice", "time", "manual"), ids(settings = ShelfSettings(sort = ShelfSort.AUTHOR)))
        assertEquals(listOf("time", "alice", "manual"), ids(settings = ShelfSettings(sort = ShelfSort.PROGRESS)))
        assertEquals(listOf("time", "manual", "alice"), ids(settings = ShelfSettings(reversed = true)))
    }

    @Test
    fun `shows only the books that were asked for`() {
        assertEquals(listOf("alice"), ids(ShelfFilter.Reading))
        assertEquals(listOf("manual"), ids(ShelfFilter.Unread))
        assertEquals(listOf("time"), ids(ShelfFilter.Finished))
        assertEquals(listOf("time"), ids(ShelfFilter.Favourites))
        assertEquals(listOf("manual"), ids(ShelfFilter.InCollection("c")))
        assertEquals(emptyList<String>(), ids(ShelfFilter.InCollection("removed")))
        assertEquals(listOf("time"), ids(words = " wells"))
        assertEquals(listOf("alice"), ids(words = "ALI"))
    }

    private fun part(id: String, title: String, series: String?, number: Double?, finished: Boolean = false) = Book(
        id, title, "A. Writer", BookFormat.EPUB, addedAt = 1, series = series, seriesNumber = number, finishedAt = if (finished) 5 else null,
    )

    private val saga = listOf(
        part("three", "Winter", "The Saga", 3.0),
        part("other", "Alone", "Only One Here", 1.0),
        part("one", "Spring", "the saga ", 1.0, finished = true),
        part("extra", "Aside", "The Saga", null),
        part("two", "Autumn", "The Saga", 2.0),
    )

    @Test
    fun `the books of a series stand together in their order`() {
        val shelf = stackSeries(saga)
        assertEquals(listOf(listOf("one", "two", "three", "extra"), listOf("other")), shelf.map { stack -> stack.books.map { it.id } })
        assertEquals("the next one to read is on top", "two", shelf[0].book.id)
        assertEquals(listOf(true, false), shelf.map { it.isStack })
    }

    @Test
    fun `an open series keeps its order however the shelf is sorted`() {
        val settings = ShelfSettings(sort = ShelfSort.TITLE, reversed = true)
        val shown = arrangeShelf(saga, emptyList(), ShelfFilter.InSeries("The Saga"), "", settings)
        assertEquals(listOf("one", "two", "three", "extra"), shown.map { it.id })
        assertEquals(4, arrangeShelf(saga, emptyList(), ShelfFilter.All, "saga", settings).size)
    }
}
