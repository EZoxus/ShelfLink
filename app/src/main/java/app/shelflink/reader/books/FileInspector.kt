package app.shelflink.reader.books

import app.shelflink.reader.data.BookFormat
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

sealed interface FileKind {
    data class Readable(val format: BookFormat) : FileKind

    /** A lending ticket or a book that only its seller's own app can unlock. */
    data object Locked : FileKind

    data object Unsupported : FileKind
}

/**
 * Works out what a file is from its contents.
 *
 * Names and declared types can't be trusted: websites often send a login page in place of a book.
 */
object FileInspector {

    private const val HEADER_SIZE = 4096

    /** A page with a sign-in or a question, sent in place of a book. */
    fun isWebPage(file: File): Boolean {
        val start = header(file).trimStart { it.isWhitespace() || it in "\u00EF\u00BB\u00BF" }.take(200).lowercase()
        return start.startsWith("<!doctype html") || start.startsWith("<html")
    }

    fun inspect(file: File): FileKind {
        val header = header(file)
        return when {
            // The PDF format allows some bytes before the marker.
            header.take(1024).contains("%PDF-") -> FileKind.Readable(BookFormat.PDF)
            header.startsWith("PK") -> inspectZip(file)
            header.contains("<fulfillmentToken") -> FileKind.Locked
            else -> FileKind.Unsupported
        }
    }

    private fun header(file: File): String =
        file.inputStream().use { input ->
            val buffer = ByteArray(HEADER_SIZE)
            var length = 0
            while (length < buffer.size) {
                val read = input.read(buffer, length, buffer.size - length)
                if (read < 0) break
                length += read
            }
            String(buffer, 0, length, Charsets.ISO_8859_1)
        }

    private fun inspectZip(file: File): FileKind = try {
        ZipFile(file).use { zip ->
            when {
                zip.getEntry("META-INF/container.xml") == null -> FileKind.Unsupported
                // Adobe and LCP licences. An encryption.xml on its own isn't a lock:
                // it's also used for protecting embedded fonts.
                zip.getEntry("META-INF/rights.xml") != null -> FileKind.Locked
                zip.getEntry("META-INF/license.lcpl") != null -> FileKind.Locked
                else -> FileKind.Readable(BookFormat.EPUB)
            }
        }
    } catch (e: IOException) {
        FileKind.Unsupported
    }
}
