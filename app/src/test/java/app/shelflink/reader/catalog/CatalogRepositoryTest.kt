package app.shelflink.reader.catalog

import app.shelflink.reader.data.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val home = "https://www.gutenberg.org/ebooks.opds/"
    private val webPage = "<html><head></head><body>Welcome</body></html>".toByteArray()

    @Test
    fun `finds the catalog when only the website's address is typed`() = runTest {
        val site = FakeHttp(
            "https://gutenberg.org" to HttpResponse("https://www.gutenberg.org/", 200, webPage),
            home to HttpResponse(home, 200, sample("gutenberg-home.xml")),
        )
        assertEquals(
            FindResult.Found(Library("Project Gutenberg", home, website = "https://www.gutenberg.org/")),
            find(site, "gutenberg.org"),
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
        assertEquals(
            FindResult.Found(Library("Project Gutenberg", place, website = "https://a.org/")),
            find(site, "a.org"),
        )
    }

    @Test
    fun `falls back to an insecure address for a home server`() = runTest {
        val url = "http://192.168.1.20:8083/opds"
        val site = FakeHttp(url to HttpResponse(url, 200, sample("gutenberg-home.xml")))
        assertTrue(find(site, "192.168.1.20:8083/opds") is FindResult.Found)
    }

    @Test
    fun `a site without a catalog is added as a website`() = runTest {
        val site = FakeHttp(
            "https://plain.org" to HttpResponse("https://plain.org/", 200, webPage),
            "https://private.org" to HttpResponse("https://private.org/", 200, "<form><input name='p' type='password'></form>".toByteArray()),
            "https://private.org/opds" to HttpResponse("https://private.org/opds", 401, ByteArray(0)),
            // Like Standard Ebooks: the site is for everyone, and only its catalog is for members.
            "https://public.org" to HttpResponse("https://public.org/", 200, webPage),
            "https://public.org/opds" to HttpResponse("https://public.org/opds", 401, ByteArray(0)),
        )
        assertEquals(
            FindResult.Website(Library("plain.org", "https://plain.org/", LibraryKind.WEBSITE)),
            find(site, "plain.org"),
        )
        assertEquals(
            FindResult.Website(Library("public.org", "https://public.org/", LibraryKind.WEBSITE)),
            find(site, "public.org"),
        )
        assertEquals(
            FindResult.NeedsSignIn(Library("private.org", "https://private.org/opds", website = "https://private.org/")),
            find(site, "private.org"),
        )
        assertEquals(FindResult.Unreachable, find(site, "offline.org"))
        assertEquals(FindResult.InvalidAddress, find(site, "not an address"))
    }

    @Test
    fun `the exact address of a private catalog isn't swapped for a public one`() = runTest {
        val site = FakeHttp(
            "https://home.org/mine/opds" to HttpResponse("https://home.org/mine/opds", 401, ByteArray(0)),
            "https://home.org/opds" to HttpResponse("https://home.org/opds", 200, sample("gutenberg-home.xml")),
        )
        assertEquals(
            FindResult.NeedsSignIn(Library("home.org", "https://home.org/mine/opds", website = "https://home.org/")),
            find(site, "home.org/mine/opds"),
        )
    }

    @Test
    fun `searches Project Gutenberg even though its search file is missing`() = runTest {
        val search = Search.Description("https://www.gutenberg.org/catalog/osd-books.xml")
        assertEquals(
            "https://www.gutenberg.org/ebooks/search.opds/?query=alice",
            repository(FakeHttp()).searchUrl(search, "alice"),
        )
    }

    @Test
    fun `collects the downloads from a book's editions`() = runTest {
        val site = FakeHttp(
            "https://a.org/1" to HttpResponse("https://a.org/1", 200, sample("openlibrary-edition.json")),
            "https://a.org/2" to HttpResponse("https://a.org/2", 200, sample("archive-edition.json")),
        )
        val book = CatalogBook("Alice", details = listOf("https://a.org/1", "https://a.org/2", "https://a.org/gone"))
        val complete = repository(site).details(book).toList().last()
        assertEquals(listOf(BookFormat.EPUB, BookFormat.PDF), complete.downloads.map { it.format })
    }

    @Test
    fun `says when a book's editions can't be loaded`() = runTest {
        val book = CatalogBook("Alice", details = listOf("https://a.org/1"))
        assertEquals(emptyList<CatalogBook>(), repository(FakeHttp()).details(book).toList())
    }

    @Test
    fun `a website keeps its name, without the slogan`() = runTest {
        val page = "<html><head><title>Read for free | Corner Books</title></head></html>".toByteArray()
        val site = FakeHttp("https://cornerbooks.org" to HttpResponse("https://cornerbooks.org/", 200, page))
        val found = find(site, "cornerbooks.org") as FindResult.Website
        assertEquals("Corner Books", found.library.title)
    }

    @Test
    fun `a site that refuses the app still opens as a website`() = runTest {
        val site = FakeHttp("https://shy.org" to HttpResponse("https://shy.org/", 403, ByteArray(0)))
        assertTrue(find(site, "shy.org") is FindResult.Website)
    }

    @Test
    fun `a page that was seen before is shown at once, and then renewed`() = runTest {
        val site = FakeHttp(home to HttpResponse(home, 200, sample("gutenberg-home.xml")))
        var time = 0L
        val catalogs = CatalogRepository(site, backgroundScope, PageCache(folder.root) { time }) { time }
        catalogs.page(home)
        assertEquals(listOf(PageState.CURRENT), catalogs.states())
        assertEquals("a fresh page isn't loaded again", 1, site.requests)

        time += 60 * 60_000
        assertEquals(listOf(PageState.REFRESHING, PageState.CURRENT), catalogs.states())
        assertEquals(2, site.requests)
    }

    @Test
    fun `a saved page is still there after a restart without a connection`() = runTest {
        val site = FakeHttp(home to HttpResponse(home, 200, sample("gutenberg-home.xml")))
        var time = 0L
        // Saves at once, because the app doesn't wait for that before it shows a page.
        CatalogRepository(site, backgroundScope, PageCache(folder.root) { time }, UnconfinedTestDispatcher(testScheduler)) { time }.page(home)

        time += 60 * 60_000
        val restarted = CatalogRepository(FakeHttp(), backgroundScope, PageCache(folder.root) { time }) { time }
        assertEquals(listOf(PageState.REFRESHING, PageState.OFFLINE), restarted.states())
    }

    private suspend fun CatalogRepository.states() = pages(home).toList().map { (it as PageResult.Success).state }

    /** Finding a catalog has a time limit, and the test's simulated clock would skip past it. */
    private suspend fun TestScope.find(site: Http, address: String) =
        withContext(Dispatchers.Default) { repository(site).find(address) }

    private fun TestScope.repository(http: Http) = CatalogRepository(http, backgroundScope)

    /** Knows only the given addresses. Everything else on their sites is missing, and other sites are offline. */
    private class FakeHttp(vararg pages: Pair<String, HttpResponse>) : Http {
        private val pages = pages.toMap()
        private val sites = (pages.map { it.first } + pages.map { it.second.url }).map(::site).toSet()

        var requests = 0

        override suspend fun get(url: String): HttpResponse {
            requests++
            return pages[url]
                ?: if (site(url) in sites) HttpResponse(url, 404, ByteArray(0)) else throw IOException("Offline")
        }

        override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) =
            throw IOException("Not used")

        private fun site(url: String) = url.split('/').take(3).joinToString("/")
    }
}
