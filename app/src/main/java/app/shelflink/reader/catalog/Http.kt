package app.shelflink.reader.catalog

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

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

    /** Connects to the server of [url] ahead of time, so the next request doesn't have to wait for that. */
    suspend fun connect(url: String) = Unit

    /** Saves the response in [target]. [onProgress] gets a value from 0 to 1, if it's known. */
    suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit)
}

/** What to download. A website often only gives the file to the browser that asked for it. */
data class DownloadRequest(
    val url: String,
    val userAgent: String? = null,
    val referer: String? = null,
    /** Returns the browser's cookies for an address. Asked again after every redirect. */
    val cookies: ((url: String) -> String?)? = null,
)

/** The server answered, but not with a file. */
class HttpStatusException(val status: Int) : IOException("The server answered $status")

/**
 * Creates the one client that the whole app shares.
 *
 * Setting up a secure connection takes several trips to the server, so sharing one client, and
 * with it the open connections, is what makes a page with many covers load quickly.
 */
fun createHttpClient(signInHeader: (HttpUrl) -> String? = { null }): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 8 })
        // A network interceptor runs again for each redirect, so a password only ever goes to the
        // server that it belongs to.
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val header = signInHeader(request.url)
            chain.proceed(
                if (header == null) request else request.newBuilder().header("Authorization", header).build()
            )
        }
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val cookies = request.tag(DownloadRequest::class.java)?.cookies?.invoke(request.url.toString())
            chain.proceed(
                if (cookies == null) request else request.newBuilder().header("Cookie", cookies).build()
            )
        }
        .build()

class OkHttp(private val client: OkHttpClient) : Http {

    override suspend fun get(url: String): HttpResponse =
        client.newCall(request(url).header("Accept", ACCEPT).build()).await { response ->
            val source = response.body.source()
            if (source.request(MAX_PAGE_SIZE + 1)) throw IOException("The page is too large")
            HttpResponse(response.request.url.toString(), response.code, source.buffer.readByteArray())
        }

    override suspend fun connect(url: String) {
        if (client.connectionPool.connectionCount() > 0) return
        try {
            client.newCall(request(url).head().build()).await { }
        } catch (e: IOException) {
            // The request that needs the connection will find out by itself.
        }
    }

    override suspend fun download(request: DownloadRequest, target: File, onProgress: (Float?) -> Unit) {
        val call = client.newCall(
            request(request.url)
                .tag(DownloadRequest::class.java, request)
                .apply {
                    request.userAgent?.let { header("User-Agent", it) }
                    request.referer?.let { header("Referer", it) }
                }
                .build()
        )
        call.await { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            val total = response.body.contentLength()
            var done = 0L
            var shown = -1
            onProgress(if (total > 0) 0f else null)
            target.outputStream().use { output ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt().coerceAtMost(100) else -1
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }
        }
    }

    private fun request(url: String): Request.Builder {
        val address = url.toHttpUrlOrNull() ?: throw IOException("Not a web address")
        return Request.Builder().url(address)
            .header("User-Agent", if (address.host.endsWith(".wiktionary.org")) WIKTIONARY_AGENT else "ShelfLink")
    }

    private companion object {
        const val MAX_PAGE_SIZE = 16L * 1024 * 1024
        /** Wiktionary refuses apps that don't say what they are. */
        const val WIKTIONARY_AGENT = "ShelfLink/0.4 (Android e-book reader)"
        const val ACCEPT = "application/opds+json, application/atom+xml, */*;q=0.8"
    }
}

/** Runs the call, and stops it if the coroutine is cancelled. [read] runs on a network thread. */
private suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) =
            waiting.resumeWith(runCatching { response.use(read) })
    })
}
