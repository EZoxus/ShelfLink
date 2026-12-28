package app.shelflink.reader.catalog

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class HttpResponse(
    /** The final address, after any redirects. */
    val url: String,
    val status: Int,
    val body: ByteArray,
) {
    val isSuccess get() = status in 200..299
}

/** Methods throw an [IOException] when the server can't be reached. */
interface Http {
    suspend fun get(url: String): HttpResponse

    /** Saves the response in [target]. [onProgress] gets a value from 0 to 1, if it's known. */
    suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit)
}

class UrlConnectionHttp : Http {

    override suspend fun get(url: String): HttpResponse = request(url) { connection, status ->
        val body = (if (status < 400) connection.inputStream else connection.errorStream)
            ?.use { it.readUpTo(MAX_PAGE_SIZE) }
        HttpResponse(connection.url.toString(), status, body ?: ByteArray(0))
    }

    override suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit): Unit =
        request(url) { connection, status ->
            if (status !in 200..299) throw IOException("The server answered $status")
            val total = connection.contentLengthLong
            onProgress(if (total > 0) 0f else null)
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                    if (total > 0 && done < total) throw IOException("The download was cut off")
                }
            }
        }

    private suspend fun <T> request(
        url: String,
        read: suspend CoroutineScope.(HttpURLConnection, Int) -> T,
    ): T = withContext(Dispatchers.IO) {
        var address = url
        repeat(MAX_REDIRECTS) {
            val connection = URL(address).openConnection() as? HttpURLConnection
                ?: throw IOException("Not a web address")
            try {
                // Android doesn't follow redirects between http and https by itself.
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "ShelfLink")
                connection.setRequestProperty("Accept", ACCEPT)
                val status = connection.responseCode
                val location = connection.getHeaderField("Location")
                if (status !in REDIRECTS || location == null) {
                    return@withContext read(this, connection, status)
                }
                address = Urls.resolve(address, location) ?: throw IOException("Bad redirect")
            } catch (e: IllegalArgumentException) {
                // Android throws this for some addresses that can't exist.
                throw IOException(e)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) return output.toByteArray()
            output.write(buffer, 0, read)
            if (output.size() > limit) throw IOException("The page is too large")
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 10
        const val MAX_PAGE_SIZE = 16 * 1024 * 1024
        const val ACCEPT = "application/opds+json, application/atom+xml, */*;q=0.8"
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
