package app.shelflink.reader.reading

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import app.shelflink.reader.R
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.Note
import app.shelflink.reader.data.PageTheme
import app.shelflink.reader.data.ReadingFont
import app.shelflink.reader.data.ReadingSettings
import app.shelflink.reader.speech.SpeechStatus
import app.shelflink.reader.ui.ShelfLinkTheme
import app.shelflink.reader.ui.shareText
import app.shelflink.reader.web.WebActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.readium.adapter.pdfium.navigator.PdfiumEngineProvider
import org.readium.adapter.pdfium.navigator.PdfiumPreferences
import org.readium.adapter.pdfium.navigator.PdfiumSettings
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.epub.css.FontWeight
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.pdf.PdfNavigatorFactory
import org.readium.r2.navigator.pdf.PdfNavigatorFragment
import org.readium.r2.navigator.preferences.Axis
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.AbsoluteUrl
import com.github.barteksc.pdfviewer.PDFView

/** What the controls can ask of the pages. */
interface PageActions {
    fun close()
    fun open(locator: Locator)
    fun open(link: Link)
    fun goBack()
    fun chapter(step: Int)
    fun openHit(index: Int)
    fun readAloud()
    fun lookUp(text: String)

    /** Hands words to a dictionary or translation app. */
    fun openInApp(text: String)
    fun openWebPage(url: String)
    fun copy(text: String)
    fun share(text: String)
    fun clearSelection()
}

/** What the reader needs to say or ask, on top of the page. */
data class PageState(
    val controls: Boolean = true,
    /** Words that are selected in a PDF. An EPUB uses Android's own menu. */
    val selection: PdfSelection? = null,
    /** A highlight that was tapped, or was just made. */
    val note: String? = null,
    /** True if the note's text should be typed right away. */
    val writes: Boolean = false,
    val footnote: Footnote? = null,
    /** False until there's something on the page. */
    val loaded: Boolean = false,
)

data class Footnote(val text: String, val link: Link)

class ReaderActivity : AppCompatActivity() {

    private val model: ReaderViewModel by viewModels()
    private lateinit var root: FrameLayout
    private lateinit var pages: FragmentContainerView
    private var page by mutableStateOf(PageState())
    private var phoneIsDark by mutableStateOf(false)
    private var navigator: OverflowableNavigator? = null
    private var pdfLayer: PdfLayer? = null
    private var layoutVersion = 0

    private val theme: PageTheme get() = model.settings.value.themeFor(phoneIsDark)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android can't rebuild Readium's page view on its own, because it needs the open book.
        // So nothing is restored here: the page view is always added again, at the saved place.
        super.onCreate(null)
        enableEdgeToEdge()
        phoneIsDark = resources.configuration.isDark

