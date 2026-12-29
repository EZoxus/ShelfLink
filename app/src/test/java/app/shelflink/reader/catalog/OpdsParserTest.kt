package app.shelflink.reader.catalog

import app.shelflink.reader.data.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The files in resources/catalogs are real responses from each library, shortened. */
class OpdsParserTest {

    @Test
    fun `reads Project Gutenberg's home page`() {
        val page = parse("gutenberg-home.xml", "https://www.gutenberg.org/ebooks.opds/")
        assertEquals("Project Gutenberg", page.title)
        assertEquals(
            Folder("Popular", "https://www.gutenberg.org/ebooks/search.opds/?sort_order=downloads", "Our most popular books."),
            page.items.first(),
        )
        assertEquals(Search.Description("https://www.gutenberg.org/catalog/osd-books.xml"), page.search)
    }

    @Test
    fun `reads Project Gutenberg's search results and their next page`() {
        val page = parse("gutenberg-search.xml", "https://www.gutenberg.org/ebooks/search.opds/?query=alice")
        val expected = Folder(
            "Through the Looking-Glass", "https://www.gutenberg.org/ebooks/12.opds", "Lewis Carroll",
            thumbnail = "https://www.gutenberg.org/cache/epub/12/pg12.cover.small.jpg",
        )
        assertTrue(expected in page.items)
        assertEquals("https://www.gutenberg.org/ebooks/search.opds/?query=alice&start_index=26", page.next)
    }

    @Test
    fun `shows the versions of a Project Gutenberg book as one book`() {
        val book = parse("gutenberg-book.xml", "https://www.gutenberg.org/ebooks/11.opds").singleBook!!
        assertEquals("Alice's Adventures in Wonderland", book.title)
        assertEquals(listOf("Carroll, Lewis"), book.authors)
        assertEquals("https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg", book.cover)
        // Kindle files are left out, and the version with pictures comes first.
        assertEquals(3, book.downloads.size)
        assertTrue(book.downloads.all { it.format == BookFormat.EPUB })
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", book.downloads.first().url)
    }

    @Test
    fun `reads Wolne Lektury, which leaves the catalog type out of its links`() {
        val home = parse("wolnelektury-home.xml", "https://wolnelektury.pl/opds/")
        assertEquals("https://wolnelektury.pl/opds/author/", (home.items[1] as Folder).url)

        val book = parse("wolnelektury-search.xml", "https://wolnelektury.pl/opds/search/?q=lalka")
            .items.first() as CatalogBook
        assertEquals(listOf("Maria Konopnicka"), book.authors)
        assertEquals(
            listOf("https://wolnelektury.pl/media/book/epub/przygoda-z-lalka.epub"),
            book.downloads.map { it.url },
        )
    }

    @Test
    fun `an audiobook in a zip file is not offered as a download`() {
        val book = parse("wolnelektury-search.xml", "https://wolnelektury.pl/opds/").items[2] as CatalogBook
        assertEquals(1, book.downloads.size)
    }

    @Test
    fun `reads Unglue it`() {
        val home = parse("unglue-home.xml", "https://unglue.it/api/opds/")
        assertEquals("https://unglue.it/api/opds/all/?order_by=popular", (home.items.first() as Folder).url)

        val page = parse("unglue-books.xml", "https://unglue.it/api/opds/all/?order_by=popular")
        val book = page.items.first() as CatalogBook
        assertEquals("So You Want to Be a Librarian", book.title)
        assertEquals(1, book.downloads.size)
        assertEquals("https://unglue.it/api/opds/all/?order_by=popular&page=1", page.next)
    }

    @Test
    fun `reads Open Library's home page`() {
        val page = parse("openlibrary-home.json", "https://openlibrary.org/opds/")
        assertEquals("Open Library", page.title)
        assertEquals("Crime and thrillers", page.sections.first().items.first().title)
        val trending = page.sections.first { it.title == "Trending Books" }
        assertTrue(trending.items.first() is Folder)
        assertTrue(trending.items[1] is CatalogBook)
        assertTrue(page.search is Search.Template)
    }

