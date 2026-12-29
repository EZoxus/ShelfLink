package app.shelflink.reader.reading

import android.content.Context
import app.shelflink.reader.data.PageBox
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.StringWriter
import java.text.BreakIterator

/** The text of one page, with the place of every letter. */
class PageText(val text: String, private val boxes: List<PageBox?>) {

    /** One box for each line of the text in [range]. */
    fun lines(range: IntRange): List<PageBox> {
        val lines = mutableListOf<PageBox>()
        for (box in range.mapNotNull { boxes.getOrNull(it) }) {
            val line = lines.lastOrNull()
            val middle = (box.top + box.bottom) / 2
            if (line != null && middle in line.top..line.bottom && box.left >= line.left) {
                lines[lines.lastIndex] = PageBox(
                    line.left, minOf(line.top, box.top), maxOf(line.right, box.right), maxOf(line.bottom, box.bottom),
                )
            } else {
                lines += box
            }
        }
        return lines
    }

    /** The letter closest to a point, or null if there is none nearby. */
    fun letterAt(x: Float, y: Float, reach: Float = 0.05f): Int? {
        var best: Int? = null
        var shortest = reach * reach
        boxes.forEachIndexed { index, box ->
            if (box == null) return@forEachIndexed
            val dx = maxOf(box.left - x, x - box.right, 0f)
            val dy = maxOf(box.top - y, y - box.bottom, 0f)
            val distance = dx * dx + dy * dy
            if (distance < shortest) {
                shortest = distance
                best = index
            }
        }
        return best
    }

    fun wordAt(letter: Int): IntRange {
        val words = BreakIterator.getWordInstance()
        words.setText(text)
        val end = words.following(letter).takeIf { it != BreakIterator.DONE } ?: text.length
        val start = words.previous().takeIf { it != BreakIterator.DONE } ?: 0
        return start until end
    }
}

/** Reads the text inside a PDF, for searching, selecting and reading aloud. */
class PdfText(private val context: Context, private val file: File, private val saved: File) {

    private val mutex = Mutex()
    private var document: PDDocument? = null
    private var lastPage: Pair<Int, PageText>? = null
    private var closed = false

    /** The text of a page, counted from 0. Empty for a scanned page. */
    suspend fun text(page: Int): String {
        val copy = File(saved, "$page.txt")
        withContext(Dispatchers.IO) { if (copy.exists()) copy.readText() else null }?.let { return it }
        return page(page).text
    }

    suspend fun page(page: Int): PageText = mutex.withLock {
        lastPage?.takeIf { it.first == page }?.let { return it.second }
        withContext(Dispatchers.IO) {
            val result = try {
                // Opened first, because the reader can't be made before the PDF library is ready.
                val document = open()
                PageReader().read(document, page)
            } catch (e: IOException) {
                EMPTY
            } catch (e: RuntimeException) {
                // Damaged files make the PDF library fail in many ways. The page itself can
                // often still be shown, so only its text is missing.
                EMPTY
            }
            try {
                saved.mkdirs()
                File(saved, "$page.txt").writeText(result.text)
            } catch (e: IOException) {
                // It's only a copy that saves time.
            }
            lastPage = page to result
            result
        }
    }

    suspend fun close() = mutex.withLock {
        closed = true
        withContext(Dispatchers.IO) { document?.close() }
        document = null
    }

    private fun open(): PDDocument {
        if (closed) throw IOException("Closed")
        return document ?: run {
            PDFBoxResourceLoader.init(context)
            // Large books would need more memory than a phone gives to one app.
            PDDocument.load(file, MemoryUsageSetting.setupMixed(16L * 1024 * 1024).setTempDir(context.cacheDir))
                .also { document = it }
        }
    }

    private companion object {
        val EMPTY = PageText("", emptyList())
    }
}

/** Collects the letters of a page in reading order, and puts words that were split at a line's end back together. */
private class PageReader : PDFTextStripper() {

    private val text = StringBuilder()
    private val boxes = mutableListOf<PageBox?>()
    private var afterHyphen = false

    fun read(document: PDDocument, page: Int): PageText {
        startPage = page + 1
        endPage = page + 1
        writeText(document, StringWriter())
        return PageText(text.toString(), boxes)
    }

    override fun writeString(string: String, positions: List<TextPosition>) {
        for (position in positions) {
            val letters = position.unicode ?: continue
            val sideways = position.rotation % 180 != 0
            val width = if (sideways) position.pageHeight else position.pageWidth
            val height = if (sideways) position.pageWidth else position.pageHeight
            val part = position.width / letters.length
            letters.forEachIndexed { index, letter ->
                val left = position.x + part * index
                add(
                    letter,
                    PageBox(
                        left / width,
                        (position.y - position.heightDir * 1.3f) / height,
                        (left + part) / width,
                        (position.y + position.heightDir * 0.35f) / height,
                    ),
                )
            }
        }
    }

    override fun writeWordSeparator() = separate(' ')

    override fun writeLineSeparator() {
        afterHyphen = text.length > 1 && text.last() == '-' && text[text.length - 2].isLetter()
        separate(' ')
    }

    override fun writeParagraphSeparator() {
        afterHyphen = false
        separate('\n')
    }

    override fun writeParagraphStart() = Unit
    override fun writeParagraphEnd() = Unit

    private fun add(letter: Char, box: PageBox?) {
        if (afterHyphen && letter.isLowerCase()) {
            // Remove the hyphen and the space after it.
            repeat(2) {
                text.setLength(text.length - 1)
                boxes.removeAt(boxes.lastIndex)
            }
        }
        afterHyphen = false
        if (letter.isWhitespace()) return separate(' ')
        text.append(letter)
        boxes += box
    }

    private fun separate(with: Char) {
        if (text.isEmpty()) return
        if (text.last().isWhitespace()) {
            if (with == '\n') text.setCharAt(text.length - 1, with)
            return
        }
        text.append(with)
        boxes += null
    }
}
