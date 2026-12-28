package app.shelflink.reader.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { File(folder.root, "library") }

    @Test
    fun `starts empty`() = runTest {
        assertEquals(emptyList<Book>(), BookStore(dir).load())
    }

    @Test
    fun `books and their files are still there after a restart`() = runTest {
        val cover = byteArrayOf(1, 2, 3)
        BookStore(dir).add(book("a"), file("text"), cover)

        val restarted = BookStore(dir)
        assertEquals(listOf(book("a")), restarted.load())
        assertEquals("text", restarted.bookFile(book("a")).readText())
        assertArrayEquals(cover, restarted.coverFile(book("a")).readBytes())
    }

    @Test
    fun `the reading position and bookmarks are saved`() = runTest {
        val bookmark = Bookmark(locator = "{}", chapter = "One", progress = 0.2, createdAt = 5)
        val store = BookStore(dir)
        store.add(book("a"), file(), cover = null)
        store.update("a") { it.copy(locator = "{}", progress = 0.4, bookmarks = listOf(bookmark)) }

        val saved = BookStore(dir).get("a")
        assertEquals(0.4, saved?.progress)
        assertEquals(listOf(bookmark), saved?.bookmarks)
    }

    @Test
    fun `updating one book leaves the others alone`() = runTest {
        val store = BookStore(dir)
        store.add(book("a"), file(), cover = null)
        store.add(book("b"), file(), cover = null)
        store.update("a") { it.copy(progress = 1.0) }

        assertEquals(book("b"), store.get("b"))
    }

    @Test
    fun `changes made at the same time are all kept`() = runTest {
        val store = BookStore(dir)
        store.add(book("a"), file(), cover = null)
        val jobs = List(20) { n ->
            launch {
                store.update("a") {
                    it.copy(bookmarks = it.bookmarks + Bookmark("$n", createdAt = 0))
                }
            }
        }
        jobs.forEach { it.join() }

        assertEquals(20, store.get("a")?.bookmarks?.size)
    }

    @Test
    fun `removing a book deletes its files`() = runTest {
        val store = BookStore(dir)
        store.add(book("a"), file(), cover = byteArrayOf(1))
        store.remove("a")

        assertEquals(emptyList<Book>(), BookStore(dir).load())
        assertFalse(store.bookFile(book("a")).exists())
        assertFalse(store.coverFile(book("a")).exists())
    }

    @Test
    fun `a damaged index is kept aside`() = runTest {
        dir.mkdirs()
        File(dir, "books.json").writeText("[{ damaged")

        assertEquals(emptyList<Book>(), BookStore(dir).load())
        assertTrue(File(dir, "books.damaged.json").readText().contains("damaged"))
    }

    private fun file(content: String = "x"): File =
        folder.newFile().apply { writeText(content) }

    private fun book(id: String) =
        Book(id = id, title = "Book $id", format = BookFormat.EPUB, addedAt = 1)
}
