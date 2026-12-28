package app.shelflink.reader.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface PageResult {
    data class Success(val url: String, val page: CatalogPage) : PageResult
    data object NeedsSignIn : PageResult

    /** The address works, but there is no catalog there. */
    data object NotACatalog : PageResult
    data object Unreachable : PageResult
}

sealed interface FindResult {
    data class Found(val library: Library) : FindResult
    data object InvalidAddress : FindResult
    data object NeedsSignIn : FindResult
    data object NoCatalog : FindResult
    data object Unreachable : FindResult
}

class CatalogRepository(private val http: Http) {

    suspend fun page(url: String): PageResult = load(url).first

    /**
     * Finds the catalog of the library at the address that someone typed.
     *
     * Most libraries don't mention their catalog on their home page, so when the page itself
     * isn't one and doesn't link to one, this also tries the places where catalogs usually are.
     */
    suspend fun find(input: String): FindResult {
        val addresses = Urls.fromInput(input)
        if (addresses.isEmpty()) return FindResult.InvalidAddress

        for (address in addresses) {
            val (result, response) = load(address, strict = true)
            if (result is PageResult.Success) return found(result)
            if (response == null) continue

            val linked = catalogLinks(response)
            val usual = USUAL_PATHS.mapNotNull { Urls.resolve(response.url, it) }
            val results = coroutineScope {
                (linked + usual).distinct().map { async { load(it, strict = true).first } }.awaitAll()
            }
            results.firstNotNullOfOrNull { it as? PageResult.Success }?.let { return found(it) }
            val locked = result == PageResult.NeedsSignIn || PageResult.NeedsSignIn in results
            return if (locked) FindResult.NeedsSignIn else FindResult.NoCatalog
        }
        return FindResult.Unreachable
    }

    suspend fun search(search: Search, words: String): PageResult {
        val template = when (search) {
            is Search.Template -> search.template
            is Search.Description -> try {
                val response = http.get(search.url)
                if (response.isSuccess) {
                    OpdsParser.parseSearchDescription(response.body, response.url)
                } else {
                    null
                }
            } catch (e: IOException) {
                null
            } ?: KNOWN_SEARCHES[search.url] ?: return PageResult.NotACatalog
        }
        return page(Urls.search(template, words))
    }

    /**
     * Adds the downloads from the book's own pages, for catalogs whose lists leave them out.
     * Returns null if none of those pages could be loaded.
     */
    suspend fun details(book: CatalogBook): CatalogBook? {
        if (book.downloads.isNotEmpty() || book.details.isEmpty()) return book
        val more = coroutineScope {
            book.details.take(MAX_DETAILS).map { async { page(it) } }.awaitAll()
        }.mapNotNull { (it as? PageResult.Success)?.page?.singleBook }
        if (more.isEmpty()) return null
        return book.copy(
            summary = book.summary ?: more.firstNotNullOfOrNull { it.summary },
            downloads = more.flatMap { it.downloads }.distinctBy { it.url }.sorted(),
            webPage = more.firstNotNullOfOrNull { it.webPage } ?: book.webPage,
        )
    }

    suspend fun download(download: Download, target: File, onProgress: (Float?) -> Unit) =
        http.download(download.url, target, onProgress)

    suspend fun image(url: String): ByteArray? = try {
        http.get(url).takeIf { it.isSuccess }?.body
    } catch (e: IOException) {
        null
    }

    private suspend fun load(url: String, strict: Boolean = false): Pair<PageResult, HttpResponse?> {
        val response = try {
            http.get(url)
        } catch (e: IOException) {
            return PageResult.Unreachable to null
        }
        // Some catalogs are large enough to make the screen stutter if they're read on it.
        val page = withContext(Dispatchers.Default) {
            if (response.isSuccess) OpdsParser.parse(response.body, response.url, strict) else null
        }
        val result = when {
            page != null -> PageResult.Success(response.url, page)
            response.status == 401 -> PageResult.NeedsSignIn
            response.status >= 500 -> PageResult.Unreachable
            else -> PageResult.NotACatalog
        }
        return result to response
    }

    private fun found(result: PageResult.Success) =
        FindResult.Found(Library(result.page.title, result.url))

    /** Finds catalogs that a web page announces in its header. */
    private fun catalogLinks(response: HttpResponse): List<String> =
        LINK_TAG.findAll(response.body.decodeToString())
            .map { it.value }
            .filter { "opds" in it.lowercase() }
            .mapNotNull { HREF.find(it)?.groupValues?.get(1)?.replace("&amp;", "&") }
            .mapNotNull { Urls.resolve(response.url, it) }
            .take(MAX_DETAILS)
            .toList()

    private companion object {
        const val MAX_DETAILS = 4
        val LINK_TAG = Regex("(?i)<link\\s[^>]*>")
        val HREF = Regex("(?i)href\\s*=\\s*[\"']([^\"']+)[\"']")

        val USUAL_PATHS = listOf(
            "/opds",
            "/ebooks.opds/", // Project Gutenberg
            "/api/opds/", // Unglue.it
            "/feeds/opds", // Standard Ebooks
            "/opds/v1.2/catalog", // Komga
            "/opds-catalog",
            "/catalog.atom",
        )

        /** Search files that a library links to but doesn't have, with the template to use. */
        val KNOWN_SEARCHES = mapOf(
            "https://www.gutenberg.org/catalog/osd-books.xml" to
                "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}",
        )
    }
}
