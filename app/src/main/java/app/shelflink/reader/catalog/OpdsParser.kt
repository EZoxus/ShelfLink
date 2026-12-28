package app.shelflink.reader.catalog

import app.shelflink.reader.data.BookFormat
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.w3c.dom.DOMException
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads OPDS catalogs, both version 1 (Atom XML) and version 2 (JSON).
 *
 * It's forgiving on purpose, because few libraries follow the standard exactly.
 */
object OpdsParser {

    /**
     * Returns null if [body] isn't a catalog. [url] is where it was found.
     *
     * Blogs use the same format as version 1. When [strict] is true, the page must have something
     * that only catalogs have. Pages inside a known catalog don't always have that, for example
     * when a search finds nothing.
     */
    fun parse(body: ByteArray, url: String, strict: Boolean = false): CatalogPage? {
        val start = body.decodeToString(0, minOf(body.size, 200)).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            start.startsWith("{") -> parseJson(body, url)
            start.startsWith("<") -> parseXml(body, url, strict)
            else -> null
        }
    }

    /** Finds the template in an OpenSearch file, preferring the one that returns a catalog. */
    fun parseSearchDescription(body: ByteArray, url: String): String? {
        val root = readXml(body) ?: return null
        val templates = root.children("Url")
            .filter { it.getAttribute("type").contains("atom+xml") }
            .sortedByDescending { it.getAttribute("type").contains("opds-catalog") }
        return templates.firstNotNullOfOrNull {
            Urls.resolve(url, it.getAttribute("template"))
        }
    }

    // Both versions

    private class Link(
        val url: String,
        val rels: List<String>,
        val type: String,
        val title: String?,
        val size: Long? = null,
        /** The file is only a step towards a different one, such as a lending ticket. */
        val indirect: Boolean = false,
        val hasPrice: Boolean = false,
    ) {
        val mediaType = type.substringBefore(';').trim().lowercase()
        val isAcquisition get() = rels.any { it.startsWith(ACQUISITION) }
        val isCatalog
            get() = mediaType in CATALOG_TYPES && rels.none { it == "self" || it == "related" }
        val isImage get() = rels.any { it.startsWith("$OPDS/image") || it == "$OPDS/thumbnail" }

        fun toDownload(): Download? {
            val direct = rels.any { it == ACQUISITION || it == "$ACQUISITION/open-access" }
            val format = when (mediaType) {
                "application/epub+zip" -> BookFormat.EPUB
                "application/pdf" -> BookFormat.PDF
                else -> null
            }
            if (!direct || indirect || hasPrice || format == null) return null
            return Download(url, format, title, size)
        }
    }

    private fun book(
        title: String,
        authors: List<String>,
        summary: String?,
        links: List<Link>,
        images: Images,
    ): CatalogBook {
        val downloads = links.mapNotNull { it.toDownload() }.distinctBy { it.url }.sorted()
        val offers = links.filter { it.isAcquisition && it.toDownload() == null }
        // A page to read or borrow the book on is more useful than one that describes it.
        val webPage = offers.find { it.mediaType == "text/html" }
            ?: links.find { "alternate" in it.rels && it.mediaType == "text/html" }
        val ownPages = links.filter { it.mediaType == PUBLICATION_TYPE }
        val details = ownPages.filter { "alternate" in it.rels }.ifEmpty { ownPages } +
            links.filter { "alternate" in it.rels && it.type.contains("type=entry") }
        return CatalogBook(
            title = title,
            authors = authors,
            summary = summary?.takeIf { it.isNotBlank() },
            cover = images.cover,
            thumbnail = images.thumbnail,
            downloads = downloads,
            webPage = webPage?.url,
            details = details.map { it.url }.distinct(),
        )
    }

    private class Images(val cover: String?, val thumbnail: String?)

    private fun page(title: String?, url: String, links: List<Link>, sections: List<Section>) =
        CatalogPage(
            title = title?.takeIf { it.isNotBlank() } ?: url,
            sections = sections.map { it.copy(items = it.items.mergeVersions()) }
                .filter { it.items.isNotEmpty() },
            next = links.find { "next" in it.rels }?.url,
            search = links.find { "search" in it.rels }?.let {
                if ('{' in it.url) Search.Template(it.url) else Search.Description(it.url)
            },
        )

    /** Some libraries list each version of a book, such as with and without pictures. */
    private fun List<CatalogItem>.mergeVersions(): List<CatalogItem> {
        val books = filterIsInstance<CatalogBook>()
        val sameBook = books.size > 1 && books.size == size &&
            books.distinctBy { it.title to it.authors }.size == 1
        if (!sameBook) return this
        return listOf(
            books.first().copy(
                summary = books.mapNotNull { it.summary }.maxByOrNull { it.length },
                cover = books.firstNotNullOfOrNull { it.cover },
                thumbnail = books.firstNotNullOfOrNull { it.thumbnail },
                downloads = books.flatMap { it.downloads }.distinctBy { it.url }.sorted(),
                webPage = books.firstNotNullOfOrNull { it.webPage },
                details = books.flatMap { it.details }.distinct(),
            )
        )
    }

    // Version 1

    private fun parseXml(body: ByteArray, url: String, strict: Boolean): CatalogPage? {
        val root = readXml(body) ?: return null
        val links = root.links(url)
        val entries = if (root.name == "entry") listOf(root) else root.children("entry")
        if (root.name != "feed" && root.name != "entry") return null
        val hasMarker = (links + entries.flatMap { it.links(url) }).any { link ->
            link.type.contains("opds-catalog") || link.rels.any { it.startsWith(OPDS) }
        }
        if (strict && !hasMarker) return null
        return page(
            title = root.child("title")?.text,
            url = url,
            links = if (root.name == "feed") links else emptyList(),
            sections = listOf(Section(null, entries.mapNotNull { it.toItem(url) })),
        )
    }

    private fun Element.toItem(base: String): CatalogItem? {
        val title = child("title")?.text?.takeIf { it.isNotEmpty() } ?: return null
        val links = links(base)
        val description = child("summary")?.paragraphs?.takeIf { it.isNotEmpty() }
            ?: child("content")?.paragraphs
        if (links.none { it.isAcquisition }) {
            val target = links.find { it.isCatalog && "subsection" in it.rels }
                ?: links.find { it.isCatalog && !it.isImage }
                ?: return null
            return Folder(
                title = title,
                url = target.url,
                subtitle = description?.takeIf { it.isNotEmpty() },
                thumbnail = links.find { it.isImage }?.url ?: gutenbergCover(target.url),
            )
        }
        val images = links.filter { it.isImage }
        val full = (images.find { "$OPDS/image" in it.rels } ?: images.firstOrNull())?.url
        val small = images.find { "$OPDS/image/thumbnail" in it.rels || "$OPDS/thumbnail" in it.rels }?.url
        return book(
            title = title,
            authors = children("author").mapNotNull { it.child("name")?.text }.filter { it.isNotEmpty() },
            summary = description,
            links = links,
            images = Images(full, small ?: full),
        )
    }

    /** Project Gutenberg's lists have no covers, but their addresses follow from the book's number. */
    private fun gutenbergCover(url: String): String? =
        GUTENBERG_BOOK.matchEntire(url)?.groupValues?.get(1)
            ?.let { "https://www.gutenberg.org/cache/epub/$it/pg$it.cover.small.jpg" }

    private fun Element.links(base: String): List<Link> = children("link").mapNotNull { link ->
        Link(
            url = Urls.resolve(base, link.getAttribute("href")) ?: return@mapNotNull null,
            rels = link.getAttribute("rel").split(' ').filter { it.isNotEmpty() },
            type = link.getAttribute("type"),
            title = link.getAttribute("title").takeIf { it.isNotBlank() },
            size = link.getAttribute("length").toLongOrNull(),
            indirect = link.children("indirectAcquisition")
                .any { it.getAttribute("type") != link.getAttribute("type") },
            hasPrice = link.children("price").any { (it.text.toDoubleOrNull() ?: 0.0) > 0 },
        )
    }

    private fun readXml(body: ByteArray): Element? = try {
        DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .apply {
                // Never fetch other files that the document refers to.
                setEntityResolver { _, _ -> InputSource(StringReader("")) }
                setErrorHandler(null)
            }
            .parse(ByteArrayInputStream(body))
            .documentElement
    } catch (e: SAXException) {
        null
    } catch (e: IOException) {
        null
    } catch (e: DOMException) {
        null
    }

    private val Element.name: String get() = localName ?: tagName.substringAfter(':')

    private fun Element.children(name: String): List<Element> =
        (0 until childNodes.length)
            .mapNotNull { childNodes.item(it) as? Element }
            .filter { it.name == name }

    private fun Element.child(name: String): Element? = children(name).firstOrNull()

    private val Element.text: String get() = textContent.orEmpty().collapse()

    private val Element.paragraphs: String
        get() = when {
            getAttribute("type") == "xhtml" -> {
                val all = getElementsByTagNameNS("*", "p")
                (0 until all.length)
                    .map { all.item(it).textContent.collapse() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n\n")
                    .ifEmpty { text }
            }
            else -> textContent.orEmpty().withoutTags()
        }

    // Version 2

    private fun parseJson(body: ByteArray, url: String): CatalogPage? {
        val root = try {
            Json.parseToJsonElement(body.decodeToString().trimStart('\uFEFF')) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return null
        val metadata = root["metadata"] as? JsonObject ?: return null
        val links = root.links("links", url)
        val title = metadata["title"].localized()

        if (FEED_KEYS.none { it in root }) {
            val isBook = links.any { it.isAcquisition || it.mediaType == PUBLICATION_TYPE }
            val book = if (isBook) root.toBook(url) else null
            return book?.let { page(it.title, url, emptyList(), listOf(Section(null, listOf(it)))) }
        }
        val groups = root.objects("groups").map { group ->
            val groupTitle = (group["metadata"] as? JsonObject)?.get("title").localized()
            val all = group.links("links", url).find { "self" in it.rels }
            // The title of a group usually opens the full list.
            val more = all?.let { Folder(groupTitle ?: it.url, it.url) }
            Section(groupTitle, listOfNotNull(more) + group.items(url))
        }
        return page(title, url, links, listOf(Section(null, root.items(url))) + groups)
    }

    private fun JsonObject.items(base: String): List<CatalogItem> =
        links("navigation", base).mapNotNull { link -> link.title?.let { Folder(it, link.url) } } +
            objects("publications").mapNotNull { it.toBook(base) }

    private fun JsonObject.toBook(base: String): CatalogBook? {
        val metadata = this["metadata"] as? JsonObject ?: return null
        return book(
            title = metadata["title"].localized() ?: return null,
            authors = metadata["author"].asList().mapNotNull {
                if (it is JsonObject) it["name"].localized() else it.string()
            },
            summary = metadata["description"].string()?.withoutTags(),
            links = links("links", base),
            images = images(base),
        )
    }

    /** Picks the smallest picture that is still sharp, for the book's page and for lists. */
    private fun JsonObject.images(base: String): Images {
        val images = objects("images").mapNotNull { image ->
            val url = Urls.resolve(base, image["href"].string() ?: return@mapNotNull null)
            url?.let { it to (image["width"].string()?.toIntOrNull() ?: 0) }
        }
        fun best(width: Int) = images.filter { it.second >= width }.minByOrNull { it.second }?.first
        val first = images.firstOrNull()?.first
        val full = best(500) ?: first
        // Open Library only mentions its large covers, but it has every cover in three sizes.
        val openLibrary = images.find { OPEN_LIBRARY_COVER.containsMatchIn(it.first) }?.first
            ?.let { OPEN_LIBRARY_COVER.replace(it, "$1-M.jpg") }
        return Images(full, openLibrary ?: best(150) ?: first)
    }

    private fun JsonObject.links(key: String, base: String): List<Link> = objects(key).mapNotNull {
        val properties = it["properties"] as? JsonObject
        val price = (properties?.get("price") as? JsonObject)?.get("value").string()?.toDoubleOrNull()
        Link(
            url = Urls.resolve(base, it["href"].string() ?: return@mapNotNull null)
                ?: return@mapNotNull null,
            rels = it["rel"].asList().mapNotNull { rel -> rel.string() },
            type = it["type"].string().orEmpty(),
            title = it["title"].localized(),
            size = (it["size"] as? JsonPrimitive)?.longOrNull,
            indirect = properties?.get("indirectAcquisition").asList()
                .any { step -> (step as? JsonObject)?.get("type").string() != it["type"].string() },
            hasPrice = (price ?: 0.0) > 0,
        )
    }

    private fun JsonObject.objects(key: String) = this[key].asList().filterIsInstance<JsonObject>()

    private fun JsonElement?.asList(): List<JsonElement> = when (this) {
        null -> emptyList()
        is JsonArray -> this
        else -> listOf(this)
    }

    private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull

    /** Titles can be plain text, or an object with one text per language. */
    private fun JsonElement?.localized(): String? =
        (if (this is JsonObject) values.firstOrNull() else this).string()?.collapse()

    // Text

    /** Turns a piece of HTML into plain text. */
    fun plainText(html: String): String = html.withoutTags()

    private fun String.collapse() = replace(SPACES, " ").trim()

    private fun String.withoutTags() = this
        .replace(LINE_ENDS, "\u0000")
        .replace(TAGS, "")
        .split('\u0000')
        .map { it.collapse() }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")
        .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    // Creating these is slow, and a page can need them thousands of times.
    private val SPACES = Regex("\\s+")
    private val LINE_ENDS = Regex("(?i)</p>|<br ?/?>")
    private val TAGS = Regex("<[^>]+>")
    private val GUTENBERG_BOOK = Regex("https://www\\.gutenberg\\.org/ebooks/(\\d+)\\.opds")
    private val OPEN_LIBRARY_COVER = Regex("(covers\\.openlibrary\\.org/.+)-L\\.jpg")

    private const val OPDS = "http://opds-spec.org"
    private const val ACQUISITION = "$OPDS/acquisition"
    private const val PUBLICATION_TYPE = "application/opds-publication+json"
    private val CATALOG_TYPES = listOf("application/atom+xml", "application/opds+json")
    private val FEED_KEYS = listOf("navigation", "publications", "groups", "facets")
}

/** EPUBs come first, because their text can be resized. Bigger files usually have pictures. */
fun List<Download>.sorted(): List<Download> =
    sortedWith(compareBy<Download> { it.format }.thenByDescending { it.size ?: 0 })
