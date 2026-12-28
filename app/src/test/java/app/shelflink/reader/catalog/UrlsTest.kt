package app.shelflink.reader.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlsTest {

    @Test
    fun `an address without a scheme tries the secure one first`() = assertEquals(
        listOf("https://gutenberg.org", "http://gutenberg.org"),
        Urls.fromInput(" gutenberg.org "),
    )

    @Test
    fun `a full address is used as it is`() =
        assertEquals(listOf("http://example.org/opds"), Urls.fromInput("http://example.org/opds"))

    @Test
    fun `home servers are accepted`() {
        assertEquals(2, Urls.fromInput("192.168.1.20:8083/opds").size)
        assertEquals(2, Urls.fromInput("localhost:8080").size)
    }

    @Test
    fun `other text is not an address`() {
        for (text in listOf("", "alice", "alice in wonderland.", "ftp://example.org", "https://")) {
            assertEquals(text, emptyList<String>(), Urls.fromInput(text))
        }
    }

    @Test
    fun `links are resolved against their page`() {
        assertEquals("https://a.org/opds/all/?x=1", Urls.resolve("https://a.org/opds/", "all/?x=1"))
        assertEquals("https://a.org/b", Urls.resolve("https://a.org/opds/", "/b"))
        assertEquals("https://a.org/all?page=2", Urls.resolve("https://a.org/all?page=1", "?page=2"))
    }

    @Test
    fun `an insecure link to the same secure site is upgraded`() {
        assertEquals("https://www.a.org/b", Urls.resolve("https://a.org/", "http://www.a.org/b"))
        assertEquals("http://other.org/b", Urls.resolve("https://a.org/", "http://other.org/b"))
        assertEquals("http://a.org/b", Urls.resolve("http://a.org/", "/b"))
    }

    @Test
    fun `links that are not web addresses are ignored`() {
        for (link in listOf("data:image/png;base64,AAAA", "javascript:alert(1)", "file:///etc/hosts")) {
            assertNull(link, Urls.resolve("https://a.org/", link))
        }
    }

    @Test
    fun `search words are put into every kind of template`() {
        assertEquals("https://a.org/?q=a+%26+b&x=", Urls.search("https://a.org/?q={searchTerms}&x={atom:author}", "a & b"))
        assertEquals("https://a.org/s?query=alice", Urls.search("https://a.org/s{?query,language}", " alice "))
        assertEquals("https://a.org/s/alice", Urls.search("https://a.org/s/{searchTerms}", "alice"))
        assertEquals("https://a.org/s", Urls.search("https://a.org/s{?language}", "alice"))
    }
}
