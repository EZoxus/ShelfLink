package app.shelflink.reader.reading

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.PageAlignment
import app.shelflink.reader.data.PageColumns
import app.shelflink.reader.data.PageTheme
import app.shelflink.reader.data.PdfLayout
import app.shelflink.reader.data.ReadingFont
import app.shelflink.reader.data.ReadingSettings
import app.shelflink.reader.ui.SectionTitle
import app.shelflink.reader.ui.SheetBars
import app.shelflink.reader.ui.SwitchRow
import org.readium.r2.shared.publication.Layout

private typealias Update = ((ReadingSettings) -> ReadingSettings) -> Unit

/** How the page looks. The sheet leaves the top of the page visible, so that every change can be seen. */
@Composable
fun DisplaySheet(model: ReaderViewModel, ready: ReaderState.Ready, onClose: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val isPdf = ready.book.format == BookFormat.PDF
    // The text of a comic or a picture book is part of the page and can't be changed.
    val hasText = !isPdf && ready.publication.metadata.layout != Layout.FIXED
    val tabs = listOfNotNull(R.string.theme, R.string.text_settings.takeIf { hasText }, R.string.page_settings)
    var tab by rememberSaveable { mutableStateOf(tabs[0]) }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color.Transparent,
    ) {
        SheetBars()
        Column(Modifier.fillMaxHeight(0.55f)) {
            PrimaryTabRow(tabs.indexOf(tab), containerColor = Color.Transparent) {
                for (title in tabs) {
                    Tab(
                        tab == title,
                        onClick = { tab = title },
                        text = { Text(stringResource(title)) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Every tab starts at its top.
            val scroll = key(tab) { rememberScrollState() }
            Column(Modifier.verticalScroll(scroll).padding(bottom = 24.dp)) {
                when (tab) {
                    R.string.theme -> ThemeTab(settings, isPdf, hasText, model::updateSettings)
                    R.string.text_settings -> TextTab(settings, model::updateSettings)
                    else -> PageTab(settings, isPdf, hasText, model::updateSettings)
                }
            }
        }
    }
}

@Composable
private fun ThemeTab(settings: ReadingSettings, isPdf: Boolean, hasText: Boolean, update: Update) {
    Themes(settings.theme, PageTheme.entries) { theme -> update { it.copy(theme = theme) } }
    SwitchRow(stringResource(R.string.follow_phone), settings.followPhone) { on -> update { it.copy(followPhone = on) } }
    if (settings.followPhone) {
        SectionTitle(stringResource(R.string.in_dark_mode))
        Themes(settings.darkTheme, PageTheme.entries.filter { it.isDark }) { theme -> update { it.copy(darkTheme = theme) } }
    }
    SwitchRow(stringResource(R.string.phone_brightness), settings.brightness == null) { on ->
        update { it.copy(brightness = if (on) null else 0.5f) }
    }
    settings.brightness?.let { brightness ->
        val name = stringResource(R.string.brightness)
        Slider(
            brightness,
            onValueChange = { value -> update { it.copy(brightness = value) } },
            Modifier.padding(horizontal = 20.dp).semantics { contentDescription = name },
            valueRange = 0.01f..1f,
        )
    }
    if (isPdf) {
        SwitchRow(stringResource(R.string.theme_on_pdf), settings.pdf.useTheme) { on -> update { it.copy(pdf = it.pdf.copy(useTheme = on)) } }
    } else if (hasText) {
        SwitchRow(stringResource(R.string.dim_images), settings.dimImages) { on -> update { it.copy(dimImages = on) } }
    }
}

private val PageTheme.title
    get() = when (this) {
        PageTheme.LIGHT -> R.string.theme_light
        PageTheme.PAPER -> R.string.theme_paper
        PageTheme.SEPIA -> R.string.theme_sepia
        PageTheme.SAGE -> R.string.theme_sage
        PageTheme.DUSK -> R.string.theme_dusk
        PageTheme.DARK -> R.string.theme_dark
        PageTheme.BLACK -> R.string.theme_black
    }

@Composable
private fun Themes(selected: PageTheme, themes: List<PageTheme>, onChoose: (PageTheme) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp)) {
        for (theme in themes) {
            val isSelected = theme == selected
            Column(
                Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .selectable(isSelected, role = Role.RadioButton) { onChoose(theme) }
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val border = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(
                    Modifier.size(52.dp).border(if (isSelected) 3.dp else 1.dp, border, CircleShape).padding(if (isSelected) 5.dp else 1.dp)
                        .background(Color(theme.background), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text("Aa", color = Color(theme.text), style = MaterialTheme.typography.titleMedium) }
                Text(stringResource(theme.title), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun TextTab(settings: ReadingSettings, update: Update) {
    Stepper(
        stringResource(R.string.text_size),
        stringResource(R.string.percent, settings.textSize),
        lessName = stringResource(R.string.smaller_text),
        moreName = stringResource(R.string.larger_text),
        canLess = settings.textSize > ReadingSettings.TEXT_SIZES.first,
        canMore = settings.textSize < ReadingSettings.TEXT_SIZES.last,
        onLess = { update { it.copy(textSize = (it.textSize - ReadingSettings.TEXT_SIZE_STEP).coerceIn(ReadingSettings.TEXT_SIZES)) } },
        onMore = { update { it.copy(textSize = (it.textSize + ReadingSettings.TEXT_SIZE_STEP).coerceIn(ReadingSettings.TEXT_SIZES)) } },
    )
    SectionTitle(stringResource(R.string.font))
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (font in ReadingFont.entries) {
            FilterChip(
                selected = settings.font == font,
                onClick = { update { it.copy(font = font) } },
                label = { Text(font.title(), fontFamily = font.preview()) },
            )
        }
    }
    SwitchRow(stringResource(R.string.bold_text), settings.bold) { on -> update { it.copy(bold = on) } }

    SectionTitle(stringResource(R.string.spacing))
    Spacing(R.string.line_spacing, settings.lineSpacing, 100..200, 10, start = 140) { value -> update { it.copy(lineSpacing = value) } }
    Spacing(R.string.paragraph_spacing, settings.paragraphSpacing, 0..200, 20, start = 60) { value -> update { it.copy(paragraphSpacing = value) } }
    Spacing(R.string.letter_spacing, settings.letterSpacing, 0..50, 5, start = 5) { value -> update { it.copy(letterSpacing = value) } }
    Spacing(R.string.word_spacing, settings.wordSpacing, 0..100, 10, start = 10) { value -> update { it.copy(wordSpacing = value) } }

    SectionTitle(stringResource(R.string.alignment))
    Choices(
        listOf(PageAlignment.BOOK to R.string.as_in_book, PageAlignment.LEFT to R.string.align_left, PageAlignment.JUSTIFY to R.string.align_justify),
        settings.alignment,
    ) { value -> update { it.copy(alignment = value) } }
    SwitchRow(stringResource(R.string.hyphens), settings.hyphens) { on -> update { it.copy(hyphens = on) } }
    TextButton(onClick = { update(ReadingSettings::withoutTextChanges) }, Modifier.padding(start = 8.dp)) {
        Text(stringResource(R.string.reset_text))
    }
}

@Composable
private fun ReadingFont.title() = when (this) {
    ReadingFont.BOOK -> stringResource(R.string.font_book)
    ReadingFont.SERIF -> stringResource(R.string.font_serif)
    ReadingFont.SANS -> stringResource(R.string.font_sans)
    ReadingFont.MONO -> stringResource(R.string.font_mono)
    else -> checkNotNull(family)
}

/** Each font's name is written in that font. */
@Composable
private fun ReadingFont.preview(): FontFamily? {
    val assets = LocalContext.current.assets
    return remember(this) {
        when (this) {
            ReadingFont.BOOK -> null
            ReadingFont.SERIF -> FontFamily.Serif
            ReadingFont.SANS -> FontFamily.SansSerif
            ReadingFont.MONO -> FontFamily.Monospace
            else -> FontFamily(Font(checkNotNull(regular), assets))
        }
    }
}

@Composable
private fun PageTab(settings: ReadingSettings, isPdf: Boolean, hasText: Boolean, update: Update) {
    if (isPdf) {
        SectionTitle(stringResource(R.string.moving))
        Choices(
            listOf(PdfLayout.SCROLL_DOWN to R.string.scroll_down, PdfLayout.SCROLL_ACROSS to R.string.scroll_across, PdfLayout.PAGES to R.string.turn_pages),
            settings.pdf.layout,
        ) { value -> update { it.copy(pdf = it.pdf.copy(layout = value)) } }
        SectionTitle(stringResource(R.string.page_size))
        Choices(listOf(true to R.string.fit_width, false to R.string.fit_page), settings.pdf.fitWidth) { value ->
            update { it.copy(pdf = it.pdf.copy(fitWidth = value)) }
        }
    } else if (hasText) {
        SectionTitle(stringResource(R.string.moving))
        Choices(listOf(false to R.string.turn_pages, true to R.string.scroll), settings.scroll) { value -> update { it.copy(scroll = value) } }
        Stepper(
            stringResource(R.string.margins),
            stringResource(R.string.percent, settings.margins),
            canLess = settings.margins > 0,
            canMore = settings.margins < 300,
            onLess = { update { it.copy(margins = maxOf(0, it.margins - 25)) } },
            onMore = { update { it.copy(margins = minOf(300, it.margins + 25)) } },
        )
        if (!settings.scroll) {
            SectionTitle(stringResource(R.string.columns))
            Choices(
                listOf(PageColumns.AUTO to R.string.columns_auto, PageColumns.ONE to R.string.columns_one, PageColumns.TWO to R.string.columns_two),
                settings.columns,
            ) { value -> update { it.copy(columns = value) } }
        }
    }
    SwitchRow(stringResource(R.string.tap_to_turn), settings.tapToTurn) { on -> update { it.copy(tapToTurn = on) } }
    SwitchRow(stringResource(R.string.volume_keys), settings.volumeKeys) { on -> update { it.copy(volumeKeys = on) } }
    SwitchRow(stringResource(R.string.animate_pages), settings.animatePages) { on -> update { it.copy(animatePages = on) } }
    SwitchRow(stringResource(R.string.show_status), settings.showStatus) { on -> update { it.copy(showStatus = on) } }
    SwitchRow(stringResource(R.string.keep_screen_on), settings.keepScreenOn) { on -> update { it.copy(keepScreenOn = on) } }
}

@Composable
private fun <T> Choices(choices: List<Pair<T, Int>>, selected: T, onChoose: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        choices.forEachIndexed { index, (value, title) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onChoose(value) },
                shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                icon = {},
                label = { Text(stringResource(title), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) },
            )
        }
    }
}

/** Below the smallest value, the book's own spacing comes back. */
@Composable
private fun Spacing(@StringRes title: Int, value: Int?, range: IntRange, step: Int, start: Int, onChange: (Int?) -> Unit) {
    Stepper(
        stringResource(title),
        if (value == null) stringResource(R.string.as_in_book) else stringResource(R.string.percent, value),
        canLess = value != null,
        canMore = value == null || value < range.last,
        onLess = { onChange(value?.minus(step)?.takeIf { it >= range.first }) },
        onMore = { onChange(if (value == null) start else minOf(range.last, value + step)) },
    )
}

@Composable
private fun Stepper(
    title: String,
    value: String,
    canLess: Boolean,
    canMore: Boolean,
    onLess: () -> Unit,
    onMore: () -> Unit,
    lessName: String = stringResource(R.string.less, title),
    moreName: String = stringResource(R.string.more, title),
) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        IconButton(onClick = onLess, enabled = canLess) { Icon(Icons.Filled.Remove, lessName) }
        Text(value, Modifier.weight(0.7f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = onMore, enabled = canMore) { Icon(Icons.Filled.Add, moreName) }
    }
}
