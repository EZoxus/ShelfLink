package app.shelflink.reader.reading

import java.text.Normalizer

/** Makes small and capital letters, and letters with and without accents, the same. Keeps the length. */
fun String.foldForSearch(): String {
    val folded = CharArray(length)
    for (index in indices) {
        val letter = this[index]
        folded[index] = when {
            letter.isWhitespace() -> ' '
            letter.code < 128 -> letter.lowercaseChar()
            letter == '’' || letter == '‘' -> '\''
            letter == '“' || letter == '”' -> '"'
            letter == 'ı' || letter == 'İ' -> 'i'
            letter.isLetter() -> Normalizer.normalize(letter.toString(), Normalizer.Form.NFD)[0].lowercaseChar()
            else -> letter
        }
    }
    return String(folded)
}

/** The end of this text, without half a word at the start. */
fun String.lastWords(limit: Int): String {
    if (length <= limit) return trimStart()
    val end = takeLast(limit)
    if (this[length - limit - 1].isWhitespace()) return "…" + end.trimStart()
    val space = end.indexOfFirst { it.isWhitespace() }
    return if (space < 0) end else "…" + end.substring(space).trimStart()
}

/** The start of this text, without half a word at the end. */
fun String.firstWords(limit: Int): String {
    if (length <= limit) return trimEnd()
    val start = take(limit)
    if (this[limit].isWhitespace()) return start.trimEnd() + "…"
    val space = start.indexOfLast { it.isWhitespace() }
    return if (space < 0) start else start.substring(0, space).trimEnd() + "…"
}

/** Finds every place of [words] in this text. */
fun String.findAll(words: String): List<IntRange> {
    val wanted = words.trim().foldForSearch()
    if (wanted.isEmpty()) return emptyList()
    val text = foldForSearch()
    val found = mutableListOf<IntRange>()
    var from = text.indexOf(wanted)
    while (from >= 0) {
        found += from until from + wanted.length
        from = text.indexOf(wanted, from + wanted.length)
    }
    return found
}
