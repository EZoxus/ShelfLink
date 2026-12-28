package app.shelflink.reader.catalog

import java.net.MalformedURLException
import java.net.URL
import java.net.URLEncoder

object Urls {

    /**
     * Resolves a link found on the page at [base]. Returns null unless it's a web address.
     *
     * Some libraries still link to their own secure site with "http:". Those are upgraded.
     */
    fun resolve(base: String, href: String): String? {
        // Java would drop the last part of the page's path here.
        if (href.trim().startsWith("?")) {
            return resolve(base, base.substringBefore('#').substringBefore('?') + href.trim())
        }
        val page: URL
        val url: URL
        try {
            page = URL(base)
            url = URL(page, href.trim().replace(" ", "%20"))
        } catch (e: MalformedURLException) {
            return null
        }
        return when {
            url.protocol == "https" -> url.toString()
            url.protocol != "http" -> null
            page.protocol == "https" && url.port == -1 && url.site == page.site ->
                "https" + url.toString().removePrefix("http")
            else -> url.toString()
        }
    }

    /**
     * Turns what a person typed into the addresses to try, best first.
     * Returns an empty list if it can't be an address.
     */
    fun fromInput(input: String): List<String> {
        val text = input.trim()
        val hasScheme = text.startsWith("http://", true) || text.startsWith("https://", true)
        // Home servers often have no secure address, so plain http is the second choice.
        val candidates = if (hasScheme) listOf(text) else listOf("https://$text", "http://$text")
        return candidates.filter { candidate ->
            val host = try {
                URL(candidate).host
            } catch (e: MalformedURLException) {
                ""
            }
            candidate.none { it.isWhitespace() } &&
                "://" !in candidate.substringAfter("://") &&
                (host == "localhost" || host.startsWith("[") || host.trim('.').contains('.'))
        }
    }

    /** Puts the search [words] into a template, and leaves its other placeholders empty. */
    fun search(template: String, words: String): String {
        val encoded = URLEncoder.encode(words.trim(), "UTF-8")
        return PLACEHOLDER.replace(template) { match ->
            val body = match.groupValues[1]
            when (body.first()) {
                '?', '&' -> body.drop(1).split(',')
                    .find { it in WORD_NAMES }
                    ?.let { "${body.first()}$it=$encoded" }
                    .orEmpty()
                else -> if (body.removeSuffix("?") in WORD_NAMES) encoded else ""
            }
        }
    }

    fun host(url: String): String = url.substringAfter("://").substringBefore('/').removePrefix("www.")

    private val URL.site get() = host.lowercase().removePrefix("www.")
    private val PLACEHOLDER = Regex("""\{([^{}]+)\}""")
    private val WORD_NAMES = setOf("searchTerms", "query", "q")
}
