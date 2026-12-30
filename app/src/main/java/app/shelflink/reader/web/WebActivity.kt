package app.shelflink.reader.web

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.books.DownloadProblem
import app.shelflink.reader.books.DownloadState
import app.shelflink.reader.catalog.DownloadRequest
import app.shelflink.reader.catalog.Library
import app.shelflink.reader.catalog.LibraryKind
import app.shelflink.reader.reading.ReaderActivity
import app.shelflink.reader.ui.ShelfLinkTheme
import kotlinx.coroutines.launch

/** Where the browser is now. */
data class WebState(
    val title: String = "",
    val url: String = "",
    /** From 0 to 1, or null when nothing is loading. */
    val progress: Float? = 0f,
    val canGoForward: Boolean = false,
    val problem: Int? = null,
    val desktopSite: Boolean = false,
)

/** What to say about a locked book. */
enum class LockedBook { HAS_READER, NO_READER }

class PasswordRequest(val host: String, val handler: HttpAuthHandler)

/**
 * The in-app browser, for libraries without a catalog and for reading on a library's own website.
 *
 * EPUB and PDF files that are downloaded here go to the shelf.
 */
class WebActivity : AppCompatActivity() {

    private val app get() = application as ShelfLinkApp
    private lateinit var webView: WebView
    private lateinit var pageFiles: PageFiles
    private lateinit var home: String
    private lateinit var usualUserAgent: String
    private var fullScreen: View? = null

    private var state by mutableStateOf(WebState())
    private var locked by mutableStateOf<LockedBook?>(null)
    private var passwordRequest by mutableStateOf<PasswordRequest?>(null)
    private var notice by mutableStateOf<Int?>(null)

    /** Downloads that were started on this screen, so other ones aren't shown here. */
    private var started by mutableStateOf(emptySet<String>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        home = checkNotNull(intent.getStringExtra(EXTRA_URL))
        state = WebState(title = intent.getStringExtra(EXTRA_TITLE).orEmpty(), url = home)

        webView = createWebView()
        pageFiles = PageFiles(webView).apply { install() }
        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) webView.loadUrl(home)

