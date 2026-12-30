package app.shelflink.reader.books

import app.shelflink.reader.catalog.DownloadRequest
import app.shelflink.reader.catalog.Http
import app.shelflink.reader.catalog.HttpResponse
import app.shelflink.reader.catalog.HttpStatusException
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Files that are caught in the browser or downloaded from a catalog. */
class DownloadsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val book = Book("id", "Alice", format = BookFormat.EPUB, addedAt = 1)
    private val imported = mutableListOf<Triple<String, String, String?>>()

    private fun TestScope.downloads(result: ImportResult = ImportResult.Added(book)) =
        Downloads(this, NoHttp, folder.root) { file, name, source ->
            imported += Triple(file.readText(), name, source)
            result
        }

    @Test
    fun `a caught file goes to the shelf`() = runTest {
        val downloads = downloads()
        val canFinish = CompletableDeferred<Unit>()
        downloads.start("blob:1", "Alice", "https://shop.example/alice") { file, onProgress ->
            file.writeText("the book")
            onProgress(0.5f)
            canFinish.await()
        }
        runCurrent()
        assertEquals(DownloadState.Running(0.5f), downloads.items.value.single().state)

        canFinish.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(Triple("the book", "Alice", "https://shop.example/alice")), imported)
        assertEquals(DownloadItem("blob:1", "Alice", DownloadState.Done("id")), downloads.items.value.single())
        assertTrue("The temporary file is deleted", folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `every problem has its own message`() = runTest {
        val problems = mapOf(
            ImportResult.Locked to DownloadProblem.LOCKED,
            ImportResult.Unsupported to DownloadProblem.NOT_A_BOOK,
            ImportResult.Unreadable to DownloadProblem.UNREADABLE,
            ImportResult.StorageProblem to DownloadProblem.STORAGE,
        )
        for ((result, problem) in problems) {
            val downloads = downloads(result)
            downloads.start("1", "Book") { file, _ -> file.writeText("x") }
            testScheduler.advanceUntilIdle()
            assertEquals(DownloadState.Failed(problem), downloads.items.value.single().state)
        }
    }

    @Test
    fun `tells a refused download from a lost connection`() = runTest {
        val downloads = downloads()
        downloads.start("refused", "Book") { _, _ -> throw HttpStatusException(403) }
        downloads.start("offline", "Book") { _, _ -> throw IOException() }
        testScheduler.advanceUntilIdle()
        assertEquals(
            listOf(DownloadProblem.REFUSED, DownloadProblem.NETWORK).map { DownloadState.Failed(it) },
            downloads.items.value.map { it.state },
        )
    }

    @Test
    fun `tapping twice downloads once, and cancelling removes it`() = runTest {
        val downloads = downloads()
        var fetched = 0
        repeat(2) {
            downloads.start("1", "Book") { _, _ ->
                fetched++
                CompletableDeferred<Unit>().await()
            }
        }
        runCurrent()
        assertEquals(1, fetched)
        downloads.cancel("1")
        testScheduler.advanceUntilIdle()
        assertTrue(downloads.items.value.isEmpty())
        assertTrue(imported.isEmpty())
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `an already owned book is found again`() = runTest {
        val downloads = downloads(ImportResult.AlreadyAdded(book))
        downloads.start("1", "Book") { file, _ -> file.writeText("x") }
        testScheduler.advanceUntilIdle()
        assertEquals(DownloadState.Done("id", wasOnShelf = true), downloads.items.value.single().state)
        downloads.dismiss("1")
        assertTrue(downloads.items.value.isEmpty())
    }

    private suspend fun fetched(answer: () -> String, throughPage: suspend (File) -> Unit): String {
        val http = object : Http by NoHttp {
            override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) = target.writeText(answer())
        }
        val file = folder.newFile()
        Downloads(CoroutineScope(Job()), http, folder.root) { _, _, _ -> error("Not used") }
            .fetch(DownloadRequest("https://shop.example/book"), file, throughPage) { }
        return file.readText()
    }

    @Test
    fun `a file that only the browser gets is fetched through the page`() = runTest {
        val book: suspend (File) -> Unit = { it.writeText("the book") }
        assertEquals("the book", fetched({ throw HttpStatusException(403) }, book))
        assertEquals("the book", fetched({ "\n<!DOCTYPE html><title>Are you human?" }, book))
        assertEquals("nothing more is asked after a real file", "PK", fetched({ "PK" }) { error("Not needed") })
    }

    @Test
    fun `the first answer counts if the page can't get the file either`() = runTest {
        val nothing: suspend (File) -> Unit = { throw IOException() }
        assertEquals("<html>Sign in", fetched({ "<html>Sign in" }, nothing))
        val problem = runCatching { fetched({ throw HttpStatusException(403) }, nothing) }.exceptionOrNull()
        assertEquals(403, (problem as HttpStatusException).status)
    }

    private object NoHttp : Http {
        override suspend fun get(url: String): HttpResponse = error("Not used")
        override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) = error("Not used")
    }
}
