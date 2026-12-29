package app.shelflink.reader.data

import app.shelflink.reader.catalog.Library
import app.shelflink.reader.catalog.LibraryKind
import app.shelflink.reader.catalog.LibraryStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

/** Notes, collections, statistics and backups. */
class ShelfDataTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val today = LocalDate.of(2026, 12, 28)

    /** Everything that one phone keeps. */
    private inner class PhoneData(name: String) {
        val dir = File(folder.root, name).apply { mkdirs() }
        val books = BookStore(File(dir, "library"))
        val notes = NoteStore(File(dir, "notes"))
        val collections = CollectionStore(File(dir, "collections.json"))
        val log = ReadingLogStore(File(dir, "log.json"))
        val libraries = LibraryStore(File(dir, "libraries.json"))
        val backup = Backup(books, notes, collections, log, libraries, dir)
    }

    @Test
    fun `a shelf saved by the first versions still opens`() = runTest {
        val dir = File(folder.root, "library").apply { mkdirs() }
        File(dir, "books.json").writeText(
            """[{"id":"a","title":"Alice","author":"Lewis Carroll","format":"EPUB","hasCover":true,"addedAt":5,"lastOpenedAt":9,
            "locator":"{\"href\":\"one.xhtml\"}","progress":0.25,"bookmarks":[{"locator":"{}","chapter":"One","progress":0.1,"createdAt":7}]}]"""
        )
        val book = BookStore(dir).load().single()
        assertEquals("""{"href":"one.xhtml"}""", book.locator)
        assertEquals(0.25, book.progress)
        assertEquals("One", book.bookmarks.single().chapter)
        assertFalse(book.isFinished)
    }

    @Test
    fun `notes are saved for each book, in the order of the book`() = runTest {
        val dir = folder.newFolder()
        NoteStore(dir).apply {
            save("a", note("late", 0.8))
            save("a", note("early", 0.2))
            save("b", note("other", 0.5))
            save("a", note("late", 0.8).copy(text = "Changed", color = NoteColor.BLUE))
        }
        val restarted = NoteStore(dir)
        assertEquals(listOf("early", "late"), restarted.notes("a").value.map { it.id })
        assertEquals("Changed", restarted.notes("a").value[1].text)

        restarted.remove("a", "early")
        restarted.removeBook("b")
        assertEquals(1, NoteStore(dir).notes("a").value.size)
        assertEquals(0, NoteStore(dir).notes("b").value.size)
    }

    @Test
    fun `notes are written as Markdown`() {
        val book = book("a").copy(title = "Alice", author = "Lewis Carroll")
        val notes = listOf(
            note("1", 0.1).copy(quote = "Down the hole", text = "The start", chapter = "One"),
            note("2", 0.2).copy(quote = "Curiouser", chapter = "One"),
            note("3", 0.3).copy(quote = null, text = "Look at this again", page = 12),
        )
        assertEquals(
            """
            # Alice
            *Lewis Carroll*

            ## One

            > Down the hole

            The start

            > Curiouser

            **Page 12**
            Look at this again

            """.trimIndent(),
            notesAsMarkdown(book, notes),
        )
    }

    @Test
    fun `collections keep their books after a restart`() = runTest {
        val file = File(folder.root, "collections.json")
        val store = CollectionStore(file)
        val holiday = store.create("Holiday")
        assertEquals(holiday, store.create(" holiday "))
        store.setMember(holiday.id, "a", true)
        store.setMember(holiday.id, "b", true)
        store.setMember(holiday.id, "a", false)
        store.rename(holiday.id, "Summer")
        assertEquals(listOf(BookCollection(holiday.id, "Summer", setOf("b"))), CollectionStore(file).load())

        store.removeBook("b")
        assertTrue(store.load().single().books.isEmpty())
    }

    @Test
    fun `days in a row are counted, and today isn't over yet`() {
        var log = ReadingLog()
        for (ago in listOf(1L, 2L, 3L, 5L)) log = log.plus(today.minusDays(ago), "a", 600)
        assertEquals(3, log.streak(today))
        assertEquals(4, log.plus(today, "b", 60).streak(today))
        assertEquals(2400, log.totalSeconds)
        assertEquals(60, log.plus(today, "b", 60).secondsIn("b"))
    }

    @Test
    fun `reading time is added up and saved`() = runTest {
        val file = File(folder.root, "log.json")
        ReadingLogStore(file).apply {
            add("a", 30, today)
            add("a", 45, today)
            add("a", 0, today.minusDays(1))
        }
        assertEquals(ReadingLog(mapOf("2026-12-28" to mapOf("a" to 75))), ReadingLogStore(file).load())
    }

    @Test
    fun `a phone that was put down doesn't count as reading`() {
        val timer = ReadingTimer(longestPause = 60_000)
        timer.start(0)
        timer.activity(20_500)
        timer.activity(3_600_000)
        assertEquals(80, timer.takeSeconds())
        // The half second isn't lost.
        timer.stop(3_600_500)
        assertEquals(1, timer.takeSeconds())
        timer.activity(9_000_000)
        assertEquals(0, timer.takeSeconds())
    }

    @Test
    fun `the time left follows the reader's own speed`() {
        assertNull(book("a").secondsLeft(0.5))
        val measured = book("a").copy(measuredProgress = 0.1, measuredSeconds = 600)
        assertEquals(3000, measured.secondsLeft(0.5))
    }

    @Test
    fun `a backup brings everything back on a new phone`() = runTest {
        val old = PhoneData("old")
        val book = book(ID).copy(progress = 0.4, isFavourite = true, bookmarks = listOf(Bookmark("{}", createdAt = 1)))
        old.books.add(book, folder.newFile().apply { writeText("text") }, cover = byteArrayOf(1, 2))
        old.notes.save(ID, note("n", 0.3))
        old.collections.setMember(old.collections.create("Holiday").id, ID, true)
        old.log.add(ID, 90, today)
        old.libraries.add(Library("Mine", "https://my.example/opds"))
        old.libraries.add(Library("Shop", "https://shop.example/", LibraryKind.WEBSITE))
        val file = ByteArrayOutputStream().also { old.backup.save(it) }.toByteArray()

        val new = PhoneData("new")
        assertEquals(1, new.backup.restore(ByteArrayInputStream(file)))
        assertEquals(book, new.books.get(ID))
        assertEquals("text", new.books.bookFile(book).readText())
        assertEquals(2, new.books.coverFile(book).length())
        assertEquals("n", new.notes.notes(ID).value.single().id)
        assertEquals(setOf(ID), new.collections.load().single().books)
        assertEquals(90, new.log.load().totalSeconds)
        assertTrue(new.libraries.load().map { it.url }.containsAll(listOf("https://my.example/opds", "https://shop.example/")))

        // Restoring again adds nothing twice, and keeps what was read since.
        new.books.update(ID) { it.copy(progress = 0.9) }
        assertEquals(0, new.backup.restore(ByteArrayInputStream(file)))
        assertEquals(0.9, new.books.get(ID)?.progress)
        assertEquals(90, new.log.load().totalSeconds)
        assertEquals(1, new.notes.notes(ID).value.size)
    }

    @Test
    fun `a file that isn't a backup changes nothing`() {
        val phone = PhoneData("phone")
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use {
            it.putNextEntry(ZipEntry("../../evil.epub"))
            it.write(1)
        }
        assertThrows(IOException::class.java) { runBlocking { phone.backup.restore(ByteArrayInputStream(zip.toByteArray())) } }
        assertFalse(File(folder.root, "evil.epub").exists())
        assertFalse(File(folder.root.parentFile, "evil.epub").exists())
    }

    private fun note(id: String, progress: Double) = Note(id, "{}", quote = "Words", progress = progress, createdAt = 1)

    private fun book(id: String) = Book(id = id, title = "Book", format = BookFormat.EPUB, addedAt = 1)

    private companion object {
        val ID = "ab".repeat(32)
    }
}
