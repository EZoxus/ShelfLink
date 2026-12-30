package app.shelflink.reader.words

import app.shelflink.reader.catalog.DownloadRequest
import app.shelflink.reader.catalog.Http
import app.shelflink.reader.catalog.HttpResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.URLDecoder

/** Uses real answers of Wiktionary and MyMemory, saved on 30 December 2026. */
class WordsTest {

    /** Knows a few words in each edition. */
    private class FakeWiktionary(vararg words: Pair<String, String>) : Http {
        private val words = words.toMap()
        val asked = mutableListOf<String>()

        override suspend fun get(url: String): HttpResponse {
            val address = URLDecoder.decode(url, "UTF-8")
            asked += address
            val edition = address.substringAfter("//").take(2)
            val titles = Regex("titles=([^&]*)").find(address)?.groupValues?.get(1)
            val aboutMany = "prop=categories" in address
            val file = words["$edition:${titles ?: address.substringAfterLast('/')}"].takeIf { !aboutMany }
            return when {
                file != null -> answer(checkNotNull(WordsTest::class.java.getResourceAsStream("/words/$file")).readBytes())
                !aboutMany && titles == null -> HttpResponse(url, 404, "{}".toByteArray())
                else -> answer(
                    titles.orEmpty().split('|').joinToString(",", """{"query":{"pages":[""", "]}}") {
                        """{"title":"$it"${if ("$edition:$it" in words) ""","categories":[{}]""" else ""}}"""
                    }.toByteArray()
                )
            }
        }

        private fun answer(body: ByteArray) = HttpResponse("", 200, body)
        override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) = error("Not used")
    }

    private suspend fun FakeWiktionary.find(word: String, from: String?, language: String) = Dictionary(this).find(word, from, language)

    @Test
    fun `an English word is explained in English`() = runTest {
        val found = checkNotNull(FakeWiktionary("en:burning" to "en-burning.json").find("“Burning,”", "en-GB", "en"))
        assertEquals("burning", found.word)
        assertEquals(listOf("Adjective", "Noun"), found.kinds.map { it.name })
        assertTrue(found.kinds.toString(), found.kinds.all { kind -> kind.meanings.isNotEmpty() && kind.meanings.none { '<' in it } })
        assertEquals("https://en.wiktionary.org/wiki/burning", found.page)
    }

    @Test
    fun `an English word is explained in Turkish`() = runTest {
        val found = checkNotNull(FakeWiktionary("tr:run" to "tr-run.json").find("run", "en", "tr"))
        assertEquals(listOf("koşu", "kaçış", "acele", "kaçık (çorap)"), found.kinds.first().meanings)
    }

    @Test
    fun `a Turkish word is explained without examples and other words`() = runTest {
        val found = checkNotNull(FakeWiktionary("tr:göz" to "tr-goz.json").find("Göz’ün", "tr", "tr"))
        assertEquals("göz", found.word)
        assertEquals("(organlar) Görme organı.", found.kinds.first().meanings.first())
        assertTrue(found.kinds.flatMap { it.meanings }.none { "eş anlam" in it || "miyop" in it })
    }

    @Test
    fun `a form of a word leads to the word itself`() = runTest {
        // The Turkish page only says that this is a form of "ev". The meaning is on that page.
        val turkish = checkNotNull(FakeWiktionary("tr:evleri" to "tr-evleri.json", "tr:ev" to "tr-goz.json").find("evleri", "tr", "tr"))
        assertEquals("ev", turkish.word)
        val english = checkNotNull(FakeWiktionary("en:rivers" to "en-rivers.json", "en:river" to "en-burning.json").find("Rivers", "en", "en"))
        assertEquals("river", english.word)
    }

    @Test
    fun `endings are taken off when the dictionary doesn't know the form`() = runTest {
        val http = FakeWiktionary("tr:göz" to "tr-goz.json")
        assertEquals("göz", http.find("gözlerimizden", "tr", "tr")?.word)
        assertNull(http.find("zzqqy", "tr", "tr"))
    }

    @Test
    fun `a word that only looks the same in another language isn't used`() = runTest {
        // The page only has an English section, and the book is Turkish.
        val http = FakeWiktionary("tr:gelde" to "tr-run.json", "tr:gel" to "tr-goz.json")
        assertEquals("gel", http.find("gelde", "tr", "tr")?.word)
        // But if there's nothing better, the book may only be wrong about its language.
        assertEquals("run", FakeWiktionary("tr:run" to "tr-run.json").find("run", "tr", "tr")?.word)
    }

    @Test
    fun `falls back to the other edition`() = runTest {
        val found = checkNotNull(FakeWiktionary("en:masumiyet" to "en-masumiyet.json").find("Masumiyet", "tr", "tr"))
        assertEquals(listOf("innocence", "state of being innocent"), found.kinds.single().meanings)
    }

    @Test
    fun `guesses the word behind its forms`() {
        fun check(word: String, stem: String, language: String) = assertTrue("$word: ${wordStems(word, language)}", stem in wordStems(word, language))
        for ((word, stem) in listOf(
            "kitabı" to "kitap", "evlerinde" to "ev", "gidiyordu" to "gitmek", "ağacın" to "ağaç", "çocukluğumdan" to "çocukluk",
            "başlıyor" to "başlamak", "geldi" to "gelmek", "okuyacak" to "okumak", "annesiyle" to "anne",
            "söyledi" to "söylemek", "görünce" to "görmek", "seyrediyor" to "seyretmek", "gözlerimizden" to "göz",
        )) check(word, stem, "tr")
        for ((word, stem) in listOf("stopped" to "stop", "stories" to "story", "running" to "run", "making" to "make", "houses" to "house")) {
            check(word, stem, "en")
        }
        assertEquals("ıi", tidyWord("ıi", "tr"))
        assertEquals("ırmak", "Irmak".lowercase(localeFor("tr")))
    }

    @Test
    fun `sentences are translated in pieces that fit`() {
        val sentence = "The river was quiet that night, and nobody on the old boat said a word about it."
        val pieces = Translator.pieces(List(12) { sentence }.joinToString("\n"))
        assertTrue(pieces.size > 1 && pieces.all { it.toByteArray().size <= 450 })
        assertEquals(List(12) { sentence }.joinToString(" "), pieces.joinToString(" "))
        assertTrue(Translator.pieces("ş ".repeat(1000)).all { it.toByteArray().size <= 450 })
    }

    @Test
    fun `a problem isn't shown as if it were a translation`() = runTest {
        suspend fun translate(file: String): String {
            val http = object : Http {
                override suspend fun get(url: String): HttpResponse {
                    assertTrue(url, "langpair=en%7Ctr" in url)
                    return HttpResponse(url, 200, checkNotNull(WordsTest::class.java.getResourceAsStream("/words/$file")).readBytes())
                }
                override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) = error("Not used")
            }
            return Translator(http).translate("The river was quiet.", "en", "tr")
        }
        assertEquals("Nehir sakindi.", translate("translated.json"))
        assertTrue(runCatching { translate("mm-same.json") }.exceptionOrNull() is IOException)
    }
}
