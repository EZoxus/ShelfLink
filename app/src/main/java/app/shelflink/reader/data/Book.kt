package app.shelflink.reader.data

import kotlinx.serialization.Serializable

@Serializable
enum class BookFormat(val extension: String) {
    EPUB("epub"),
    PDF("pdf"),
}

@Serializable
data class Bookmark(
    /** The position, in Readium's locator JSON format. */
    val locator: String,
    val chapter: String? = null,
    val progress: Double? = null,
    val createdAt: Long,
)

@Serializable
data class Book(
    /** SHA-256 of the file, so adding the same file twice finds the first copy. */
    val id: String,
    val title: String,
    val author: String? = null,
    val format: BookFormat,
    val hasCover: Boolean = false,
    val addedAt: Long,
    val lastOpenedAt: Long? = null,
    /** The last position, in Readium's locator JSON format. */
    val locator: String? = null,
    /** How far through the book the reader is, from 0 to 1. */
    val progress: Double? = null,
    val bookmarks: List<Bookmark> = emptyList(),
)
