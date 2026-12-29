package app.shelflink.reader.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PageCacheTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var time = 1000L
    private val dir by lazy { File(folder.root, "pages") }

    @Test
    fun `a page is still there after a restart, with its age`() {
        PageCache(dir) { time }.write("https://a.org", HttpResponse("https://a.org/home", 200, "hello".toByteArray()))
        time += 500
        val saved = PageCache(dir) { time }.read("https://a.org")
        assertEquals("https://a.org/home", saved?.url)
        assertEquals("hello", saved?.body?.decodeToString())
        assertEquals(500L, saved?.age)
        assertNull(PageCache(dir).read("https://b.org"))
    }

    @Test
    fun `the oldest pages make room for new ones`() {
        val cache = PageCache(dir, maxBytes = 2500)
        for (n in 1..3) {
            cache.write("$n", HttpResponse("$n", 200, ByteArray(1000)))
            dir.listFiles()?.filter { it.lastModified() > 100_000 }?.forEach { it.setLastModified(n * 10_000L) }
        }
        assertNull(cache.read("1"))
        assertNotNull(cache.read("3"))
        cache.clear()
        assertNull(cache.read("3"))
    }
}
