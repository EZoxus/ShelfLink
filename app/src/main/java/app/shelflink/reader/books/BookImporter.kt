package app.shelflink.reader.books

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import app.shelflink.reader.data.BOOK_DETAILS
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.BookStore
import app.shelflink.reader.data.cleanTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.coverFitting
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

sealed interface ImportResult {
    data class Added(val book: Book) : ImportResult
    data class AlreadyAdded(val book: Book) : ImportResult
    data object Locked : ImportResult
    data object Unsupported : ImportResult
    data object Unreadable : ImportResult
    data object StorageProblem : ImportResult
}

/** Copies books into the app, so they keep working if the original file is moved or deleted. */
class BookImporter(
    private val context: Context,
    private val store: BookStore,
    private val opener: BookOpener,
) {
    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        var temp: File? = null
        try {
            temp = File.createTempFile("import", null, context.cacheDir)
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult.Unreadable
            val hash = copy(input, temp)
            val name = displayName(uri)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            importFile(temp, hash, name)
        } catch (e: FileNotFoundException) {
            ImportResult.Unreadable
        } catch (e: IOException) {
            ImportResult.StorageProblem
        } catch (e: SecurityException) {
            // The app that shared the file took back its permission.
            ImportResult.Unreadable
        } finally {
            temp?.delete()
        }
    }

    /** Adds a downloaded file. [name] is the title to use if the book has none. */
    suspend fun import(file: File, name: String, source: String? = null): ImportResult = withContext(Dispatchers.IO) {
        try {
            importFile(file, copy(file.inputStream(), target = null), name, source)
        } catch (e: IOException) {
            ImportResult.StorageProblem
        }
    }

    private suspend fun importFile(file: File, hash: String, name: String?, source: String? = null): ImportResult {
        store.get(hash)?.let { return ImportResult.AlreadyAdded(it) }

        val format = when (val kind = FileInspector.inspect(file)) {
            is FileKind.Readable -> kind.format
            FileKind.Locked -> return ImportResult.Locked
            FileKind.Unsupported -> return ImportResult.Unsupported
        }
        val publication = when (val result = opener.open(file, format)) {
            is OpenResult.Opened -> result.publication
            OpenResult.Locked -> return ImportResult.Locked
            OpenResult.Unreadable -> return ImportResult.Unreadable
        }
        val (book, cover) = try {
            val cover = publication.coverJpeg()
            publication.toBook(hash, format, name, hasCover = cover != null).copy(source = source) to cover
        } finally {
            publication.close()
        }
        store.add(book, file, cover)
        return ImportResult.Added(book)
    }

    /** Finds the series, and tidies the titles, of books that were added by an older version of the app. */
    suspend fun updateOldBooks() = withContext(Dispatchers.IO) {
        for (book in store.load().filter { it.detailsVersion < BOOK_DETAILS }) {
            val series = if (book.format == BookFormat.EPUB && book.series == null) {
                (opener.open(store.bookFile(book), book.format) as? OpenResult.Opened)?.publication?.let { publication ->
                    seriesOf(publication).also { publication.close() }
                }
            } else {
                null
            }
            store.update(book.id) {
                it.copy(
                    title = cleanTitle(it.title),
                    series = it.series ?: series?.first,
                    seriesNumber = it.seriesNumber ?: series?.second,
                    detailsVersion = BOOK_DETAILS,
                )
            }
        }
    }

    private fun seriesOf(publication: Publication): Pair<String, Double?>? =
        publication.metadata.belongsToSeries.firstOrNull { it.name.isNotBlank() }?.let { it.name.trim() to it.position }

    private fun Publication.toBook(id: String, format: BookFormat, name: String?, hasCover: Boolean): Book {
        val title = metadata.title?.takeIf { it.isNotBlank() }
        val series = seriesOf(this)
        return Book(
            id = id,
            // The title inside a PDF is often left over from the program that made it.
            title = when (format) {
                BookFormat.EPUB -> title ?: name
                BookFormat.PDF -> name ?: title
            }?.let(::cleanTitle) ?: id.take(8),
            author = metadata.authors.joinToString { it.name }.takeIf { it.isNotBlank() },
            format = format,
            hasCover = hasCover,
            language = metadata.languages.firstOrNull(),
            series = series?.first,
            seriesNumber = series?.second,
            detailsVersion = BOOK_DETAILS,
            addedAt = System.currentTimeMillis(),
        )
    }

    private suspend fun Publication.coverJpeg(): ByteArray? {
        val bitmap = coverFitting(Size(480, 720)) ?: return null
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            .toByteArray()
    }

    /** Reads all of [input], copies it to [target] if there is one, and returns its SHA-256. */
    private fun copy(input: InputStream, target: File?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        input.use {
            val hashed = DigestInputStream(input, digest)
            val output = target?.outputStream() ?: NullOutput
            output.use { hashed.copyTo(it) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** The name is only a fallback title, so an app that can't provide one isn't a problem. */
    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
}

/** [OutputStream.nullOutputStream] needs a newer Android version. */
private object NullOutput : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}