        pages = FragmentContainerView(this).apply { id = R.id.reader_container }
        val controls = ComposeView(this).apply {
            setContent {
                val settings by model.settings.collectAsStateWithLifecycle()
                val app by model.appSettings.collectAsStateWithLifecycle()
                // Match the bars to the page, not to the phone's own dark mode.
                val theme = settings.themeFor(phoneIsDark)
                ShelfLinkTheme(app.accent, dark = theme.isDark, black = theme == PageTheme.BLACK) {
                    ReaderControls(model, page, theme, actions, onChange = { page = it })
                }
            }
        }
        root = FrameLayout(this).apply {
            addView(pages)
            addView(controls)
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(pages) { _, insets ->
            fitPages(insets)
            insets
        }

        lifecycleScope.launch {
            val ready = model.state.filterIsInstance<ReaderState.Ready>().first()
            lifecycle.withStarted { showPages(ready) }
            observeReading()
        }
        lifecycleScope.launch { model.settings.collect(::showSettings) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // From the read-aloud notification, which can be about another book.
        if (intent.getStringExtra(EXTRA_BOOK_ID) != this.intent.getStringExtra(EXTRA_BOOK_ID)) {
            finish()
            startActivity(intent.setFlags(0))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        phoneIsDark = newConfig.isDark
        showSettings(model.settings.value)
    }

    override fun onStart() {
        super.onStart()
        model.startTimer()
    }

    override fun onStop() {
        super.onStop()
        model.stopTimer()
    }

    private val Configuration.isDark get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Keeps the text clear of the bars, the camera and the status line, whether they're shown or not. */
    private fun fitPages(insets: WindowInsetsCompat?) {
        val space = insets?.let {
            val bars = it.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            val cutout = it.getInsets(WindowInsetsCompat.Type.displayCutout())
            androidx.core.graphics.Insets.max(bars, cutout)
        } ?: return
        val statusLine = if (model.settings.value.showStatus) resources.displayMetrics.density * 20 else 0f
        pages.updatePadding(space.left, space.top, space.right, space.bottom + statusLine.toInt())
    }

    private fun showPages(ready: ReaderState.Ready) {
        val start = model.startLocation(ready.book)
        when (ready.book.format) {
            BookFormat.EPUB -> addPages(
                EpubNavigatorFactory(ready.publication).createFragmentFactory(
                    initialLocator = start,
                    initialPreferences = model.settings.value.toEpubPreferences(theme),
                    listener = epubListener,
                    paginationListener = object : EpubNavigatorFragment.PaginationListener {
                        override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
                            model.chapterPage.value = ChapterPage(pageIndex, totalPages.coerceAtLeast(1))
                            tidyPage()
                        }

                        override fun onPageLoaded() {
                            page = page.copy(loaded = true)
                            tidyPage()
                        }
                    },
                    configuration = epubConfiguration(),
                ),
                EpubNavigatorFragment::class.java,
            )
            BookFormat.PDF -> {
                val layer = PdfLayer(lifecycleScope, checkNotNull(model.pdfText)) {
                    page = page.copy(selection = it)
                    if (it != null) setControls(false)
                }
                val engine = PdfiumEngineProvider(listener = object : PdfiumEngineProvider.Listener {
                    override fun onConfigurePdfView(configurator: PDFView.Configurator) = layer.configure(configurator)
                })
                addPages(
                    PdfNavigatorFactory(ready.publication, engine)
                        .createFragmentFactory(start, model.settings.value.pdf.toPreferences()),
                    PdfNavigatorFragment::class.java,
                )
                pdfLayer = layer
                page = page.copy(loaded = true)
                val selectionView = PdfSelectionView(this, layer)
                root.addView(selectionView, 1)
                // The layer works with places on the page view, which starts below the status bar.
                pages.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    selectionView.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                        setMargins(pages.paddingLeft, pages.paddingTop, pages.paddingRight, pages.paddingBottom)
                    }
                }
                lifecycleScope.launch {
                    androidx.compose.runtime.snapshotFlow { page.selection }.collect {
                        selectionView.visibility = if (it == null) View.GONE else View.VISIBLE
                    }
                }
                showSettings(model.settings.value)
            }
        }
        checkNotNull(navigator).addInputListener(tapListener)
        (navigator as? DecorableNavigator)?.addDecorationListener("notes", noteListener)
    }

    /**
     * Keeps large headings together, because text that is spread to both sides would leave wide gaps
     * in them. Then puts the highlights back on their words, which may have moved.
     */
    private fun tidyPage(settingsChanged: Boolean = false) {
        val epub = navigator as? EpubNavigatorFragment ?: return
        if (settingsChanged) layoutVersion++
        lifecycleScope.launch {
            // Give new settings the time to move the text.
            if (settingsChanged) delay(400)
            epub.evaluateJavascript(TIDY_PAGE.replace("VERSION", layoutVersion.toString()))
        }
    }

    private fun addPages(factory: androidx.fragment.app.FragmentFactory, pageClass: Class<out Fragment>) {
        supportFragmentManager.fragmentFactory = factory
        supportFragmentManager.commitNow { add(R.id.reader_container, pageClass, null, PAGES_TAG) }
        navigator = supportFragmentManager.findFragmentByTag(PAGES_TAG) as OverflowableNavigator
    }

    private fun epubConfiguration() = EpubNavigatorFragment.Configuration {
        // The container already keeps clear of the camera cutout.
        shouldApplyInsetsPadding = false
        selectionActionModeCallback = selectionMenu
        servedAssets = listOf("fonts/.*")
        for (font in ReadingFont.entries) {
            val regular = font.regular ?: continue
            addFontFamilyDeclaration(FontFamily(checkNotNull(font.family))) {
                // Fonts with a bold file of their own have fixed weights. The others can take any.
                addFontFace {
                    addSource(regular, preload = true)
                    setFontStyle(FontStyle.NORMAL)
                    if (font.bold == null) setFontWeight(200..900) else setFontWeight(FontWeight.NORMAL)
                }
                font.italic?.let { file ->
                    addFontFace {
                        addSource(file)
                        setFontStyle(FontStyle.ITALIC)
                        if (font.bold == null) setFontWeight(200..900) else setFontWeight(FontWeight.NORMAL)
                    }
                }
                font.bold?.let { file ->
                    addFontFace {
                        addSource(file)
                        setFontStyle(FontStyle.NORMAL)
                        setFontWeight(FontWeight.BOLD)
                    }
                }
            }
        }
    }

    /** Tapping the left and right edges turns the page. Tapping the middle shows the controls. */
    private val tapListener = object : InputListener {
        override fun onTap(event: TapEvent): Boolean {
            pdfLayer?.noteAt(event.point.x, event.point.y)?.let {
                page = page.copy(note = it, writes = false)
                return true
            }
            val settings = model.settings.value
            val pages = navigator ?: return false
            if (settings.tapToTurn && !page.controls && adapter(pages, settings).onTap(event)) return true
            setControls(!page.controls)
            return true
        }

        override fun onKey(event: org.readium.r2.navigator.input.KeyEvent) =
            navigator?.let { adapter(it, model.settings.value).onKey(event) } == true
    }

    private fun adapter(pages: OverflowableNavigator, settings: ReadingSettings) =
        DirectionalNavigationAdapter(pages, animatedTransition = settings.animatePages)

    private fun setControls(visible: Boolean) {
        page = page.copy(controls = visible)
        showBars()
    }

    /** The phone's own bars come and go together with the controls. */
    private fun showBars() {
        WindowCompat.getInsetsController(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (page.controls) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private suspend fun observeReading() {
        val pages = navigator ?: return
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { pages.currentLocator.collect(model::onLocationChanged) }
            launch {
                combine(model.notes, model.search, model.speech) { notes, search, speech ->
                    Triple(notes, search.shown?.let { search.hits.getOrNull(it) }, speech?.takeIf { model.isReadingThis }?.sentence)
                }.distinctUntilChanged().collect { (notes, hit, sentence) ->
                    if (pages is DecorableNavigator) {
                        pages.applyDecorations(notes.mapNotNull(::decoration), "notes")
                        pages.applyDecorations(listOfNotNull(hit?.let { mark("hit", it.locator, SEARCH) }), "search")
                        pages.applyDecorations(listOfNotNull(sentence?.place?.let { mark("sentence", it, SPEECH) }), "speech")
                    } else {
                        pdfLayer?.marks = pdfMarks(notes, hit, sentence)
                    }
                }
            }
            launch {
                // Follow the voice. Going to a sentence that's already on the page changes nothing.
                model.speech.map { it?.takeIf { it.status == SpeechStatus.PLAYING && model.isReadingThis }?.sentence?.place }
                    .distinctUntilChanged()
                    .collect { place ->
                        if (place == null) return@collect
                        val here = pages.currentLocator.value
                        if (pdfLayer == null || here.locations.position != place.locations.position) pages.go(place)
                    }
            }
        }
    }

    private fun mark(id: String, place: Locator, color: Int) = Decoration(id, place, Decoration.Style.Highlight(color))

    private fun decoration(note: Note): Decoration? {
        val place = note.locator.toLocator() ?: return null
        val style = if (note.underline) Decoration.Style.Underline(note.color.rgb) else Decoration.Style.Highlight(note.color.rgb)
        return Decoration(note.id, place, style)
    }

    private suspend fun pdfMarks(notes: List<Note>, hit: Hit?, sentence: app.shelflink.reader.speech.Sentence?): List<PdfMark> {
        val text = model.pdfText
        suspend fun lines(page: Int?, range: IntRange?, color: Int) =
            if (text == null || page == null || range == null) null else PdfMark(page, text.page(page).lines(range), color)
        return notes.mapNotNull { note ->
            note.page?.let { PdfMark(it - 1, note.boxes, note.color.rgb, note.underline, note.id) }
        } + listOfNotNull(
            lines(hit?.page, hit?.range, SEARCH),
            lines(sentence?.place?.locations?.position?.minus(1), sentence?.range, SPEECH),
        )
    }

    private fun showSettings(settings: ReadingSettings) {
        val theme = theme
        root.setBackgroundColor(if (pdfLayer != null && !settings.pdf.useTheme) PageTheme.LIGHT.background else theme.background)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = !theme.isDark
            isAppearanceLightNavigationBars = !theme.isDark
        }
        window.attributes = window.attributes.apply {
            screenBrightness = settings.brightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        fitPages(ViewCompat.getRootWindowInsets(pages))
        (navigator as? EpubNavigatorFragment)?.submitPreferences(settings.toEpubPreferences(theme))
        tidyPage(settingsChanged = true)
        pdfLayer?.let { layer ->
            @Suppress("UNCHECKED_CAST")
            val pdf = navigator as PdfNavigatorFragment<PdfiumSettings, PdfiumPreferences>
            pdf.submitPreferences(settings.pdf.toPreferences())
            val flow = pdf.overflow.value
            layer.isReversed = flow.readingProgression == ReadingProgression.RTL && flow.axis == Axis.HORIZONTAL
            layer.attach(pages)
            layer.showTheme(theme.takeIf { settings.pdf.useTheme })
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val forward = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> true
            KeyEvent.KEYCODE_VOLUME_UP -> false
            else -> return super.dispatchKeyEvent(event)
        }
        val settings = model.settings.value
        // While listening, the volume matters more.
        if (!settings.volumeKeys || model.speech.value?.status == SpeechStatus.PLAYING) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (forward) navigator?.goForward(settings.animatePages) else navigator?.goBackward(settings.animatePages)
        }
        return true
    }

    private val actions = object : PageActions {
        override fun close() = finish()

        override fun open(locator: Locator) {
            model.rememberPlace()
            navigator?.go(locator)
        }

        override fun open(link: Link) {
            model.rememberPlace()
            navigator?.go(link)
        }

        override fun goBack() {
            model.returnTo.value?.let { navigator?.go(it) }
            model.forgetPlace()
        }

        override fun chapter(step: Int) {
            val ready = model.state.value as? ReaderState.Ready ?: return
            val here = model.location.value ?: return
            if (ready.book.format == BookFormat.EPUB) {
                val order = ready.publication.readingOrder
                val index = order.indexOfFirst { it.url() == here.href }
                order.getOrNull(index + step)?.let { navigator?.go(it) }
            } else {
                val page = (here.locations.position ?: 1) - 1
                val starts = ready.publication.chapters().mapNotNull { it.page }.distinct().sorted()
                val target = if (step > 0) starts.firstOrNull { it > page } else starts.lastOrNull { it < page }
                ready.positions.getOrNull(target ?: (page + step * 10).coerceIn(ready.positions.indices))?.let { navigator?.go(it) }
            }
        }

        override fun openHit(index: Int) {
            val hit = model.search.value.hits.getOrNull(index) ?: return
            if (model.search.value.shown == null) model.rememberPlace()
            model.showHit(index)
            navigator?.go(hit.locator)
            setControls(false)
        }

        override fun readAloud() {
            lifecycleScope.launch {
                model.readAloud(if (pdfLayer == null) navigator?.firstVisibleElementLocator() else null)
                setControls(false)
            }
        }

        override fun lookUp(text: String) = model.words.start(text, model.book.value?.language)

        override fun openWebPage(url: String) = startActivity(WebActivity.intent(this@ReaderActivity, url, ""))

        override fun openInApp(text: String) {
            val intent = Intent(Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            if (packageManager.queryIntentActivities(intent, 0).any { it.activityInfo.packageName != packageName }) {
                startActivity(Intent.createChooser(intent, getString(R.string.open_in_app)))
            } else {
                Toast.makeText(this@ReaderActivity, R.string.no_app_for_words, Toast.LENGTH_LONG).show()
            }
        }

        override fun copy(text: String) {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(null, text))
        }

        override fun share(text: String) = shareText(text, model.book.value?.title.orEmpty())

        override fun clearSelection() {
            pdfLayer?.clearSelection()
        }
    }

    /** What can be done with selected words in an EPUB. */
    private val selectionMenu = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            listOf(R.string.look_up, R.string.highlight, R.string.add_note, R.string.copy, R.string.read_from_here, R.string.share)
                .forEachIndexed { order, text -> menu.add(Menu.NONE, text, order, text) }
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val pages = navigator as? SelectableNavigator ?: return false
            lifecycleScope.launch {
                val place = pages.currentSelection()?.locator
                mode.finish()
                pages.clearSelection()
                val text = place?.text?.highlight?.trim()
                if (place == null || text.isNullOrEmpty()) return@launch
                when (item.itemId) {
                    R.string.highlight -> model.highlight(place)
                    R.string.add_note -> page = page.copy(note = model.highlight(place).id, writes = true)
                    R.string.copy -> actions.copy(text)
                    R.string.look_up -> actions.lookUp(text)
                    R.string.read_from_here -> model.readAloud(place)
                    R.string.share -> actions.share(text)
                }
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) = Unit
    }

    private val epubListener = object : EpubNavigatorFragment.Listener {
        override fun onExternalLinkActivated(url: AbsoluteUrl) {
            if (url.isHttp) startActivity(WebActivity.intent(this@ReaderActivity, url.toString(), ""))
        }

        override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
            if (context is HyperlinkNavigator.FootnoteContext) {
                val text = HtmlCompat.fromHtml(context.noteContent, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
                if (text.isNotEmpty()) {
                    page = page.copy(footnote = Footnote(text, link))
                    return false
                }
            }
            model.rememberPlace()
            return true
        }
    }

    private val noteListener = object : DecorableNavigator.Listener {
        override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
            page = page.copy(note = event.decoration.id, writes = false)
            return true
        }
    }

    companion object {
        /** Weaker than any rule of the book, so a centred heading stays centred. */
        private const val TIDY_PAGE = """
            if (!document.getElementById('shelflink-headings')) {
                const style = document.createElement('style');
                style.id = 'shelflink-headings';
                style.textContent = ':where(:root[style*="--USER__textAlign: justify"] :is(h1, h2, h3, h4, h5, h6)) { text-align: start; }';
                document.head.appendChild(style);
            }
            if (window.shelflinkLayout !== VERSION) {
                window.shelflinkLayout = VERSION;
                ['notes', 'search', 'speech'].forEach((name) => window.readium?.getDecorations(name)?.requestLayout());
            }
        """

        const val EXTRA_BOOK_ID = "bookId"
        private const val PAGES_TAG = "pages"
        private const val SEARCH = 0xFFF2994A.toInt()
        private const val SPEECH = 0xFF6FB1E8.toInt()

        fun intent(context: Context, bookId: String) =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}
