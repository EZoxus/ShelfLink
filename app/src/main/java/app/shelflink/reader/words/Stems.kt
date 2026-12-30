package app.shelflink.reader.words

/**
 * Shorter words that [word] could be a form of, with the most likely one first.
 *
 * These are only guesses. The dictionary then says which of them exist.
 */
fun wordStems(word: String, language: String?): List<String> = when (language) {
    "tr" -> turkishStems(word)
    "en" -> englishStems(word)
    else -> emptyList()
}

private fun englishStems(word: String) = buildList {
    fun cut(ending: String, vararg replacements: String) {
        if (word.endsWith(ending) && word.length - ending.length >= 2) replacements.forEach { add(word.dropLast(ending.length) + it) }
    }
    cut("ies", "y")
    cut("es", "e", "")
    cut("s", "")
    cut("ied", "y")
    cut("ed", "e", "")
    cut("ing", "", "e")
    cut("ly", "")
    // "Stopped" and "running"
    for (ending in listOf("ed", "ing")) {
        val stem = word.removeSuffix(ending)
        if (stem != word && stem.length >= 3 && stem.last() == stem[stem.length - 2]) add(stem.dropLast(1))
    }
}.distinct()

/** Each ending with all the vowels it can have: "A" is a or e, and "I" is ı, i, u or ü. */
private fun endings(vararg patterns: String): List<String> = patterns.flatMap { pattern ->
    var forms = listOf("")
    for (letter in pattern) {
        val choices = when (letter) {
            'A' -> "ae"
            'I' -> "ıiuü"
            'D' -> "dt"
            'C' -> "cç"
            else -> letter.toString()
        }
        forms = forms.flatMap { start -> choices.map { start + it } }
    }
    forms
}.distinct()

private val OF_NOUNS = endings(
    "lAr", "Im", "m", "In", "n", "I", "sI", "yI", "nI", "A", "yA", "nA", "DA", "nDA", "DAn", "nDAn", "nIn", "lA", "ylA",
    "ImIz", "mIz", "InIz", "nIz", "ki", "DIr", "CA", "yDI", "DI", "ymIş", "ysA",
)
private val OF_VERBS = endings(
    "Iyor", "yor", "DI", "mIş", "AcAk", "AcAğ", "yAcAk", "yAcAğ", "r", "Ar", "Ir", "sA", "mA", "mI", "mAz", "ArAk", "yArAk", "Ip",
    "yIp", "IncA", "yIncA", "An", "yAn", "DIk", "DIğ", "mAlI", "mAk", "Am", "yAm", "Abil", "yAbil", "mAdAn",
    "Im", "m", "In", "n", "k", "Iz", "sIn", "InIz", "nIz", "sInIz", "lAr", "I", "nI", "A", "nA", "DA", "nDA", "DAn", "nDAn",
)
/** Endings that nouns don't have. */
private val ONLY_VERBS = Regex("[ıiuü]yor|aca[kğ]|ece[kğ]|[ıiuü]nc[ae]$|arak$|erek$|m[ıiuü]ş|rken$")
private const val VOWELS = "aeıioöuü"

private fun turkishStems(word: String): List<String> {
    val nouns = shorten(word, OF_NOUNS).flatMap { listOf(it.hardened(), it) }
    val verbs = shorten(word, OF_VERBS).flatMap { stem ->
        val vowel = stem.lastOrNull { it in VOWELS } ?: return@flatMap emptyList()
        val back = vowel in "aıou"
        val end = if (back) "mak" else "mek"
        // "Başlıyor" lost the last letter of "başla".
        listOf(stem + end) + if (stem.last() in VOWELS) emptyList() else listOf(stem + (if (back) "a" else "e") + end)
    }
    // "Gid" comes from "gitmek". For longer words that's rare, and "söyledi" isn't from "söyletmek".
    val hardVerbs = shorten(word, OF_VERBS).filter { it.last() == 'd' }.sortedBy { it.length }.mapNotNull { stem ->
        stem.lastOrNull { it in VOWELS }?.let { stem.hardened() + if (it in "aıou") "mak" else "mek" }
    }
    val (short, long) = hardVerbs.partition { it.length <= 6 }
    val allVerbs = (short + verbs).distinct().take(28) + long.take(2)
    val someNouns = nouns.distinct().take(20)
    return (if (ONLY_VERBS.containsMatchIn(word)) allVerbs + someNouns else someNouns + allVerbs).filter { it != word }.distinct()
}

/** The word without one to four endings, longest first. */
private fun shorten(word: String, endings: List<String>): List<String> {
    val found = linkedSetOf<String>()
    var latest = setOf(word)
    repeat(4) {
        latest = latest.flatMap { form -> endings.filter { form.endsWith(it) && form.length - it.length >= 2 }.map { form.dropLast(it.length) } }.toSet() - found
        found += latest
    }
    return found.filter { stem -> stem.any { it in VOWELS } }.sortedByDescending { it.length }
}

/** "Kitab" is how "kitap" is written before a vowel. */
private fun String.hardened(): String = when (last()) {
    'b' -> dropLast(1) + 'p'
    'c' -> dropLast(1) + 'ç'
    'd' -> dropLast(1) + 't'
    'ğ' -> dropLast(1) + 'k'
    else -> this
}
