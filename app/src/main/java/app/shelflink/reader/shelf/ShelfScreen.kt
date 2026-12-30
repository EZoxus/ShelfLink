package app.shelflink.reader.shelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookCollection
import app.shelflink.reader.data.ShelfLayout
import app.shelflink.reader.ui.BookCover
import app.shelflink.reader.ui.ConfirmDialog
import app.shelflink.reader.ui.Message
import app.shelflink.reader.ui.TextDialog
import app.shelflink.reader.ui.WindowBars
import app.shelflink.reader.ui.WoodPainter
import app.shelflink.reader.ui.WoodTheme
import app.shelflink.reader.ui.rememberWoodPainter
import app.shelflink.reader.ui.wood
import kotlin.math.roundToInt

@Composable
fun ShelfScreen(
    model: ShelfViewModel,
    onAdd: () -> Unit,
    onOpen: (Book) -> Unit,
    onFindBooks: () -> Unit,
    onOpenSettings: () -> Unit,
    actions: BookActions,
    bottomBar: @Composable () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var showsOptions by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    val notice = state.notices.firstOrNull()
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(
                if (notice.title != null) context.getString(notice.message, notice.title) else context.getString(notice.message)
            )
            model.noticeShown(notice)
        }
    }
    val stopSearching = {
        searching = false
        model.search("")
    }
    BackHandler(enabled = searching || state.filter != ShelfFilter.All) {
        if (searching) stopSearching() else model.show(ShelfFilter.All)
    }

    val wood = state.settings.background.wood(appIsDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f)
    val painter = wood?.let { rememberWoodPainter(it) }
    if (wood != null) WindowBars(isLight = !wood.isDark, behind = MaterialTheme.colorScheme.surface)

    // Only the shelf is made of wood. Sheets and dialogs that open over it look as they do everywhere.
    WoodTheme(wood) {
        Scaffold(
            modifier = if (painter == null) Modifier else Modifier.drawBehind { with(painter) { drawWall() } },
            containerColor = if (wood == null) MaterialTheme.colorScheme.background else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                TopAppBar(
                    colors = if (wood == null) TopAppBarDefaults.topAppBarColors() else TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        if (searching) {
                            SearchBox(state.words, model::search)
                        } else {
                            Text(stringResource(R.string.app_name))
                        }
                    },
                    actions = {
                        if (searching) {
                            IconButton(onClick = stopSearching) { Icon(Icons.Filled.Close, stringResource(R.string.close_search)) }
                        } else {
                            if (!state.isEmpty) {
                                IconButton(onClick = { searching = true }) {
                                    Icon(Icons.Filled.Search, stringResource(R.string.search_shelf))
                                }
                                IconButton(onClick = { showsOptions = true }) {
                                    Icon(Icons.Filled.Tune, stringResource(R.string.shelf_options))
                                }
                            }
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Filled.Settings, stringResource(R.string.settings))
                            }
                        }
                    },
                )
            },
            bottomBar = bottomBar,
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                if (!state.isEmpty) {
                    ExtendedFloatingActionButton(
                        onClick = onAdd,
                        // Screen readers only get the icon's name, because the text can be hidden.
                        icon = { Icon(Icons.Filled.Add, stringResource(R.string.add_books)) },
                        text = { Text(stringResource(R.string.add_books)) },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    state.items == null -> Unit
                    state.isEmpty -> Message(
                        title = stringResource(R.string.shelf_empty_title),
                        body = stringResource(R.string.shelf_empty_body),
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                    ) {
                        Button(onClick = onFindBooks) { Text(stringResource(R.string.find_books)) }
                        OutlinedButton(onClick = onAdd) { Text(stringResource(R.string.add_from_phone)) }
                    }
                    else -> Books(state, model, painter, onOpen, onSelect = { selected = it.id })
                }
                if (state.importing) {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            stringResource(R.string.adding_book),
                            Modifier.padding(16.dp, 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }

    if (showsOptions) ShelfOptionsSheet(state.settings, model::changeSettings, onDismiss = { showsOptions = false })
    selected?.let { id -> BookSheet(id, model, state.collections, actions, onOpen, onDismiss = { selected = null }) }
}

@Composable
private fun SearchBox(words: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = words,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text(stringResource(R.string.search_shelf)) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun Books(state: ShelfState, model: ShelfViewModel, wood: WoodPainter?, onOpen: (Book) -> Unit, onSelect: (Book) -> Unit) {
    val items = state.items.orEmpty()
    val layout = state.settings.layout
    val grid = rememberLazyGridState()
    val inSeries = state.filter is ShelfFilter.InSeries
    LazyVerticalGrid(
        state = grid,
        modifier = if (wood == null) Modifier else Modifier.drawBehind { drawShelves(wood, grid, layout) },
        // Books would come loose from their shelves if the list could be stretched.
        overscrollEffect = if (wood == null) rememberOverscrollEffect() else null,
        columns = when (layout) {
            ShelfLayout.GRID -> GridCells.Adaptive(104.dp)
            ShelfLayout.COVERS -> GridCells.Adaptive(150.dp)
            ShelfLayout.LIST -> GridCells.Fixed(1)
        },
        // The bottom space keeps the last row clear of the button.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(
            when {
                // Room for the shelf that each row stands on.
                wood != null && layout != ShelfLayout.GRID -> WoodPainter.PLANK + 18.dp
                layout == ShelfLayout.LIST -> 4.dp
                else -> 20.dp
            }
        ),
    ) {
        item(key = "filters", span = { GridItemSpan(maxLineSpan) }) { Filters(state, model) }
        state.current?.let { book ->
            item(key = "current", span = { GridItemSpan(maxLineSpan) }) {
                ContinueCard(book, model, onOpen = { onOpen(book) }, onSelect = { onSelect(book) })
            }
        }
        if (items.isEmpty()) {
            item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(if (state.filter is ShelfFilter.InCollection && state.words.isEmpty()) R.string.collection_empty else R.string.no_matching_books),
                    Modifier.padding(vertical = 40.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(items, key = { it.books.first().id }, contentType = { layout }) { item ->
            val openSeries = { model.show(ShelfFilter.InSeries(item.book.series.orEmpty())) }
            BookItem(
                item,
                layout,
                model,
                onWood = wood != null,
                inSeries = inSeries,
                onOpen = if (item.isStack) openSeries else ({ onOpen(item.book) }),
                onSelect = if (item.isStack) openSeries else ({ onSelect(item.book) }),
                Modifier.animateItem(),
            )
        }
    }
}

/** Puts a wooden shelf under every row of books, and the shadows of the books on the wall. */
private fun DrawScope.drawShelves(wood: WoodPainter, grid: LazyGridState, layout: ShelfLayout) = with(wood) {
    val info = grid.layoutInfo
    val rows = info.visibleItemsInfo.filter { it.contentType == layout }.groupBy { it.row }
    val listCover = Size(LIST_COVER.toPx(), LIST_COVER.toPx() * 1.5f)
    for (row in rows.values) {
        for (item in row) {
            val corner = Offset(item.offset.x.toFloat(), (item.offset.y - info.viewportStartOffset).toFloat())
            val cover = when (layout) {
                // The title is under the shelf, like a label.
                ShelfLayout.GRID, ShelfLayout.COVERS -> Size(item.size.width.toFloat(), item.size.width * 1.5f)
                ShelfLayout.LIST -> listCover
            }
            val top = if (layout == ShelfLayout.LIST) corner.y + item.size.height - cover.height else corner.y
            drawBookShadow(Offset(corner.x, top), cover)
        }
        val first = row.first()
        val bottom = if (layout == ShelfLayout.LIST) first.size.height.toFloat() else first.size.width * 1.5f
        drawPlank(first.offset.y - info.viewportStartOffset + bottom)
    }
}

private val LIST_COVER = 52.dp

@Composable
private fun Filters(state: ShelfState, model: ShelfViewModel) {
    var editing by remember { mutableStateOf<BookCollection?>(null) }
    var removing by remember { mutableStateOf<BookCollection?>(null) }

    @Composable
    fun Chip(filter: ShelfFilter, text: String) = FilterChip(
        selected = state.filter == filter,
        onClick = { model.show(if (state.filter == filter) ShelfFilter.All else filter) },
        label = { Text(text, maxLines = 1) },
    )

    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (state.filter as? ShelfFilter.InSeries)?.let { Chip(it, it.name) }
            Chip(ShelfFilter.All, stringResource(R.string.filter_all))
            Chip(ShelfFilter.Reading, stringResource(R.string.filter_reading))
            Chip(ShelfFilter.Unread, stringResource(R.string.filter_unread))
            Chip(ShelfFilter.Finished, stringResource(R.string.filter_finished))
            Chip(ShelfFilter.Favourites, stringResource(R.string.filter_favourites))
            for (collection in state.collections) Chip(ShelfFilter.InCollection(collection.id), collection.name)
        }
        val shown = (state.filter as? ShelfFilter.InCollection)?.let { f -> state.collections.find { it.id == f.id } }
        if (shown != null) {
            Row {
                TextButton(onClick = { editing = shown }) { Text(stringResource(R.string.rename)) }
                TextButton(onClick = { removing = shown }) { Text(stringResource(R.string.delete_collection)) }
            }
        }
    }
    editing?.let { collection ->
        TextDialog(
            title = stringResource(R.string.rename_collection),
            label = stringResource(R.string.name),
            initial = collection.name,
            action = stringResource(R.string.save),
            onDone = { model.renameCollection(collection, it) },
            onDismiss = { editing = null },
        )
    }
    removing?.let { collection ->
        ConfirmDialog(
            title = stringResource(R.string.delete_collection_title, collection.name),
            body = stringResource(R.string.delete_collection_body),
            action = stringResource(R.string.delete),
            onConfirm = { model.removeCollection(collection) },
            onDismiss = { removing = null },
        )
    }
}

/** The book to go on with, one tap away. */
@Composable
private fun ContinueCard(book: Book, model: ShelfViewModel, onOpen: () -> Unit, onSelect: () -> Unit) {
    val progress = book.progress ?: 0.0
    Card(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).combinedClickable(onClick = onOpen, onLongClick = onSelect),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(model.cover(book), book.title, book.author, Modifier.width(72.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.continue_reading),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.progress_percent, (progress * 100).roundToInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
                ProgressLine(progress)
            }
        }
    }
}