        onBackPressedDispatcher.addCallback(this) {
            when {
                fullScreen != null -> webView.webChromeClient?.onHideCustomView()
                webView.canGoBack() -> webView.goBack()
                else -> finish()
            }
        }
        setContent {
            ShelfLinkTheme {
                WebScreen(
                    webView = webView,
                    state = state,
                    downloads = app.downloads.items,
                    started = started,
                    locked = locked,
                    passwordRequest = passwordRequest,
                    notice = notice,
                    actions = actions,
                )
            }
        }
        lifecycleScope.launch { app.downloads.items.collect { items -> noticeLockedBooks(items.associate { it.id to it.state }) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onStop() {
        super.onStop()
        // So that sign-ins are still there after the app has been closed.
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }

    private val actions = object : WebActions {
        override fun close() = finish()
        override fun reload() {
            val failed = state.problem != null
            state = state.copy(problem = null)
            if (failed) webView.loadUrl(state.url) else webView.reload()
        }
        override fun goForward() = webView.goForward()
        override fun goHome() = webView.loadUrl(home)

        override fun setDesktopSite(on: Boolean) {
            state = state.copy(desktopSite = on)
            // Without "Mobile" and "Android", websites send the page that computers get.
            webView.settings.userAgentString =
                if (on) usualUserAgent.replace(Regex("Linux; Android[^)]*"), "X11; Linux x86_64").replace(" Mobile", "") else usualUserAgent
            webView.reload()
        }

        override fun openOutside() = openWith(Intent(Intent.ACTION_VIEW, Uri.parse(state.url)))

        override fun share() {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, state.url)
            startActivity(Intent.createChooser(send, null))
        }

        override fun addToLibraries() {
            val library = Library(state.title.ifBlank { state.url }, state.url, LibraryKind.WEBSITE)
            app.scope.launch { app.libraries.add(library) }
            notice = R.string.page_added
        }

        override fun noticeShown() {
            notice = null
        }

        override fun openReader() {
            locked = null
            webView.evaluateJavascript("window.shelflink.openReader()", null)
        }

        override fun closeLocked() {
            locked = null
        }

        override fun answerPassword(name: String?, password: String) {
            val request = passwordRequest ?: return
            passwordRequest = null
            if (name == null) request.handler.cancel() else request.handler.proceed(name, password)
        }

        override fun read(bookId: String) = startActivity(ReaderActivity.intent(this@WebActivity, bookId))
        override fun dismissDownload(id: String) = app.downloads.dismiss(id)
        override fun cancelDownload(id: String) = app.downloads.cancel(id)

        override fun openDownload(id: String) {
            app.downloads.dismiss(id)
            webView.loadUrl(id)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() = WebView(this).apply {
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Web pages have no business with the phone's files.
            allowFileAccess = false
            allowContentAccess = false
            usualUserAgent = userAgentString
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = Client()
        webChromeClient = Chrome()
        setDownloadListener { url, userAgent, disposition, type, _ -> download(url, userAgent, disposition, type) }
    }

    private fun download(url: String, userAgent: String?, disposition: String?, type: String?) {
        val name = URLUtil.guessFileName(url.takeUnless { it.startsWith("data:") }, disposition, type)
            .substringBeforeLast('.')
        val page = webView.url?.takeIf { it.startsWith("http") }
        started = started + url
        when (Uri.parse(url).scheme?.lowercase()) {
            "http", "https" -> {
                val request = DownloadRequest(
                    url = url,
                    userAgent = userAgent,
                    referer = page,
                    cookies = { CookieManager.getInstance().getCookie(it) },
                )
                app.downloads.start(url, name, page) { file, onProgress ->
                    app.downloads.fetch(request, file, throughPage = { target -> pageFiles.fetch(url, target, onProgress) }, onProgress)
                }
            }
            // The file only exists as long as the page does, so this one needs the page.
            "blob" -> app.downloads.start(url, state.title.ifBlank { name }, page) { file, onProgress ->
                pageFiles.fetch(url, file, onProgress)
            }
            "data" -> app.downloads.start(url, state.title.ifBlank { name }, page) { file, _ ->
                file.writeBytes(PageFiles.decodeDataUrl(url))
            }
        }
    }

    private val explained = mutableSetOf<String>()

    /** When a caught file turns out to be locked, look for the website's own reader. */
    private fun noticeLockedBooks(states: Map<String, DownloadState>) {
        for (id in started) {
            if (states[id] is DownloadState.Running) explained -= id
            if ((states[id] as? DownloadState.Failed)?.problem != DownloadProblem.LOCKED || !explained.add(id)) continue
            app.downloads.dismiss(id)
            webView.evaluateJavascript("window.shelflink ? window.shelflink.findReader() : false") { found ->
                locked = if (found == "true") LockedBook.HAS_READER else LockedBook.NO_READER
            }
        }
    }

    private fun openWith(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            notice = R.string.no_app_for_link
        }
    }

    private inner class Client : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            return when (url.scheme?.lowercase()) {
                "http", "https", "about", "blob", "data", "javascript" -> false
                "mailto", "tel" -> {
                    if (request.hasGesture()) openWith(Intent(Intent.ACTION_VIEW, url))
                    true
                }
                // Links that would start another app. The website itself has to do.
                else -> true
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            state = state.copy(url = url, progress = 0.05f, problem = null)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            state = state.copy(url = url, canGoForward = view.canGoForward())
        }

        override fun onPageFinished(view: WebView, url: String) {
            state = state.copy(progress = null, canGoForward = view.canGoForward())
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                state = state.copy(progress = null, url = request.url.toString(), problem = R.string.website_unreachable)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // Never go on: the page could be a fake, and people sign in here.
            handler.cancel()
            if (error.url == state.url) state = state.copy(progress = null, problem = R.string.website_not_secure)
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            passwordRequest?.handler?.cancel()
            passwordRequest = PasswordRequest(host, handler)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // A page used too much memory. Start again, in place of the whole app closing.
            recreate()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        private var callback: CustomViewCallback? = null

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            state = state.copy(progress = if (newProgress >= 100) null else newProgress / 100f)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) state = state.copy(title = title)
        }

        // Web readers use this for their full-screen button.
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            fullScreen = view
            this.callback = callback
            (window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(-1, -1))
            WindowCompat.getInsetsController(window, view).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }

        override fun onHideCustomView() {
            val view = fullScreen ?: return
            fullScreen = null
            (window.decorView as ViewGroup).removeView(view)
            WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            callback?.onCustomViewHidden()
            callback = null
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"

        fun intent(context: Context, url: String, title: String) =
            Intent(context, WebActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
    }
}
