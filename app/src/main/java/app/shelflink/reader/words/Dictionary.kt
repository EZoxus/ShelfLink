package app.shelflink.reader.words

import app.shelflink.reader.catalog.Http
import app.shelflink.reader.catalog.OpdsParser
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import java.io.IOException
import java.util.Locale

/** The meanings of a word as one kind of word, such as a verb. */
data class WordKind(val name: String, val meanings: List<String>)

data class WordEntry(
    /** The word in the dictionary, which can be another form of the one in the book. */
    val word: String,
    val kinds: List<WordKind>,
    /** The page of the dictionary that this is from. */
    val page: String,
)

/**
 * Looks words up in Wiktionary, the free dictionary that anyone can edit.
 *
 * The Turkish edition explains words in Turkish and the English one in English, and both know words
 * of many languages. Only the word itself is sent.
 */
class Dictionary(private val http: Http) {

    /** What one page says: meanings, or only which word this is a form of. */
    private class Page(
        val kinds: List<WordKind>,
        val base: String?,
        /** Whether it's about a word of the book's language, and not one that only looks the same. */
        val fits: Boolean,
    )

    /**
     * Returns null if the word isn't in the dictionary. Throws an [IOException] without a connection.
     *
     * [bookLanguage] is the language of the word, and [language] the one to explain it in.
     */
    suspend fun find(text: String, bookLanguage: String?, language: String): WordEntry? {
        val from = bookLanguage?.substringBefore('-')?.lowercase()
        val editions = if (language == "tr") listOf(Turkish, English) else listOfNotNull(English, Turkish.takeIf { from == "tr" })
        for (edition in editions) find(text, from, edition)?.let { return it }
        return null
    }

    private suspend fun find(text: String, from: String?, edition: Edition): WordEntry? {
        val word = tidyWord(text, from).ifEmpty { return null }
        val small = word.lowercase(localeFor(from))
        // Names and German nouns are only found with their capital letter.
        val pages = listOf(small, word).distinct().mapNotNull { form -> load(form, from, edition)?.let { form to it } }
        pages.firstOrNull { it.second.fits }?.let { (form, page) -> entry(form, page, from, edition)?.let { return it } }
        val stems = wordStems(small, from)
        if (stems.isNotEmpty()) {
            val known = baseWords(stems, checkNotNull(from), edition)
            val stem = stems.firstOrNull { it in known }
            if (stem != null) load(stem, from, edition)?.let { entry(stem, it, from, edition) }?.let { return it }
        }
        // Books don't always say their language correctly.
        return pages.firstNotNullOfOrNull { (form, page) -> entry(form, page, from, edition) }
    }

    private suspend fun entry(word: String, page: Page, from: String?, edition: Edition): WordEntry? {
        // "Rivers" is only "plural of river", so go on to what a river is.
        val base = page.base?.takeIf { it != word }
        val basePage = base?.let { load(it, from, edition) }?.takeIf { it.kinds.isNotEmpty() }
        return when {
            basePage != null -> WordEntry(base, basePage.kinds, edition.page(base))
            page.kinds.isNotEmpty() -> WordEntry(word, page.kinds, edition.page(word))
            else -> null
        }
    }

    private suspend fun load(word: String, from: String?, edition: Edition): Page? {
        val response = http.get(edition.address(word))
        if (response.status == 404) return null
        if (!response.isSuccess) throw IOException("The dictionary answered ${response.status}")
        return edition.read(parse(response.body), from)
    }

    /**
     * Those of [words] that are words of their own in the language [from]. Asking only whether there's a
     * page isn't enough: "geld" has one because it's German, and would be found for the Turkish "geldi".
     */
    private suspend fun baseWords(words: List<String>, from: String, edition: Edition): Set<String> {
        val url = edition.query()
            .addQueryParameter("prop", "categories").addQueryParameter("cllimit", "max")
            .addQueryParameter("clcategories", edition.baseWords(from) ?: return emptySet())
            .addQueryParameter("titles", words.take(50).joinToString("|")).build()
        val response = http.get(url.toString())
        if (!response.isSuccess) throw IOException("The dictionary answered ${response.status}")
        val pages = parse(response.body)["query"]?.jsonObject?.get("pages") as? JsonArray ?: return emptySet()
        return pages.map { it.jsonObject }.filter { "categories" in it }.mapNotNull { it.text("title") }.toSet()
    }

    private fun parse(body: ByteArray): JsonObject = try {
        Json.parseToJsonElement(body.decodeToString()).jsonObject
    } catch (e: SerializationException) {
        throw IOException(e)
    } catch (e: IllegalArgumentException) {
        throw IOException(e)
    }

    private abstract class Edition(private val host: String) {
        fun url(): HttpUrl.Builder = HttpUrl.Builder().scheme("https").host(host)
        fun query(): HttpUrl.Builder = url().addPathSegments("w/api.php")
            .addQueryParameter("action", "query").addQueryParameter("format", "json").addQueryParameter("formatversion", "2")
        fun page(word: String) = url().addPathSegment("wiki").addPathSegment(word).build().toString()

        /** The category that all words of a language are in, but not their other forms. */
        abstract fun baseWords(language: String): String?
        abstract fun address(word: String): String
        abstract fun read(json: JsonObject, from: String?): Page?
    }

    private object English : Edition("en.wiktionary.org") {
        private val BASE = Regex("form-of-definition-link.*?href=\"/wiki/([^\"#]+)")

