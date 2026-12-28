package app.shelflink.reader.data

import kotlinx.serialization.Serializable

/** One set of reading settings, shared by all books. */
@Serializable
data class ReadingSettings(
    val theme: PageTheme = PageTheme.LIGHT,
    /** Switches to [darkTheme] when the phone is in dark mode. */
    val followPhone: Boolean = false,
    val darkTheme: PageTheme = PageTheme.DARK,
    /** Screen brightness from 0.01 to 1. Null leaves it to the phone. */
    val brightness: Float? = null,

    val font: ReadingFont = ReadingFont.BOOK,
    /** Text size as a percentage of the book's own size. */
    val textSize: Int = 100,
    val bold: Boolean = false,
    val alignment: PageAlignment = PageAlignment.BOOK,
    val hyphens: Boolean = false,
    /** Percentages. Null keeps what the book's publisher chose. */
    val lineSpacing: Int? = null,
    val paragraphSpacing: Int? = null,
    val letterSpacing: Int? = null,
    val wordSpacing: Int? = null,
    /** Percentage of the usual margin at the sides of the page. */
    val margins: Int = 100,
    val columns: PageColumns = PageColumns.AUTO,
    val dimImages: Boolean = false,

    /** Scrolls through EPUB chapters, in place of turning pages. */
    val scroll: Boolean = false,
    val animatePages: Boolean = true,
    val tapToTurn: Boolean = true,
    val volumeKeys: Boolean = false,
    val keepScreenOn: Boolean = true,
    val showStatus: Boolean = true,

    val pdf: PdfSettings = PdfSettings(),
    val speech: SpeechSettings = SpeechSettings(),
) {
    /** Most text settings only work when the publisher's own layout is switched off. */
    val replacesPublisherStyles: Boolean
        get() = alignment != PageAlignment.BOOK || hyphens || lineSpacing != null ||
            paragraphSpacing != null || letterSpacing != null || wordSpacing != null

    fun themeFor(phoneIsDark: Boolean) = if (followPhone && phoneIsDark) darkTheme else theme

    /** Goes back to the book's own look, and keeps settings that aren't about the text. */
    fun withoutTextChanges(): ReadingSettings {
        val defaults = ReadingSettings()
        return copy(
            font = defaults.font,
            textSize = defaults.textSize,
            bold = defaults.bold,
            alignment = defaults.alignment,
            hyphens = defaults.hyphens,
            lineSpacing = null,
            paragraphSpacing = null,
            letterSpacing = null,
            wordSpacing = null,
            margins = defaults.margins,
            columns = defaults.columns,
        )
    }

    companion object {
        val TEXT_SIZES = 60..300
        const val TEXT_SIZE_STEP = 10

        fun fromFirstVersions(theme: String?, textSize: Int) = ReadingSettings(
            theme = PageTheme.entries.find { it.name == theme } ?: PageTheme.LIGHT,
            textSize = textSize.coerceIn(TEXT_SIZES),
        )
    }
}

/** The colours of the page. LIGHT, SEPIA and DARK are also in files saved by older versions. */
@Serializable
enum class PageTheme(val background: Int, val text: Int, val isDark: Boolean = false) {
    LIGHT(0xFFFFFFFF.toInt(), 0xFF1A1A1A.toInt()),
    PAPER(0xFFF6F2E9.toInt(), 0xFF2B2822.toInt()),
    SEPIA(0xFFF2E4C9.toInt(), 0xFF4B3420.toInt()),
    SAGE(0xFFDDE7D9.toInt(), 0xFF24332A.toInt()),
    DUSK(0xFF353B45.toInt(), 0xFFDAD9D3.toInt(), isDark = true),
    DARK(0xFF17181A.toInt(), 0xFFCDCCC8.toInt(), isDark = true),
    BLACK(0xFF000000.toInt(), 0xFFB5B5B2.toInt(), isDark = true),
}

@Serializable
enum class ReadingFont(
    /** The name used in the page's styles. Null keeps the book's own font. */
    val family: String?,
    val regular: String? = null,
    val italic: String? = null,
    val bold: String? = null,
) {
    BOOK(null),
    LITERATA("Literata", "fonts/Literata.ttf", "fonts/Literata-Italic.ttf"),
    LORA("Lora", "fonts/Lora.ttf", "fonts/Lora-Italic.ttf"),
    SERIF("serif"),
    SANS("sans-serif"),
    ATKINSON("Atkinson Hyperlegible", "fonts/Atkinson.ttf", "fonts/Atkinson-Italic.ttf"),
    DYSLEXIC("OpenDyslexic", "fonts/OpenDyslexic-Regular.otf", "fonts/OpenDyslexic-Italic.otf", "fonts/OpenDyslexic-Bold.otf"),
    MONO("monospace"),
}

@Serializable
enum class PageAlignment { BOOK, LEFT, JUSTIFY }

@Serializable
enum class PageColumns { AUTO, ONE, TWO }

@Serializable
data class PdfSettings(
    val layout: PdfLayout = PdfLayout.SCROLL_DOWN,
    val fitWidth: Boolean = true,
    /** Gives the page the colours of the reading theme. */
    val useTheme: Boolean = true,
)

@Serializable
enum class PdfLayout { SCROLL_DOWN, SCROLL_ACROSS, PAGES }

@Serializable
data class SpeechSettings(
    val speed: Float = 1f,
    val pitch: Float = 1f,
    /** The name that the phone's speech engine uses for the voice. Null means its default. */
    val voice: String? = null,
)
