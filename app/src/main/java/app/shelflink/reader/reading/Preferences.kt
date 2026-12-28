package app.shelflink.reader.reading

import app.shelflink.reader.data.PageAlignment
import app.shelflink.reader.data.PageColumns
import app.shelflink.reader.data.PageTheme
import app.shelflink.reader.data.PdfLayout
import app.shelflink.reader.data.PdfSettings
import app.shelflink.reader.data.ReadingSettings
import org.readium.adapter.pdfium.navigator.PdfiumPreferences
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Axis
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.Fit
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.ImageFilter
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme

/** The settings in the form that Readium's EPUB pages need. */
fun ReadingSettings.toEpubPreferences(page: PageTheme): EpubPreferences {
    val own = replacesPublisherStyles
    fun percent(value: Int?): Double? = value?.let { it / 100.0 }?.takeIf { own }
    return EpubPreferences(
        // The theme decides how links and pictures look; the colours are ShelfLink's own.
        theme = if (page.isDark) Theme.DARK else Theme.LIGHT,
        backgroundColor = Color(page.background),
        textColor = Color(page.text),
        imageFilter = ImageFilter.DARKEN.takeIf { dimImages && page.isDark },
        fontFamily = font.family?.let(::FontFamily),
        fontSize = textSize / 100.0,
        fontWeight = if (bold) 1.6 else null,
        publisherStyles = !own,
        textAlign = when (alignment) {
            PageAlignment.BOOK -> null
            PageAlignment.LEFT -> TextAlign.START
            PageAlignment.JUSTIFY -> TextAlign.JUSTIFY
        },
        hyphens = hyphens.takeIf { own },
        lineHeight = percent(lineSpacing),
        paragraphSpacing = percent(paragraphSpacing),
        letterSpacing = percent(letterSpacing),
        wordSpacing = percent(wordSpacing),
        pageMargins = margins / 100.0,
        columnCount = when (columns) {
            PageColumns.AUTO -> ColumnCount.AUTO
            PageColumns.ONE -> ColumnCount.ONE
            PageColumns.TWO -> ColumnCount.TWO
        },
        scroll = scroll,
    )
}

fun PdfSettings.toPreferences() = PdfiumPreferences(
    fit = if (fitWidth) Fit.WIDTH else Fit.CONTAIN,
    scroll = layout != PdfLayout.PAGES,
    scrollAxis = if (layout == PdfLayout.SCROLL_DOWN) Axis.VERTICAL else Axis.HORIZONTAL,
    pageSpacing = 8.0,
)
