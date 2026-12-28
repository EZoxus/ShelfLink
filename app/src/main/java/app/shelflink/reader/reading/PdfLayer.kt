package app.shelflink.reader.reading

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import app.shelflink.reader.data.PageBox
import app.shelflink.reader.data.PageTheme
import com.github.barteksc.pdfviewer.PDFView
import com.github.barteksc.pdfviewer.listener.OnDrawListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** Something to draw on a page of a PDF. */
data class PdfMark(val page: Int, val boxes: List<PageBox>, val color: Int, val underline: Boolean = false, val noteId: String? = null)

data class PdfSelection(val page: Int, val range: IntRange, val text: String, val boxes: List<PageBox>)

/** Draws highlights on the pages of a PDF, gives them the theme's colours, and selects text on them. */
class PdfLayer(
    private val scope: CoroutineScope,
    private val text: PdfText,
    private val onSelect: (PdfSelection?) -> Unit,
) : OnDrawListener {

    private class Frame(val left: Float, val top: Float, val width: Float, val height: Float) {
        fun contains(x: Float, y: Float) = x in left..left + width && y in top..top + height
    }

    private var view: PDFView? = null
    private var theme: PageTheme? = null
    private val frames = mutableMapOf<Int, Frame>()
    private var largest = 0f to 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var selectedPage: PageText? = null

    /** True if the first page is at the end, as in a book that's read from right to left. */
    var isReversed = false

    var marks: List<PdfMark> = emptyList()
        set(value) {
            field = value
            view?.invalidate()
        }

    var selection: PdfSelection? = null
        private set

    fun configure(configurator: PDFView.Configurator) {
        configurator
            .onDrawAll(this)
            .onLongPress { selectWord(it.x, it.y) }
            .onLoad { measurePages() }
            .enableAnnotationRendering(true)
    }

    fun attach(container: View) {
        view = findPdfView(container)?.apply { maxZoom = 6f }
        theme?.let(::showTheme)
    }

    /** Black becomes the theme's text colour and white its background. Everything else is in between. */
    fun showTheme(theme: PageTheme?) {
        this.theme = theme
        val view = view ?: return
        view.setBackgroundColor(Color.rgb(232, 232, 232))
        if (theme == null || theme == PageTheme.LIGHT) {
            view.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            fun row(channel: Int, text: Int, background: Int) = FloatArray(5).also {
                it[channel] = (background - text) / 255f
                it[4] = text.toFloat()
            }
            val matrix = row(0, Color.red(theme.text), Color.red(theme.background)) +
                row(1, Color.green(theme.text), Color.green(theme.background)) +
                row(2, Color.blue(theme.text), Color.blue(theme.background)) +
                floatArrayOf(0f, 0f, 0f, 1f, 0f)
            view.setLayerType(
                View.LAYER_TYPE_HARDWARE,
                Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix)) },
            )
        }
        view.invalidate()
    }

    fun clearSelection() {
        if (selection == null) return
        selection = null
        onSelect(null)
        view?.invalidate()
    }

    /** The highlight at a point on the screen. */
    fun noteAt(x: Float, y: Float): String? {
        val (page, frame) = frameAt(x, y) ?: return null
        val left = (x - frame.left) / frame.width
        val top = (y - frame.top) / frame.height
        return marks.lastOrNull { mark ->
            mark.noteId != null && mark.page == page &&
                mark.boxes.any { left in it.left - 0.01f..it.right + 0.01f && top in it.top - 0.005f..it.bottom + 0.005f }
        }?.noteId
    }

    override fun onLayerDrawn(canvas: Canvas, pageWidth: Float, pageHeight: Float, displayedPage: Int) {
        val view = view ?: return
        val page = if (isReversed) view.pageCount - 1 - displayedPage else displayedPage
        // The canvas starts at this page's corner, but a page that is smaller than the others is
        // in the middle of the space that the largest one takes up.
        val inset = if (view.isSwipeVertical) {
            maxOf(0f, (view.toCurrentScale(largest.first) - pageWidth) / 2) to 0f
        } else {
            0f to maxOf(0f, (view.toCurrentScale(largest.second) - pageHeight) / 2)
        }
        val visible = canvas.clipBounds
        if (frames.size > 12) frames.clear()
        frames[page] = Frame(inset.first - visible.left, inset.second - visible.top, pageWidth, pageHeight)

        canvas.save()
        canvas.translate(inset.first, inset.second)
        for (mark in marks) if (mark.page == page) draw(canvas, mark, pageWidth, pageHeight)
        selection?.takeIf { it.page == page }?.let { draw(canvas, it, pageWidth, pageHeight) }
        canvas.restore()
    }

    private fun draw(canvas: Canvas, mark: PdfMark, width: Float, height: Float) {
        paint.color = beforeTheme(mark.color)
        for (box in mark.boxes) {
            if (mark.underline) {
                val bottom = box.bottom * height
                canvas.drawRect(box.left * width, bottom - (box.bottom - box.top) * height * 0.09f, box.right * width, bottom, paint)
            } else {
                paint.alpha = 95
                canvas.drawRect(box.left * width, box.top * height, box.right * width, box.bottom * height, paint)
            }
        }
    }

    private fun draw(canvas: Canvas, selection: PdfSelection, width: Float, height: Float) {
        draw(canvas, PdfMark(selection.page, selection.boxes, SELECTION), width, height)
        val first = selection.boxes.firstOrNull() ?: return
        val last = selection.boxes.last()
        paint.color = beforeTheme(SELECTION)
        val radius = handleSize()
        canvas.drawCircle(first.left * width, first.bottom * height + radius, radius, paint)
        canvas.drawCircle(last.right * width, last.bottom * height + radius, radius, paint)
    }

    /** The colour that looks like [color] once the theme's colours have been put over the page. */
    private fun beforeTheme(color: Int): Int {
        val theme = theme?.takeIf { it != PageTheme.LIGHT } ?: return color
        fun channel(wanted: Int, text: Int, background: Int): Int {
            if (text == background) return wanted
            return ((wanted - text) * 255 / (background - text)).coerceIn(0, 255)
        }
        return Color.rgb(
            channel(Color.red(color), Color.red(theme.text), Color.red(theme.background)),
            channel(Color.green(color), Color.green(theme.text), Color.green(theme.background)),
            channel(Color.blue(color), Color.blue(theme.text), Color.blue(theme.background)),
        )
    }

    private fun selectWord(x: Float, y: Float) {
        val (page, frame) = frameAt(x, y) ?: return
        scope.launch {
            val content = text.page(page)
            val letter = content.letterAt((x - frame.left) / frame.width, (y - frame.top) / frame.height)
            if (letter == null) {
                clearSelection()
                return@launch
            }
            selectedPage = content
            select(page, content.wordAt(letter))
        }
    }

    private fun select(page: Int, range: IntRange) {
        val content = selectedPage ?: return
        selection = PdfSelection(page, range, content.text.substring(range), content.lines(range))
        onSelect(selection)
        view?.invalidate()
    }

    /** Returns which end of the selection is at a point: true for the start, false for the end. */
    fun handleAt(x: Float, y: Float): Boolean? {
        val selection = selection ?: return null
        val frame = frames[selection.page] ?: return null
        val first = selection.boxes.firstOrNull() ?: return null
        val last = selection.boxes.last()
        val toStart = hypot(x - (frame.left + first.left * frame.width), y - (frame.top + first.bottom * frame.height + handleSize()))
        val toEnd = hypot(x - (frame.left + last.right * frame.width), y - (frame.top + last.bottom * frame.height + handleSize()))
        return if (minOf(toStart, toEnd) > handleSize() * 4) null else toStart < toEnd
    }

    /** Moves an end of the selection to the letter at a point. */
    fun moveHandle(isStart: Boolean, x: Float, y: Float) {
        val selection = selection ?: return
        val frame = frames[selection.page] ?: return
        val letter = selectedPage?.letterAt(
            (x - frame.left) / frame.width,
            // The finger is on the handle, which is under the text.
            (y - handleSize() * 2 - frame.top) / frame.height,
            reach = 0.5f,
        ) ?: return
        val range = if (isStart) minOf(letter, selection.range.last)..selection.range.last else selection.range.first..maxOf(letter, selection.range.first)
        if (range != selection.range) select(selection.page, range)
    }

    private fun frameAt(x: Float, y: Float) = frames.entries.lastOrNull { it.value.contains(x, y) }?.toPair()

    private fun handleSize() = (view?.resources?.displayMetrics?.density ?: 1f) * 8

    private fun measurePages() {
        val view = view ?: return
        var width = 0f
        var height = 0f
        for (page in 0 until view.pageCount) {
            val size = view.getPageSize(page)
            width = maxOf(width, size.width)
            height = maxOf(height, size.height)
        }
        largest = width to height
        frames.clear()
    }

    private fun findPdfView(view: View): PDFView? = when (view) {
        is PDFView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findPdfView(view.getChildAt(it)) }
        else -> null
    }

    private companion object {
        val SELECTION = Color.rgb(64, 132, 214)
    }
}

/** On top of a PDF while text is selected, so that dragging moves the selection and not the page. */
@SuppressLint("ViewConstructor")
class PdfSelectionView(context: Context, private val layer: PdfLayer) : View(context) {

    private var dragged: Boolean? = null

    init {
        visibility = GONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragged = layer.handleAt(event.x, event.y)
                if (dragged == null) layer.clearSelection()
            }
            MotionEvent.ACTION_MOVE -> dragged?.let { layer.moveHandle(it, event.x, event.y) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragged = null
        }
        return true
    }
}
