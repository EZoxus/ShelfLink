package app.shelflink.reader.data

import java.util.Locale

private val EXTENSION = Regex("(?i)\\.(epub|pdf)$")
private val COPY_NUMBER = Regex("\\s*\\(\\d{1,2}\\)$")
private val SPACES = Regex("\\s+")
private const val TURKISH = "çğışöüÇĞİŞÖÜ"
private val SMALL_WORDS = setOf(
    "a", "an", "and", "as", "at", "by", "for", "from", "in", "of", "on", "or", "the", "to", "with", "ve", "ile",
)

/**
 * Turns the name of a file, such as "the-great-gatsby", into a title.
 *
 * Titles that a person wrote stay as they are. That includes ones with a hyphen, like "Catch-22".
 */
fun cleanTitle(name: String): String {
    val plain = name.trim().replace(EXTENSION, "").replace(COPY_NUMBER, "").trim().ifEmpty { return name.trim() }
    if (plain.any { it.isWhitespace() }) return plain.replace(SPACES, " ")
    val separators = when {
        "%20" in plain -> plain.replace("%20", " ").replace('_', ' ')
        '_' in plain -> plain.replace('_', ' ')
        plain.count { it == '-' } >= 2 -> plain.replace('-', ' ')
        plain.count { it == '+' } >= 2 -> plain.replace('+', ' ')
        else -> return plain
    }
    val words = separators.split(' ').filter { it.isNotEmpty() }
    // Dates and book numbers also have hyphens, and need them.
    if (words.count { word -> word.any(Char::isLetter) } < 2) return plain
    val isLowercase = words.none { word -> word.any(Char::isUpperCase) }
    if (!isLowercase) return words.joinToString(" ")
    val locale = if (plain.any { it in TURKISH }) Locale.forLanguageTag("tr") else Locale.ROOT
    return words.mapIndexed { index, word ->
        if (index > 0 && word in SMALL_WORDS) word else word.replaceFirstChar { it.titlecase(locale) }
    }.joinToString(" ")
}
