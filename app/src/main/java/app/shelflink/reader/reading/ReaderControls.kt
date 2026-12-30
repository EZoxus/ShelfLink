package app.shelflink.reader.reading

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFormat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.PageTheme
import app.shelflink.reader.ui.Message
import app.shelflink.reader.ui.SheetBars
import app.shelflink.reader.ui.TypingDialog
import app.shelflink.reader.ui.readingTime
import app.shelflink.reader.words.WordSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

private enum class Panel { CONTENTS, DISPLAY, SEARCH, SPEECH, GO_TO_PAGE }

/** Everything drawn on top of the page. Touches outside the bars go through to the page. */
@Composable
fun ReaderControls(
    model: ReaderViewModel,
    page: PageState,
    theme: PageTheme,
    actions: PageActions,
    onChange: (PageState) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            ReaderState.Loading -> LoadingBook()
            is ReaderState.Failed -> Surface(Modifier.fillMaxSize()) {
                Message(stringResource(current.message)) {
                    Button(onClick = actions::close) { Text(stringResource(R.string.back)) }
                }
            }
            is ReaderState.Ready -> ReadyControls(model, current, page, theme, actions, onChange)
        }
    }
}

/** Most books open at once, so the spinner waits a moment to avoid a flash. */
@Composable
private fun LoadingBook() {
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        isSlow = true
    }
    if (isSlow) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun ReadyControls(
    model: ReaderViewModel,
    ready: ReaderState.Ready,
    page: PageState,
    theme: PageTheme,
    actions: PageActions,
    onChange: (PageState) -> Unit,
) {
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    val close = { panel = null }
    val settings by model.settings.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val speech by model.speech.collectAsStateWithLifecycle()
    val notes by model.notes.collectAsStateWithLifecycle()
    val chapters = remember(ready) { ready.publication.chapters() }
    val isReading = speech?.book?.id == ready.book.id

    Box(Modifier.fillMaxSize()) {
        if (!page.loaded) LoadingBook()
        if (settings.showStatus) {
            val paper = if (ready.book.format == BookFormat.PDF && !settings.pdf.useTheme) PageTheme.LIGHT else theme
            StatusLine(model, ready, Color(paper.text), Modifier.align(Alignment.BottomCenter))
        }

        AnimatedVisibility(
            page.controls,
            Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it / 3 },
            exit = fadeOut() + slideOutVertically { -it / 3 },
        ) {
            TopBar(model, ready, chapters, actions, onSearch = { panel = Panel.SEARCH })
        }

        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            val selection = page.selection
            val hasBar = page.controls || selection != null || search.shown != null || isReading
            // On its own, it stays above the status line.
            val space = if (hasBar) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).padding(bottom = 16.dp)
            ReturnButton(model, ready, chapters, actions, space.padding(12.dp))
            when {
                selection != null -> SelectionBar(
                    selection = selection,
                    actions = actions,
                    onHighlight = {
                        model.highlight(selection)
                        actions.clearSelection()
                    },
                    onNote = {
                        val note = model.highlight(selection)
                        actions.clearSelection()
                        onChange(page.copy(selection = null, note = note?.id, writes = true))
                    },
                )
                search.shown != null && !page.controls -> HitBar(search, actions, onList = { panel = Panel.SEARCH }, onClose = model::stopSearch)
            }
            if (isReading && selection == null) {
                SpeechBar(checkNotNull(speech), model.player(), hasBarsBelow = page.controls, onMore = { panel = Panel.SPEECH })
            }
            AnimatedVisibility(
                page.controls,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
            ) {
                BottomBar(model, ready, chapters, isReading, actions, onOpen = { panel = it })
            }
        }
    }

    BackHandler(enabled = search.shown != null && !page.controls) { model.stopSearch() }
    BackHandler(enabled = page.selection != null) { actions.clearSelection() }

    when (panel) {
        Panel.CONTENTS -> ContentsSheet(
            model, ready, chapters, actions,
            onNote = {
                close()
                onChange(page.copy(note = it.id, writes = it.quote == null && it.text.isEmpty()))
            },
            onClose = close,
        )
        Panel.DISPLAY -> DisplaySheet(model, ready, close)
        Panel.SPEECH -> SpeechSheet(model, close)
        Panel.GO_TO_PAGE -> GoToPageDialog(ready, actions, close)
        Panel.SEARCH -> SearchScreen(
            model, ready, chapters,
            onOpen = {
                close()
                actions.openHit(it)
            },
            onClose = close,
        )
        null -> Unit
    }

    page.note?.let { id ->
        // A note that was just made takes a moment to be saved.
        notes.find { it.id == id }?.let { note ->
            NoteSheet(note, page.writes, model, actions, onClose = { onChange(page.copy(note = null, writes = false)) })
        }
    }
    page.footnote?.let { footnote ->
        FootnoteSheet(footnote, actions, onClose = { onChange(page.copy(footnote = null)) })
    }
    val lookUp by model.words.state.collectAsStateWithLifecycle()
    lookUp?.let { found ->
        WordSheet(
            found,
            onTranslate = model.words::translate,
            onOpenPage = actions::openWebPage,
            onOpenInApp = { actions.openInApp(found.text) },
            onClose = model.words::close,
        )
    }
    SpeechProblemDialog(model)
}