@Composable
private fun ProgressLine(progress: Double, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { progress.toFloat() },
        modifier = modifier.fillMaxWidth().height(4.dp),
        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** One book, or the books of a series on top of each other. */
@Composable
private fun BookItem(
    item: ShelfItem,
    layout: ShelfLayout,
    model: ShelfViewModel,
    onWood: Boolean,
    inSeries: Boolean,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    val book = item.book
    val title = if (item.isStack) book.series.orEmpty() else book.title
    val progress = when {
        item.isStack -> pluralStringResource(R.plurals.books_in_series, item.books.size, item.books.size)
        book.isFinished -> stringResource(R.string.finished)
        book.isStarted -> stringResource(R.string.progress_percent, ((book.progress ?: 0.0) * 100).roundToInt())
        else -> stringResource(R.string.not_started)
    }
    val place = book.seriesPlace?.takeIf { inSeries }?.let { stringResource(R.string.series_place, it) }
    val status = listOfNotNull(place, progress).joinToString(" · ")
    val showsProgress = book.isStarted && !item.isStack
    val description = "$title, $status"
    val touch = modifier
        .combinedClickable(
            onClick = onOpen,
            onLongClick = onSelect,
            onLongClickLabel = stringResource(R.string.book_options),
        )

    when (layout) {
        ShelfLayout.LIST -> Row(
            touch.fillMaxWidth().padding(top = 6.dp, bottom = if (onWood) 0.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            // On wood, the cover has to touch the shelf, also when the words next to it are larger.
            verticalAlignment = if (onWood) Alignment.Bottom else Alignment.CenterVertically,
        ) {
            Covers(item, model, Modifier.width(LIST_COVER))
            Column(
                Modifier.weight(1f).align(Alignment.CenterVertically),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(book.author, status).joinToString(" · ")
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showsProgress) ProgressLine(book.progress ?: 0.0, Modifier.padding(top = 4.dp))
            }
            if (!item.isStack) Marks(book, Modifier.align(Alignment.CenterVertically))
        }
        ShelfLayout.COVERS -> Box(touch.semantics { contentDescription = description }) {
            Covers(item, model, Modifier.fillMaxWidth())
            if (showsProgress) ProgressLine(book.progress ?: 0.0, Modifier.align(Alignment.BottomCenter))
            if (!item.isStack) Marks(book, Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        ShelfLayout.GRID -> Column(touch, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                Covers(item, model, Modifier.fillMaxWidth())
                if (!item.isStack) Marks(book, Modifier.align(Alignment.TopEnd).padding(5.dp))
            }
            Text(
                title,
                Modifier.padding(top = if (onWood) WoodPainter.PLANK + 2.dp else 0.dp),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The cover of a book. For a series, the next covers look out from behind it. */
@Composable
private fun Covers(item: ShelfItem, model: ShelfViewModel, modifier: Modifier) {
    val book = item.book
    if (!item.isStack) return BookCover(model.cover(book), book.title, book.author, modifier)
    // Up to two more, starting with the ones that come after the book on top.
    val at = item.books.indexOf(book)
    val behind = (item.books.drop(at + 1) + item.books.take(at)).take(2)
    Box(modifier.aspectRatio(2f / 3f)) {
        for ((index, other) in behind.withIndex().reversed()) {
            val size = 0.82f - 0.06f * index
            BookCover(
                model.cover(other), other.title, other.author,
                Modifier.fillMaxWidth(size).align(if (index == 1 || behind.size == 1) Alignment.BottomEnd else BiasAlignment(0.15f, 1f)),
            )
        }
        BookCover(model.cover(book), book.title, book.author, Modifier.fillMaxWidth(0.86f).align(Alignment.BottomStart))
    }
}

/** Small signs for a finished or favourite book. */
@Composable
private fun Marks(book: Book, modifier: Modifier = Modifier) {
    if (!book.isFinished && !book.isFavourite) return
    Row(
        modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), CircleShape).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val size = Modifier.width(16.dp).height(16.dp)
        if (book.isFavourite) Icon(Icons.Filled.Favorite, stringResource(R.string.favourite), size, tint = Color(0xFFC2415C))
        if (book.isFinished) Icon(Icons.Filled.CheckCircle, stringResource(R.string.finished), size, tint = MaterialTheme.colorScheme.primary)
    }
}
