package app.shelflink.reader.reading

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import app.shelflink.reader.ui.ShelfLinkTheme
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.readium.adapter.pdfium.navigator.PdfiumEngineProvider
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.pdf.PdfNavigatorFactory
import org.readium.r2.navigator.pdf.PdfNavigatorFragment
import app.shelflink.reader.data.PageTheme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.util.AbsoluteUrl

class ReaderActivity : AppCompatActivity() {

    private val model: ReaderViewModel by viewModels()
    private lateinit var root: FrameLayout
    private var controlsVisible by mutableStateOf(true)
    private var navigator: OverflowableNavigator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android can't rebuild Readium's page view on its own, because it needs the open book.
        // So nothing is restored here: the page view is always added again, at the saved place.
        super.onCreate(null)
        enableEdgeToEdge()

        val pages = FragmentContainerView(this).apply { id = R.id.reader_container }
        val controls = ComposeView(this).apply {
            setContent {
                val settings by model.settings.collectAsStateWithLifecycle()
                // Match the bars to the page, not to the phone's own dark mode.
                ShelfLinkTheme(dark = settings.theme.isDark, accent = app.shelflink.reader.data.Accent.FOREST) {
                    ReaderControls(
                        model = model,
                        visible = controlsVisible,
                        onBack = ::finish,
                        onOpenLink = { navigator?.go(it) },
                        onOpenLocator = { navigator?.go(it) },
                    )
                }
            }
        }
        root = FrameLayout(this).apply {
            addView(pages)
            addView(controls)
        }
        setContentView(root)

        // Keeps the text clear of the status bar, navigation bar and camera cutout.
        ViewCompat.setOnApplyWindowInsetsListener(pages) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        lifecycleScope.launch {
            val ready = model.state.filterIsInstance<ReaderState.Ready>().first()
            lifecycle.withStarted { showPages(ready) }
            observeReading()
        }
        lifecycleScope.launch {
            model.settings.collect { showTheme(it.theme) }
        }
    }

    override fun onStop() {
        super.onStop()
        model.saveLocation()
    }

    private fun showPages(ready: ReaderState.Ready) {
        val start = model.startLocation(ready.book)
        val pageClass: Class<out Fragment> = when (ready.book.format) {
            BookFormat.EPUB -> {
                supportFragmentManager.fragmentFactory =
                    EpubNavigatorFactory(ready.publication).createFragmentFactory(
                        initialLocator = start,
                        initialPreferences = model.settings.value.let { it.toEpubPreferences(it.theme) },
                        listener = epubListener,
                        configuration = EpubNavigatorFragment.Configuration {
                            // The container already keeps clear of the camera cutout.
                            shouldApplyInsetsPadding = false
                        },
                    )
                EpubNavigatorFragment::class.java
            }
            BookFormat.PDF -> {
                supportFragmentManager.fragmentFactory =
                    PdfNavigatorFactory(ready.publication, PdfiumEngineProvider())
                        .createFragmentFactory(initialLocator = start)
                PdfNavigatorFragment::class.java
            }
        }
        supportFragmentManager.commitNow {
            add(R.id.reader_container, pageClass, null, PAGES_TAG)
        }
        val pages = supportFragmentManager.findFragmentByTag(PAGES_TAG) as OverflowableNavigator
        // Tapping the left and right edges turns the page; tapping the middle shows the controls.
        pages.addInputListener(DirectionalNavigationAdapter(pages, animatedTransition = true))
        pages.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                controlsVisible = !controlsVisible
                return true
            }
        })
        navigator = pages
    }

    private suspend fun observeReading() {
        val pages = navigator ?: return
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { pages.currentLocator.collect(model::onLocationChanged) }
            launch {
                model.settings.collect {
                    (pages as? EpubNavigatorFragment)?.submitPreferences(it.toEpubPreferences(it.theme))
                }
            }
        }
    }

    /** Colours the area around the page to match it, and keeps the status icons readable. */
    private fun showTheme(theme: PageTheme) {
        root.setBackgroundColor(theme.background)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = !theme.isDark
            isAppearanceLightNavigationBars = !theme.isDark
        }
    }

    private val epubListener = object : EpubNavigatorFragment.Listener {
        override fun onExternalLinkActivated(url: AbsoluteUrl) {
            if (!url.isHttp) return
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())))
            } catch (e: ActivityNotFoundException) {
                // No browser is installed, so there is nowhere to open the link.
            }
        }
    }

    companion object {
        const val EXTRA_BOOK_ID = "bookId"
        private const val PAGES_TAG = "pages"

        fun intent(context: Context, bookId: String) =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}