@Composable
private fun TopBar(
    model: ReaderViewModel,
    ready: ReaderState.Ready,
    chapters: List<Chapter>,
    actions: PageActions,
    onSearch: () -> Unit,
) {
    val book by model.book.collectAsStateWithLifecycle()
    val location by model.location.collectAsStateWithLifecycle()
    val chapterPage by model.chapterPage.collectAsStateWithLifecycle()
    val bookmark = model.bookmarkHere(location, book?.bookmarks.orEmpty(), chapterPage)
    val chapter = chapters.indexAt(location)?.let { chapters[it].title }

    TopAppBar(
        title = {
            Column {
                Text(
                    book?.title ?: ready.book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (chapter != null) {
                    Text(
                        chapter,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = actions::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        },
        actions = {
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, stringResource(R.string.search_book)) }
            IconButton(onClick = { if (bookmark == null) model.addBookmark() else model.deleteBookmark(bookmark) }) {
                if (bookmark == null) {
                    Icon(Icons.Filled.BookmarkBorder, stringResource(R.string.add_bookmark))
                } else {
                    Icon(Icons.Filled.Bookmark, stringResource(R.string.remove_bookmark), tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

@Composable
private fun BottomBar(
    model: ReaderViewModel,
    ready: ReaderState.Ready,
    chapters: List<Chapter>,
    isReading: Boolean,
    actions: PageActions,
    onOpen: (Panel) -> Unit,
) {
    val location by model.location.collectAsStateWithLifecycle()
    val book by model.book.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dragged by remember { mutableStateOf<Float?>(null) }
    val isPdf = ready.book.format == BookFormat.PDF
    val here = location?.let(model::progressOf) ?: 0.0
    val shown = dragged?.toDouble() ?: here

    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 8.dp)) {
            val percent = stringResource(R.string.percent, (shown * 100).roundToInt())
            val place = if (isPdf) {
                val pages = ready.positions.size
                stringResource(R.string.page_of, (shown * pages).roundToInt().coerceIn(1, maxOf(1, pages)), pages)
            } else {
                percent
            }
            val detail = if (dragged != null) {
                chapterAt(ready, chapters, shown)
            } else {
                book?.secondsLeft(here)?.let { stringResource(R.string.time_left, readingTime(it)) }
            }
            Text(
                if (detail == null) place else "$place  ·  $detail",
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.chapter(-1) }) {
                    Icon(Icons.Filled.ChevronLeft, stringResource(R.string.previous_chapter))
                }
                val name = stringResource(R.string.place_in_book)
                Slider(
                    value = shown.toFloat().coerceIn(0f, 1f),
                    onValueChange = { dragged = it },
                    onValueChangeFinished = {
                        val target = dragged
                        scope.launch {
                            val before = model.location.value
                            target?.let { model.locate(it.toDouble()) }?.let(actions::open)
                            // Stay here until the page has arrived, or the handle would jump back for a moment.
                            withTimeoutOrNull(1500) { model.location.first { it != before } }
                            dragged = null
                        }
                    },
                    modifier = Modifier.weight(1f).semantics { contentDescription = name },
                )
                IconButton(onClick = { actions.chapter(1) }) {
                    Icon(Icons.Filled.ChevronRight, stringResource(R.string.next_chapter))
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                BarButton(Icons.AutoMirrored.Filled.FormatListBulleted, stringResource(R.string.contents)) { onOpen(Panel.CONTENTS) }
                if (isPdf) BarButton(Icons.Filled.Numbers, stringResource(R.string.go_to_page)) { onOpen(Panel.GO_TO_PAGE) }
                BarButton(Icons.Filled.Headphones, stringResource(R.string.read_aloud)) {
                    if (isReading) onOpen(Panel.SPEECH) else actions.readAloud()
                }
                BarButton(Icons.Filled.TextFormat, stringResource(R.string.display)) { onOpen(Panel.DISPLAY) }
            }
        }
    }
}

private fun chapterAt(ready: ReaderState.Ready, chapters: List<Chapter>, progress: Double): String? {
    val place = ready.positions.lastOrNull { (it.locations.totalProgression ?: 0.0) <= progress } ?: return null
    return chapters.indexAt(place)?.let { chapters[it].title }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** The time and the progress, in small letters under the page. */
@Composable
private fun StatusLine(model: ReaderViewModel, ready: ReaderState.Ready, color: Color, modifier: Modifier) {
    val location by model.location.collectAsStateWithLifecycle()
    val chapterPage by model.chapterPage.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            time = DateFormat.getTimeFormat(context).format(Date(now))
            delay(60_000 - now % 60_000)
        }
    }
    val here = location ?: return
    val middle = when {
        ready.book.format == BookFormat.PDF -> here.locations.position?.let { stringResource(R.string.page_of, it, ready.positions.size) }
        settings.scroll -> null
        else -> {
            val left = chapterPage.count - 1 - chapterPage.index
            if (left <= 0) stringResource(R.string.last_page_in_chapter) else pluralStringResource(R.plurals.pages_left_in_chapter, left, left)
        }
    }
    val sides = WindowInsets.navigationBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    Row(
        modifier.fillMaxWidth().windowInsetsPadding(sides).height(20.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelSmall
        val soft = color.copy(alpha = 0.72f)
        Text(time, Modifier.weight(1f), style = style, color = soft, maxLines = 1)
        Text(middle.orEmpty(), style = style, color = soft, maxLines = 1)
        Text(
            stringResource(R.string.percent, (model.progressOf(here) * 100).roundToInt()),
            Modifier.weight(1f),
            style = style, color = soft, maxLines = 1, textAlign = TextAlign.End,
        )
    }
}

/** After a jump: one tap brings the reader back to where they were. */
@Composable
private fun ReturnButton(model: ReaderViewModel, ready: ReaderState.Ready, chapters: List<Chapter>, actions: PageActions, modifier: Modifier) {
    val place by model.returnTo.collectAsStateWithLifecycle()
    val target = place ?: return
    val page = target.locations.position?.takeIf { ready.book.format == BookFormat.PDF }
    val name = when {
        page != null -> stringResource(R.string.page_number, page)
        else -> chapters.indexAt(target)?.let { chapters[it].title }
            ?: stringResource(R.string.percent, (model.progressOf(target) * 100).roundToInt())
    }
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, shadowElevation = 3.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = actions::goBack, Modifier.weight(1f, fill = false)) {
                Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.back_to_place, name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = model::forgetPlace) { Icon(Icons.Filled.Close, stringResource(R.string.dismiss)) }
        }
    }
}

/** What can be done with the words that are selected in a PDF. */
@Composable
private fun SelectionBar(selection: PdfSelection, actions: PageActions, onHighlight: () -> Unit, onNote: () -> Unit) {
    FloatingBar {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            TextButton(onClick = { actions.lookUp(selection.text) }) { Text(stringResource(R.string.look_up)) }
            TextButton(onClick = onHighlight) { Text(stringResource(R.string.highlight)) }
            TextButton(onClick = onNote) { Text(stringResource(R.string.add_note)) }
            TextButton(onClick = {
                actions.copy(selection.text)
                actions.clearSelection()
            }) { Text(stringResource(R.string.copy)) }
            TextButton(onClick = { actions.share(selection.text) }) { Text(stringResource(R.string.share)) }
        }
    }
}

