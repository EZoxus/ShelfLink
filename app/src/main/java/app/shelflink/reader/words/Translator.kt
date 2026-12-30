package app.shelflink.reader.words

import app.shelflink.reader.catalog.Http
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import java.io.IOException

/** The free service has a limit for each day, and it has been reached. */
class TranslationLimitException : IOException("The day's limit has been reached")

/** Translates a few sentences with MyMemory, a free online service. It's only used when someone asks for it. */
class Translator(private val http: Http) {

    /** Throws an [IOException] if it doesn't work. [from] can be null if the language isn't known. */
    suspend fun translate(text: String, from: String?, to: String): String =
        pieces(text).map { translatePiece(it, from, to) }.joinToString(" ")

    private suspend fun translatePiece(text: String, from: String?, to: String): String {
        val url = HttpUrl.Builder().scheme("https").host("api.mymemory.translated.net").addPathSegment("get")
            .addQueryParameter("q", text)
            .addQueryParameter("langpair", "${from ?: "Autodetect"}|$to")
            .build()
        val response = http.get(url.toString())
        if (response.status == 429) throw TranslationLimitException()
        if (!response.isSuccess) throw IOException("The translator answered ${response.status}")
        val answer = try {
            Json.parseToJsonElement(response.body.decodeToString()).jsonObject
        } catch (e: SerializationException) {
            throw IOException(e)
        }
        // Problems are written where the translation should be, and only this number tells them apart.
        val status = answer["responseStatus"]?.jsonPrimitive?.contentOrNull
        if (status == "429" || answer["quotaFinished"]?.jsonPrimitive?.contentOrNull == "true") throw TranslationLimitException()
        val translated = answer["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.contentOrNull
        if (status != "200" || translated.isNullOrBlank()) throw IOException("No translation: $status")
        return translated
    }

    companion object {
        const val MAX_LENGTH = 1500
        private const val PIECE = 450
        private val SENTENCES = Regex("(?<=[.!?…])\\s+")

        /** The service takes 500 bytes at a time, so longer text is cut between sentences, or else between words. */
        fun pieces(text: String): List<String> {
            val parts = text.trim().replace(Regex("\\s+"), " ").split(SENTENCES).flatMap { if (it.size() > PIECE) it.split(' ') else listOf(it) }
            val pieces = mutableListOf<String>()
            for (part in parts) {
                val last = pieces.lastOrNull()
                if (last != null && last.size() + part.size() < PIECE) pieces[pieces.lastIndex] = "$last $part" else pieces += part
            }
            return pieces.filter { it.isNotEmpty() }
        }

        private fun String.size() = toByteArray().size
    }
}
