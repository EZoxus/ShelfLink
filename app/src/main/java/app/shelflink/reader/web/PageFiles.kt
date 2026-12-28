package app.shelflink.reader.web

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Base64
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Fetches files that exist only inside a web page, at a "blob:" address. */
class PageFiles(private val webView: WebView) {

    private sealed interface Piece {
        class Data(val bytes: ByteArray, val total: Long) : Piece
        data object End : Piece
        data object Failed : Piece
    }

    private val waiting = mutableMapOf<String, Channel<Piece>>()

    private val isSupported = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    /** Must be called before the first page loads. */
    @SuppressLint("RequiresFeature")
    fun install() {
        if (!isSupported) return
        val everywhere = setOf("*")
        WebViewCompat.addWebMessageListener(webView, "shelflinkFiles", everywhere) { _, message, _, _, _ ->
            message.data?.let(::receive)
        }
        val script = webView.context.assets.open("web/page.js").bufferedReader().use { it.readText() }
        WebViewCompat.addDocumentStartJavaScript(webView, script, everywhere)
    }

    /** Must be called on the main thread. */
    suspend fun fetch(url: String, target: File, onProgress: (Float?) -> Unit) {
        if (!isSupported) throw IOException("This phone's web view is too old")
        // Pages can't guess the id, so they can only send what the app asked for.
        val id = UUID.randomUUID().toString()
        val pieces = Channel<Piece>(Channel.UNLIMITED)
        waiting[id] = pieces
        try {
            webView.evaluateJavascript("window.shelflink.send(${JSONObject.quote(url)}, '$id')", null)
            var done = 0L
            target.outputStream().use { output ->
                while (true) {
                    when (val piece = withTimeout(30_000) { pieces.receive() }) {
                        is Piece.Data -> {
                            output.write(piece.bytes)
                            done += piece.bytes.size
                            onProgress(if (piece.total > 0) (done.toFloat() / piece.total).coerceAtMost(1f) else null)
                        }
                        Piece.End -> return
                        Piece.Failed -> throw IOException("The page couldn't give the file")
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            throw IOException("The page didn't answer")
        } finally {
            waiting.remove(id)
        }
    }

    private fun receive(message: String) {
        try {
            val json = JSONObject(message)
            val pieces = waiting[json.getString("id")] ?: return
            pieces.trySend(
                when {
                    json.optBoolean("done") -> Piece.End
                    json.optBoolean("failed") -> Piece.Failed
                    else -> Piece.Data(Base64.decode(json.getString("data"), Base64.DEFAULT), json.optLong("size"))
                }
            )
        } catch (e: JSONException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
    }

    companion object {
        /** Reads a "data:" address, which contains the whole file. */
        fun decodeDataUrl(url: String): ByteArray {
            val header = url.substringBefore(',')
            val body = url.substringAfter(',')
            return try {
                if (header.endsWith(";base64")) {
                    Base64.decode(Uri.decode(body), Base64.DEFAULT)
                } else {
                    Uri.decode(body).toByteArray(Charsets.ISO_8859_1)
                }
            } catch (e: IllegalArgumentException) {
                throw IOException(e)
            }
        }
    }
}