@Composable
private fun HitBar(search: SearchState, actions: PageActions, onList: () -> Unit, onClose: () -> Unit) {
    val shown = search.shown ?: return
    FloatingBar {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { actions.openHit(shown - 1) }, enabled = shown > 0) {
                Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.previous_hit))
            }
            TextButton(onClick = onList) { Text(stringResource(R.string.hit_of, shown + 1, search.hits.size)) }
            IconButton(onClick = { actions.openHit(shown + 1) }, enabled = shown < search.hits.lastIndex) {
                Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.next_hit))
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close_search)) }
        }
    }
}

@Composable
fun FloatingBar(content: @Composable () -> Unit) {
    Surface(
        Modifier
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
        content = content,
    )
}

@Composable
private fun FootnoteSheet(footnote: Footnote, actions: PageActions, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        SheetBars()
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.footnote), style = MaterialTheme.typography.titleLarge)
            Text(footnote.text, style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = {
                onClose()
                actions.open(footnote.link)
            }) { Text(stringResource(R.string.open_footnote)) }
        }
    }
}

@Composable
private fun GoToPageDialog(ready: ReaderState.Ready, actions: PageActions, onClose: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val place = typed.toIntOrNull()?.let { ready.positions.getOrNull(it - 1) }
    val go = {
        if (place != null) {
            onClose()
            actions.open(place)
        }
    }
    androidx.compose.material3.AlertDialog(
        properties = TypingDialog,
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.go_to_page)) },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = typed,
                onValueChange = { typed = it.filter(Char::isDigit).take(6) },
                label = { Text("1–${ready.positions.size}") },
                singleLine = true,
                isError = typed.isNotEmpty() && place == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { go() }),
            )
        },
        confirmButton = { TextButton(onClick = go, enabled = place != null) { Text(stringResource(R.string.go)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