        override fun baseWords(language: String) = when (language) {
            "tr" -> "Category:Turkish lemmas"
            "en" -> "Category:English lemmas"
            else -> null
        }

        override fun address(word: String) = url().addPathSegments("api/rest_v1/page/definition").addPathSegment(word).build().toString()

        override fun read(json: JsonObject, from: String?): Page? {
            val fits = from == null || from in json
            val section = (json[from] ?: json["en"] ?: json["tr"] ?: json.values.firstOrNull()) as? JsonArray ?: return null
            var base: String? = null
            val kinds = section.map { it.jsonObject }.map { kind ->
                val definitions = kind["definitions"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.text("definition") }
                if (base == null) base = definitions.firstNotNullOfOrNull { BASE.find(it) }?.groupValues?.get(1)
                WordKind(
                    kind.text("partOfSpeech").orEmpty(),
                    definitions.filterNot { "form-of-definition" in it }.map { OpdsParser.plainText(it).lines().first() },
                )
            }.short()
            return Page(kinds, base?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8").replace('_', ' ') }.takeIf { kinds.isEmpty() }, fits)
        }
    }

    private object Turkish : Edition("tr.wiktionary.org") {
        private val LANGUAGES = mapOf(
            "tr" to "Türkçe", "en" to "İngilizce", "de" to "Almanca", "fr" to "Fransızca", "es" to "İspanyolca",
            "it" to "İtalyanca", "pt" to "Portekizce", "nl" to "Felemenkçe", "ru" to "Rusça", "la" to "Latince",
        )
        private val KINDS = setOf(
            "Ad", "Özel ad", "Eylem", "Ön ad", "Önad", "Sıfat", "Belirteç", "Zarf", "Adıl", "Zamir", "Bağlaç", "İlgeç",
            "Edat", "Ünlem", "Sayı", "Kısaltma", "Deyim", "Atasözü", "Ek", "Ön ek", "Son ek", "Belirleyici",
        )
        private val HEADING = Regex("^(=+)\\s*(.*?)\\s*=+$")
        private val BASE = Regex("^(.+?) (?:sözcüğünün|kelimesinin|eyleminin|fiilinin) (?:.* )?çekimi")
        // Other words, and sentences that use the word.
        private val NOT_A_MEANING = Regex("^([ \"“].*|(eş|zıt|üst|alt|yan) (anlam|kavram).*|.* — .*|Heceleme.*|IPA.*)$")

        override fun baseWords(language: String) = LANGUAGES[language]?.let { "Kategori:$it sözcükler" }

        override fun address(word: String) = query()
            .addQueryParameter("prop", "extracts").addQueryParameter("explaintext", "1").addQueryParameter("redirects", "1")
            .addQueryParameter("titles", word).build().toString()

        override fun read(json: JsonObject, from: String?): Page? {
            val text = (json["query"]?.jsonObject?.get("pages") as? JsonArray)?.firstOrNull()?.jsonObject?.text("extract") ?: return null
            val sections = mutableMapOf<String, MutableList<WordKind>>()
            var language = ""
            var lines: MutableList<String>? = null
            for (line in text.lines()) {
                val heading = HEADING.find(line)
                if (heading != null) {
                    val name = heading.groupValues[2]
                    if (heading.groupValues[1].length == 2) language = name
                    lines = if (name.replace(Regex(" \\d+$"), "") in KINDS) {
                        mutableListOf<String>().also { sections.getOrPut(language) { mutableListOf() } += WordKind(name, it) }
                    } else {
                        null
                    }
                } else if (line.isNotBlank()) {
                    lines?.add(line)
                }
            }
            val name = LANGUAGES[from]
            val fits = name == null || name in sections
            val section = sections[name] ?: sections["Türkçe"].takeIf { from == null } ?: sections.values.firstOrNull() ?: return null
            // The first line of each kind only repeats the word itself.
            val said = section.map { kind -> WordKind(kind.name, kind.meanings.drop(1)) }
            val base = said.firstNotNullOfOrNull { kind -> kind.meanings.firstNotNullOfOrNull { BASE.find(it) } }?.groupValues?.get(1)
            if (base != null && said.all { kind -> kind.meanings.firstOrNull()?.let(BASE::containsMatchIn) != false }) return Page(emptyList(), base, fits)
            return Page(said.map { kind -> WordKind(kind.name, kind.meanings.filterNot(NOT_A_MEANING::matches).map { it.trim() }) }.short(), null, fits)
        }
    }

    private companion object {
        fun JsonObject.text(name: String) = (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.jsonPrimitive?.contentOrNull

        /** Enough to understand a sentence. The rest is one tap away, on the dictionary's own page. */
        fun List<WordKind>.short() = map { kind -> kind.copy(meanings = kind.meanings.filter { it.isNotBlank() }.take(4)) }
            .filter { it.meanings.isNotEmpty() }.take(3)
    }
}

fun localeFor(language: String?): Locale = if (language == null) Locale.ROOT else Locale.forLanguageTag(language)

/** The word without quotes, commas, and the ending that Turkish writes after an apostrophe. */
fun tidyWord(text: String, language: String?): String {
    val word = text.trim().trim { !it.isLetterOrDigit() }.replace('’', '\'')
    return when (language) {
        "tr" -> word.substringBefore('\'')
        "en" -> word.removeSuffix("'s")
        else -> word
    }
}
