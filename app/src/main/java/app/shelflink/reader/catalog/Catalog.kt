package app.shelflink.reader.catalog

import app.shelflink.reader.data.BookFormat

/** One page of a library's catalog. */
data class CatalogPage(
    val title: String,
    val sections: List<Section>,
    val next: String? = null,
    val search: Search? = null,
) {
    /** The page's book, if it only shows one. */
    val singleBook: CatalogBook?
        get() = sections.flatMap { it.items }.singleOrNull() as? CatalogBook
}

data class Section(val title: String?, val items: List<CatalogItem>)

sealed interface CatalogItem {
    val title: String
}

/** A link to another page: a category, an author, or sometimes a book's own page. */
data class Folder(
    override val title: String,
    val url: String,
    val subtitle: String? = null,
    /** A small picture, for libraries that list books as links to their own pages. */
    val thumbnail: String? = null,
) : CatalogItem

data class CatalogBook(
    override val title: String,
    val authors: List<String> = emptyList(),
    val summary: String? = null,
    /** The cover at a size for the book's own page. */
    val cover: String? = null,
    /** The cover at a size for lists. */
    val thumbnail: String? = cover,
    val downloads: List<Download> = emptyList(),
    /** The book's page on the library's website. */
    val webPage: String? = null,
    /** Pages with more about the book. They can have downloads that this one doesn't. */
    val details: List<String> = emptyList(),
) : CatalogItem

data class Download(
    val url: String,
    val format: BookFormat,
    val label: String? = null,
    val size: Long? = null,
)

sealed interface Search {
    /** An address with a place for the search words. */
    data class Template(val template: String) : Search

    /** The address of an OpenSearch file, which has the template inside. */
    data class Description(val url: String) : Search
}
