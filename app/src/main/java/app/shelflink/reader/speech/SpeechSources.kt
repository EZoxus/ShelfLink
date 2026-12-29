package app.shelflink.reader.speech

import app.shelflink.reader.reading.PdfText
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.TextContentTokenizer
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.util.Language
import org.readium.r2.shared.util.tokenizer.DefaultTextContentTokenizer
import org.readium.r2.shared.util.tokenizer.TextUnit
import java.text.BreakIterator
import java.util.Locale

/** Reads an EPUB from [start]. It has its own copy of the open book, so the reader can be closed. */
class EpubSpeechSource(private val publication: Publication, start: Locator?, language: String?) : SpeechSource {

    private val tokenizer = TextContentTokenizer(
        language = language?.let(::Language),
        textTokenizerFactory = { DefaultTextContentTokenizer(TextUnit.Sentence, it) },
    )
    private val content = publication.content(start)
    private val forwards = content?.iterator()
    private val backwards = content?.iterator()

    override suspend fun next() = forwards?.nextOrNull()?.let(::sentences)

    override suspend fun previous() = backwards?.previousOrNull()?.let(::sentences)

    override suspend fun close() = publication.close()

    private fun sentences(element: Content.Element): List<Sentence> =
        if (element !is Content.TextElement) {
            emptyList()
        } else {
            tokenizer.tokenize(element).filterIsInstance<Content.TextElement>().flatMap { it.segments }
                .filter { segment -> segment.text.any(Char::isLetterOrDigit) }
                .map { Sentence(it.text, it.locator) }
        }
}

/** Reads a PDF, page by page. */
class PdfSpeechSource(
    private val text: PdfText,
    private val places: List<Locator>,
    startPage: Int,
    private val language: String?,
) : SpeechSource {

    private var after = startPage
    private var before = startPage - 1

    override suspend fun next() = if (after in places.indices) sentences(after++) else null

    override suspend fun previous() = if (before in places.indices) sentences(before--) else null

    override suspend fun close() = text.close()

    private suspend fun sentences(page: Int): List<Sentence> {
        val content = text.text(page)
        return splitSentences(content, language).map { Sentence(content.substring(it), places[page], it) }
    }
}

/** Signs that belong to the words after them. Others, such as rows of stars, aren't read aloud. */
private const val OPENING = "“”„‘’«»\"'([¿¡"

fun splitSentences(text: String, language: String?): List<IntRange> {
    val breaks = BreakIterator.getSentenceInstance(language?.let(Locale::forLanguageTag) ?: Locale.getDefault())
    breaks.setText(text)
    val sentences = mutableListOf<IntRange>()
    var start = breaks.first()
    var end = breaks.next()
    while (end != BreakIterator.DONE) {
        val part = text.substring(start, end)
        if (part.any(Char::isLetterOrDigit)) {
            val from = start + part.indexOfFirst { it.isLetterOrDigit() || it in OPENING }
            sentences += from until start + part.trimEnd().length
        }
        start = end
        end = breaks.next()
    }
    return sentences
}
