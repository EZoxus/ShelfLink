package app.shelflink.reader.catalog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "libraries.json") }
    private val mine = Library("Mine", "https://a.org/opds")

    @Test
    fun `starts with a few libraries`() = runTest {
        assertEquals(LibraryStore.STARTERS, LibraryStore(file).load())
    }

    @Test
    fun `added and removed libraries stay that way after a restart`() = runTest {
        val store = LibraryStore(file)
        store.add(mine)
        store.remove(LibraryStore.STARTERS.first())
        assertEquals(LibraryStore.STARTERS.drop(1) + mine, LibraryStore(file).load())
    }

    @Test
    fun `the same library is only added once`() = runTest {
        val store = LibraryStore(file)
        store.add(mine)
        store.add(mine.copy(title = "Again"))
        assertEquals(LibraryStore.STARTERS + mine, store.load())
    }
}