    @Test
    fun `Open Library's search results point to pages with the downloads`() {
        val book = parse("openlibrary-search.json", "https://openlibrary.org/opds/search?query=alice")
            .items.first() as CatalogBook
        assertEquals(listOf("Lewis Carroll"), book.authors)
        assertEquals(emptyList<Download>(), book.downloads)
        assertEquals("https://openlibrary.org/opds/books/OL37044623M", book.details.first())
        assertNotNull(book.webPage)
    }

    @Test
    fun `reads the downloads and the web reader of an edition`() {
        val free = parse("openlibrary-edition.json", "https://openlibrary.org/opds/books/OL37044623M").singleBook!!
        assertEquals(BookFormat.EPUB, free.downloads.single().format)

        val scanned = parse("archive-edition.json", "https://archive.org/services/loans/loan/").singleBook!!
        assertEquals(BookFormat.PDF, scanned.downloads.single().format)
        assertEquals("https://archive.org/details/alicesadventures0000unse_v7d2?view=theater", scanned.webPage)
    }

    @Test
    fun `books to borrow or buy only link to their web page`() {
        val book = entry(
            """
            <link rel="http://opds-spec.org/acquisition/borrow" type="text/html" href="/borrow/1"/>
            <link rel="http://opds-spec.org/acquisition/borrow" type="application/epub+zip" href="/1.epub"/>
            <link rel="http://opds-spec.org/acquisition/buy" type="application/pdf" href="/1.pdf"/>
            """
        )
        assertEquals(emptyList<Download>(), book.downloads)
        assertEquals("https://a.org/borrow/1", book.webPage)
    }

    @Test
    fun `a lending ticket is not a download`() {
        val book = entry(
            """
            <link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/1.epub">
              <opds:indirectAcquisition type="application/pdf"/>
            </link>
            """
        )
        assertEquals(emptyList<Download>(), book.downloads)
    }

    @Test
    fun `finds the catalog search in an OpenSearch file`() {
        val template = OpdsParser.parseSearchDescription(
            sample("wolnelektury-opensearch.xml"),
            "https://wolnelektury.pl/static/opensearch.xml",
        )!!
        assertEquals(
            "https://wolnelektury.pl/opds/search/?q=lalka&author=&translator=&title=",
            Urls.search(template, "lalka"),
        )
    }

    @Test
    fun `other pages are not catalogs`() {
        val others = listOf(
            "",
            "<!DOCTYPE html><html><body>Hello<br></body></html>",
            "<html><body>Hello</body></html>",
            "{\"message\": \"Not found\"}",
            "{ broken",
            """<feed xmlns="http://www.w3.org/2005/Atom"><title>A blog</title><entry><title>Post</title>
               <link rel="alternate" type="text/html" href="/post"/></entry></feed>""",
        )
        for (text in others) assertNull(text, OpdsParser.parse(text.toByteArray(), "https://a.org/", strict = true))
    }

    @Test
    fun `pages inside a catalog don't need its marks`() {
        val page = parse("wolnelektury-nothing-found.xml", "https://wolnelektury.pl/opds/search/?q=zz")
        assertEquals(emptyList<Section>(), page.sections)

        val folders = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Authors</title><entry><title>A</title>
            <link type="application/atom+xml" href="a/"/></entry></feed>"""
        assertEquals(
            listOf(Folder("A", "https://a.org/opds/a/")),
            OpdsParser.parse(folders.toByteArray(), "https://a.org/opds/")!!.items,
        )
    }

    private val CatalogPage.items get() = sections.flatMap { it.items }

    private fun entry(links: String): CatalogBook {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog">
            <title>Books</title><entry><title>A book</title>$links</entry></feed>"""
        return OpdsParser.parse(xml.toByteArray(), "https://a.org/opds")!!.singleBook!!
    }

    private fun parse(name: String, url: String): CatalogPage = OpdsParser.parse(sample(name), url)!!
}

fun sample(name: String): ByteArray =
    checkNotNull(OpdsParserTest::class.java.getResourceAsStream("/catalogs/$name")) { name }.readBytes()
