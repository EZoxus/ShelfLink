package app.shelflink.reader.books

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.BookStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.coverFitting
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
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
            val hash = copy(uri, temp) ?: return@withContext ImportResult.Unreadable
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

    private suspend fun importFile(file: File, hash: String, name: String?): ImportResult {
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
            publication.toBook(hash, format, name, hasCover = cover != null) to cover
        } finally {
            publication.close()
        }
        store.add(book, file, cover)
        return ImportResult.Added(book)
    }

    private fun Publication.toBook(id: String, format: BookFormat, name: String?, hasCover: Boolean): Book {
        val title = metadata.title?.takeIf { it.isNotBlank() }
        return Book(
            id = id,
            // The title inside a PDF is often left over from the program that made it.
            title = when (format) {
                BookFormat.EPUB -> title ?: name
                BookFormat.PDF -> name ?: title
            } ?: id.take(8),
            author = metadata.authors.joinToString { it.name }.takeIf { it.isNotBlank() },
            format = format,
            hasCover = hasCover,
            addedAt = System.currentTimeMillis(),
        )
    }

    private suspend fun Publication.coverJpeg(): ByteArray? {
        val bitmap = coverFitting(Size(480, 720)) ?: return null
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            .toByteArray()
    }

    /** Copies the file and returns its SHA-256, or null if it can't be opened. */
    private fun copy(uri: Uri, target: File): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use {
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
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
