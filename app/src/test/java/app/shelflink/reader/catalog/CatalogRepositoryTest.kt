package app.shelflink.reader.catalog

import app.shelflink.reader.data.BookFormat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class CatalogRepositoryTest {

    private val home = "https://www.gutenberg.org/ebooks.opds/"
    private val webPage = "<html><head></head><body>Welcome</body></html>".toByteArray()

    @Test
    fun `finds the catalog when only the website's address is typed`() = runTest {
        val site = FakeHttp(
            "https://gutenberg.org" to HttpResponse("https://www.gutenberg.org/", 200, webPage),
            home to HttpResponse(home, 200, sample("gutenberg-home.xml")),
        )
        assertEquals(
            FindResult.Found(Library("Project Gutenberg", home)),
            CatalogRepository(site).find("gutenberg.org"),
        )
    }

    @Test
    fun `finds a catalog that the web page announces`() = runTest {
        val page = """<html><head><link rel="alternate" type="application/atom+xml;profile=opds-catalog"
            href="/hidden/place"></head></html>""".toByteArray()
        val place = "https://a.org/hidden/place"
        val site = FakeHttp(
            "https://a.org" to HttpResponse("https://a.org/", 200, page),
            place to HttpResponse(place, 200, sample("gutenberg-home.xml")),
        )
        assertEquals(FindResult.Found(Library("Project Gutenberg", place)), CatalogRepository(site).find("a.org"))
    }

    @Test
    fun `falls back to an insecure address for a home server`() = runTest {
        val url = "http://192.168.1.20:8083/opds"
        val site = FakeHttp(url to HttpResponse(url, 200, sample("gutenberg-home.xml")))
        assertTrue(CatalogRepository(site).find("192.168.1.20:8083/opds") is FindResult.Found)
    }

    @Test
    fun `says why a library could not be added`() = runTest {
        val site = FakeHttp(
            "https://plain.org" to HttpResponse("https://plain.org/", 200, webPage),
            "https://private.org" to HttpResponse("https://private.org/", 200, webPage),
            "https://private.org/opds" to HttpResponse("https://private.org/opds", 401, ByteArray(0)),
        )
        val catalogs = CatalogRepository(site)
        assertEquals(FindResult.NoCatalog, catalogs.find("plain.org"))
        assertEquals(FindResult.NeedsSignIn, catalogs.find("private.org"))
        assertEquals(FindResult.Unreachable, catalogs.find("offline.org"))
        assertEquals(FindResult.InvalidAddress, catalogs.find("not an address"))
    }

    @Test
    fun `searches Project Gutenberg even though its search file is missing`() = runTest {
        val results = "https://www.gutenberg.org/ebooks/search.opds/?query=alice"
        val site = FakeHttp(results to HttpResponse(results, 200, sample("gutenberg-search.xml")))
        val search = Search.Description("https://www.gutenberg.org/catalog/osd-books.xml")
        assertTrue(CatalogRepository(site).search(search, "alice") is PageResult.Success)
    }

    @Test
    fun `collects the downloads from a book's editions`() = runTest {
        val site = FakeHttp(
            "https://a.org/1" to HttpResponse("https://a.org/1", 200, sample("openlibrary-edition.json")),
            "https://a.org/2" to HttpResponse("https://a.org/2", 200, sample("archive-edition.json")),
        )
        val book = CatalogBook("Alice", details = listOf("https://a.org/1", "https://a.org/2", "https://a.org/gone"))
        val complete = CatalogRepository(site).details(book)!!
        assertEquals(listOf(BookFormat.EPUB, BookFormat.PDF), complete.downloads.map { it.format })
    }

    @Test
    fun `says when a book's editions can't be loaded`() = runTest {
        val book = CatalogBook("Alice", details = listOf("https://a.org/1"))
        assertNull(CatalogRepository(FakeHttp()).details(book))
    }

    /** Knows only the given addresses. Everything else on their sites is missing, and other sites are offline. */
    private class FakeHttp(vararg pages: Pair<String, HttpResponse>) : Http {
        private val pages = pages.toMap()
        private val sites = (pages.map { it.first } + pages.map { it.second.url }).map(::site).toSet()

        override suspend fun get(url: String): HttpResponse = pages[url]
            ?: if (site(url) in sites) HttpResponse(url, 404, ByteArray(0)) else throw IOException("Offline")

        override suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit) =
            throw IOException("Not used")

        private fun site(url: String) = url.split('/').take(3).joinToString("/")
    }
}
