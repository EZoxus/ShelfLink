package app.shelflink.reader.catalog

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.URL

sealed interface PageResult {
    data class Success(
        val url: String,
        val page: CatalogPage,
        /** How current the page is. */
        val state: PageState = PageState.CURRENT,
    ) : PageResult

    data object NeedsSignIn : PageResult

    /** The address works, but there is no catalog there. */
    data object NotACatalog : PageResult
    data object Unreachable : PageResult
}

enum class PageState {
    CURRENT,

    /** A saved copy, shown while the current one loads. */
    REFRESHING,

    /** A saved copy, because the library can't be reached. */
    OFFLINE,
}

sealed interface FindResult {
    data class Found(val library: Library) : FindResult

    /** There is a website at this address, but no catalog that can be read. */
    data class Website(val library: Library) : FindResult
    data class NeedsSignIn(val library: Library) : FindResult
    data object InvalidAddress : FindResult
    data object Unreachable : FindResult
}

/**
 * Loads the pages of libraries.
 *
 * Pages are kept in memory and in [cache], so a page that was seen before can be shown at once,
 * while a newer copy loads. [scope] outlives the screens, so a page that someone left before it
 * arrived is still saved for the next visit.
 */
class CatalogRepository(
    private val http: Http,
    private val scope: CoroutineScope,
    private val cache: PageCache? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val success: PageResult.Success, val body: Int, val savedAt: Long)

    private val memory = object : LinkedHashMap<String, Kept>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>?) = size > 40
    }
    private val loading = mutableMapOf<String, Deferred<PageResult>>()

    /**
     * Shows the page at [url] as soon as possible: first the saved copy, if there is one, and then
     * the current one, if the saved copy is old. [refresh] always asks the library.
     */
    fun pages(url: String, refresh: Boolean = false): Flow<PageResult> = flow {
        val saved = kept(url)
        val isFresh = saved != null && now() - saved.savedAt < FRESH_FOR
        if (saved != null) {
            val state = if (isFresh && !refresh) PageState.CURRENT else PageState.REFRESHING
            emit(saved.success.copy(state = state))
            if (state == PageState.CURRENT) {
                scope.launch { http.connect(saved.success.url) }
                return@flow
            }
        }
        val result = shared(url)
        emit(
            if (result == PageResult.Unreachable && saved != null) {
                saved.success.copy(state = PageState.OFFLINE)
            } else {
                result
            }
        )
    }

    /** Returns the page at [url], from the saved copies if it's less than a day old. */
    suspend fun page(url: String): PageResult =
        kept(url)?.takeIf { now() - it.savedAt < USABLE_FOR }?.success ?: shared(url)

    /** Loads the pages at [urls] ahead of time, if they haven't been loaded recently. */
    suspend fun prepare(urls: List<String>) = coroutineScope {
        for (url in urls) launch {
            val saved = kept(url)
            if (saved == null || now() - saved.savedAt > PREPARE_AFTER) shared(url)
        }
    }

    fun forgetPages() {
        synchronized(memory) { memory.clear() }
        cache?.clear()
    }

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
            if (result is PageResult.Success) return found(result, website = null)
            if (response == null) continue

            if (result == PageResult.NeedsSignIn && URL(response.url).path.length > 1) {
                // The exact address of a private catalog. Another one on the same server isn't meant.
                val library = Library(siteTitle(response), response.url, website = Urls.resolve(response.url, "/"))
                return FindResult.NeedsSignIn(library)
            }
            val linked = catalogLinks(response)
            val usual = USUAL_PATHS.mapNotNull { Urls.resolve(response.url, it) }
            val website = Library(siteTitle(response), response.url, LibraryKind.WEBSITE)
            var private = if (result == PageResult.NeedsSignIn) response.url else null
            val success = withTimeoutOrNull(PROBE_TIME) {
                firstSuccess((linked + usual).distinct()) { private = private ?: it }
            }
            if (success != null) return found(success, website.url)
            // A private catalog. Its address is kept, so that it can be opened after signing in. But a
            // site that anyone can look at is more useful than a question for a password.
            val isClosed = result == PageResult.NeedsSignIn || PASSWORD_FIELD.containsMatchIn(response.body.decodeToString())
            return private?.takeIf { isClosed }
                ?.let { FindResult.NeedsSignIn(Library(website.title, it, website = website.url)) }
                ?: FindResult.Website(website)
        }
        return FindResult.Unreachable
    }

    /** Tries all [urls] at once and stops at the first catalog, without waiting for the rest. */
    private suspend fun firstSuccess(urls: List<String>, onSignIn: (url: String) -> Unit): PageResult.Success? {
        val results = Channel<Pair<String, PageResult>>(Channel.UNLIMITED)
        val attempts = urls.map { scope.launch { results.send(it to load(it, strict = true).first) } }
        try {
            repeat(urls.size) {
                val (url, result) = results.receive()
                when (result) {
                    is PageResult.Success -> return result
                    PageResult.NeedsSignIn -> onSignIn(url)
                    else -> Unit
                }
            }
            return null
        } finally {
            attempts.forEach { it.cancel() }
        }
    }

    /** Turns [words] into the address of a page with results. Null if the library has no search. */
    suspend fun searchUrl(search: Search, words: String): String? {
        val template = when (search) {
            is Search.Template -> search.template
            is Search.Description -> try {
                val saved = withContext(Dispatchers.IO) { cache?.read(search.url) }
                    ?.takeIf { it.age < USABLE_FOR }
                    ?.let { HttpResponse(it.url, 200, it.body) }
                val response = saved ?: http.get(search.url)
                if (response.isSuccess) {
                    if (saved == null) withContext(Dispatchers.IO) { cache?.write(search.url, response) }
                    OpdsParser.parseSearchDescription(response.body, response.url)
                } else {
                    null
                }
            } catch (e: IOException) {
                null
            } ?: KNOWN_SEARCHES[search.url] ?: return null
        }
        return Urls.search(template, words)
    }

    /**
     * Adds the downloads from the book's own pages, for catalogs whose lists leave them out.
     * Sends the book again each time more is known, so the first download can be used right away.
     * Sends nothing if none of those pages could be loaded.
     */
    fun details(book: CatalogBook): Flow<CatalogBook> = channelFlow {
        if (book.downloads.isNotEmpty() || book.details.isEmpty()) {
            send(book)
            return@channelFlow
        }
        val pages = arrayOfNulls<CatalogBook>(MAX_DETAILS)
        book.details.take(MAX_DETAILS).forEachIndexed { index, url ->
            launch {
                val found = (page(url) as? PageResult.Success)?.page?.singleBook ?: return@launch
                val merged = synchronized(pages) {
                    pages[index] = found
                    // Keep the library's own order, whichever page arrives first.
                    val more = pages.filterNotNull()
                    book.copy(
                        summary = book.summary ?: more.firstNotNullOfOrNull { it.summary },
                        downloads = more.flatMap { it.downloads }.distinctBy { it.url }.sorted(),
                        webPage = more.firstNotNullOfOrNull { it.webPage } ?: book.webPage,
                    )
                }
                send(merged)
            }
        }
    }

    suspend fun download(download: Download, target: File, onProgress: (Float?) -> Unit) =
        http.download(DownloadRequest(download.url), target, onProgress)

    private suspend fun kept(url: String): Kept? {
        synchronized(memory) { memory[url] }?.let { return it }
        val saved = withContext(Dispatchers.IO) { cache?.read(url) } ?: return null
        val page = withContext(Dispatchers.Default) { OpdsParser.parse(saved.body, saved.url) } ?: return null
        val kept = Kept(PageResult.Success(saved.url, page), saved.body.contentHashCode(), now() - saved.age)
        synchronized(memory) { memory[url] = kept }
        return kept
    }

    /** Loads a page once, even if several parts of the app ask for it at the same time. */
    private suspend fun shared(url: String): PageResult = synchronized(loading) {
        loading.getOrPut(url) {
            scope.async {
                try {
                    load(url).first
                } finally {
                    synchronized(loading) { loading.remove(url) }
                }
            }
        }
    }.await()

    private suspend fun load(url: String, strict: Boolean = false): Pair<PageResult, HttpResponse?> {
        val response = try {
            http.get(url)
        } catch (e: IOException) {
            return PageResult.Unreachable to null
        }
        val body = response.body.contentHashCode()
        val old = synchronized(memory) { memory[url] }
        val page = when {
            !response.isSuccess -> null
            old != null && old.body == body -> old.success.page
            // Some catalogs are large enough to make the screen stutter if they're read on it.
            else -> withContext(Dispatchers.Default) { OpdsParser.parse(response.body, response.url, strict) }
        }
        val result = when {
            page != null -> {
                val success = PageResult.Success(response.url, page)
                val addresses = setOf(url, response.url)
                for (address in addresses) synchronized(memory) { memory[address] = Kept(success, body, now()) }
                // The page can be shown while it's being saved.
                if (cache != null) scope.launch(io) { addresses.forEach { cache.write(it, response) } }
                success
            }
            response.status == 401 -> PageResult.NeedsSignIn
            response.status >= 500 -> PageResult.Unreachable
            else -> PageResult.NotACatalog
        }
        return result to response
    }

    private fun found(result: PageResult.Success, website: String?) =
        FindResult.Found(Library(result.page.title, result.url, website = website))

    private fun siteTitle(response: HttpResponse): String {
        val title = TITLE.find(response.body.decodeToString())?.groupValues?.get(1)
            ?.let(OpdsParser::plainText)
            // Many sites add a slogan after their name.
            ?.split(" | ", " - ", " – ", " — ", " :: ")
            ?.map { it.trim() }
        val host = Urls.host(response.url)
        val name = host.substringBefore('.').lowercase()
        return title?.find { name in it.lowercase().filter(Char::isLetterOrDigit) }
            ?: title?.firstOrNull { it.isNotEmpty() && response.isSuccess }
            ?: host
    }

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
        const val MINUTE = 60_000L
        const val FRESH_FOR = 10 * MINUTE
        const val PREPARE_AFTER = 6 * 60 * MINUTE
        const val USABLE_FOR = 24 * 60 * MINUTE
        const val PROBE_TIME = 8_000L
        const val MAX_DETAILS = 4
        val LINK_TAG = Regex("(?i)<link\\s[^>]*>")
        val HREF = Regex("(?i)href\\s*=\\s*[\"']([^\"']+)[\"']")
        val PASSWORD_FIELD = Regex("(?i)<input\\s[^>]*type\\s*=\\s*[\"']?password")
        val TITLE = Regex("(?is)<title[^>]*>(.*?)</title>")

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
