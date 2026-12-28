package app.shelflink.reader.reading

import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/** A line in the table of contents. */
data class Chapter(
    val link: Link,
    val title: String,
    val depth: Int,
    /** The page of a PDF, counted from 0. */
    val page: Int? = null,
)

fun Publication.chapters(): List<Chapter> {
    fun flatten(links: List<Link>, depth: Int): List<Chapter> = links.flatMap { link ->
        val title = link.title?.trim()?.ifEmpty { null } ?: link.href.toString()
        listOf(Chapter(link, title, depth, locatorFromLink(link)?.locations?.pdfPage())) + flatten(link.children, depth + 1)
    }
    return flatten(tableOfContents, 0)
}

/** The page that a link in a PDF points to, counted from 0. */
fun Locator.Locations.pdfPage(): Int? =
    fragments.firstNotNullOfOrNull { fragment ->
        fragment.split('&').firstNotNullOfOrNull { it.removePrefix("page=").takeIf { rest -> rest != it }?.toIntOrNull() }
    }?.minus(1)

/** Which chapter a place is in, as an index in this list. */
fun List<Chapter>.indexAt(place: Locator?): Int? {
    place ?: return null
    val isPdf = any { it.page != null }
    val index = if (isPdf) {
        val page = (place.locations.position ?: 1) - 1
        indexOfLast { it.page != null && it.page <= page }
    } else {
        val here = place.href.removeFragment()
        indexOfFirst { it.link.url().removeFragment().isEquivalent(here) }
    }
    return index.takeIf { it >= 0 }
}
