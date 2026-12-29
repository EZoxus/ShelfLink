package app.shelflink.reader.catalog

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Downloads that are caught in the browser have to look like the browser's own. */
class OkHttpTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val shop = MockWebServer()
    private val storage = MockWebServer()

    @Before
    fun start() {
        shop.start()
        storage.start()
    }

    @After
    fun stop() {
        shop.close()
        storage.close()
    }

    @Test
    fun `a caught download sends the browser's cookies, name and page`() = runTest {
        shop.enqueue(MockResponse(body = "book"))
        val target = folder.newFile()
        val progress = mutableListOf<Float?>()
        OkHttp(createHttpClient()).download(
            DownloadRequest(shop.url("/a.epub").toString(), "Browser", "https://shop.org/a") { "member=yes" },
            target,
            progress::add,
        )
        assertEquals("book", target.readText())
        assertEquals(1f, progress.last())
        val headers = shop.takeRequest().headers
        assertEquals("member=yes", headers["Cookie"])
        assertEquals("Browser", headers["User-Agent"])
        assertEquals("https://shop.org/a", headers["Referer"])
    }

    @Test
    fun `connecting ahead of time lets the next request use the same connection`() = runTest {
        shop.enqueue(MockResponse())
        shop.enqueue(MockResponse(body = "page"))
        val http = OkHttp(createHttpClient())
        http.connect(shop.url("/").toString())
        // Connected already, so this sends nothing.
        http.connect(shop.url("/").toString())
        assertEquals("page", http.get(shop.url("/").toString()).body.decodeToString())
        assertEquals("HEAD", shop.takeRequest().method)
        assertEquals("GET", shop.takeRequest().method)
        assertEquals(2, shop.requestCount)
    }

    @Test
    fun `cookies and passwords don't follow a redirect to another server`() = runTest {
        val file = storage.url("/file")
        shop.enqueue(MockResponse.Builder().code(302).setHeader("Location", file.toString()).build())
        storage.enqueue(MockResponse(body = "book"))
        val shopPort = shop.port
        val client = createHttpClient { if (it.port == shopPort) "Basic secret" else null }
        OkHttp(client).download(
            DownloadRequest(shop.url("/a.epub").toString(), cookies = { if (":$shopPort/" in it) "member=yes" else null }),
            folder.newFile(),
        ) {}

        val first = shop.takeRequest().headers
        assertEquals("member=yes", first["Cookie"])
        assertEquals("Basic secret", first["Authorization"])
        val second = storage.takeRequest().headers
        assertNull(second["Cookie"])
        assertNull(second["Authorization"])
    }

    @Test
    fun `an answer that isn't a file is a problem`() {
        shop.enqueue(MockResponse(code = 403))
        val url = shop.url("/a.epub").toString()
        val error = assertThrows(HttpStatusException::class.java) {
            runTest { OkHttp(createHttpClient()).download(DownloadRequest(url), folder.newFile()) {} }
        }
        assertEquals(403, error.status)
    }

    @Test
    fun `one connection is used for a whole list`() = runTest {
        repeat(3) { shop.enqueue(MockResponse(body = "page")) }
        val http = OkHttp(createHttpClient())
        repeat(3) { http.get(shop.url("/$it").toString()) }
        assertEquals(listOf(0, 1, 2), List(3) { shop.takeRequest().exchangeIndex })
    }
}
