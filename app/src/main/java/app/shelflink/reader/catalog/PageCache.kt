package app.shelflink.reader.catalog

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Keeps the pages of libraries on the phone, so that one that was seen before opens at once.
 *
 * The files are in the cache folder, so Android removes them when it needs the space.
 */
class PageCache(
    private val dir: File,
    private val maxBytes: Long = 30L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Saved(
        /** Where the page was found, after any redirects. */
        val url: String,
        val body: ByteArray,
        val age: Long,
    )

    fun read(url: String): Saved? = try {
        val file = file(url)
        if (!file.exists()) {
            null
        } else {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val savedAt = input.readLong()
                Saved(input.readUTF(), input.readBytes(), age = now() - savedAt)
            }
        }
    } catch (e: IOException) {
        null
    }

    /** A page that can't be saved isn't a problem. It's just loaded again next time. */
    @Synchronized
    fun write(url: String, response: HttpResponse) {
        try {
            dir.mkdirs()
            val temp = File(dir, "new")
            DataOutputStream(temp.outputStream().buffered()).use { output ->
                output.writeLong(now())
                output.writeUTF(response.url)
                output.write(response.body)
            }
            temp.renameTo(file(url))
            trim()
        } catch (e: IOException) {
            return
        }
    }

    @Synchronized
    fun clear() {
        dir.deleteRecursively()
    }

    private fun trim() {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var size = 0L
        for (file in files) {
            size += file.length()
            if (size > maxBytes) file.delete()
        }
    }

    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(dir, hash.joinToString("") { "%02x".format(it) })
    }
}
