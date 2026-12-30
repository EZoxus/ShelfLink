package app.shelflink.reader.shelf

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.Book
import app.shelflink.reader.data.BookCollection
import app.shelflink.reader.data.ShelfBackground
import app.shelflink.reader.data.ShelfLayout
import app.shelflink.reader.data.ShelfSettings
import app.shelflink.reader.data.ShelfSort
import app.shelflink.reader.ui.ActionRow
import app.shelflink.reader.ui.BookCover
import app.shelflink.reader.ui.ConfirmDialog
import app.shelflink.reader.ui.SectionTitle
import app.shelflink.reader.ui.SheetBars
import app.shelflink.reader.ui.SwitchRow
import app.shelflink.reader.ui.TextDialog
import app.shelflink.reader.ui.TypingDialog
import app.shelflink.reader.ui.readingTime
import kotlin.math.roundToInt

/** Things to do with a book that leave the shelf. */
interface BookActions {
    fun shareBook(book: Book)
    fun shareNotes(book: Book)
    fun openSource(book: Book)
}

@Composable
fun ShelfOptionsSheet(
    settings: ShelfSettings,
    onChange: ((ShelfSettings) -> ShelfSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBars()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionTitle(stringResource(R.string.layout))
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (layout in ShelfLayout.entries) {
                    FilterChip(settings.layout == layout, { onChange { it.copy(layout = layout) } }, { Text(stringResource(layout.label)) })
                }
            }
            SectionTitle(stringResource(R.string.sort_by))
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (sort in ShelfSort.entries) {
                    FilterChip(settings.sort == sort, { onChange { it.copy(sort = sort) } }, { Text(stringResource(sort.label)) })
                }
            }
            SectionTitle(stringResource(R.string.shelf_background))
            BackgroundChoices(settings.background) { chosen -> onChange { it.copy(background = chosen) } }
            SwitchRow(stringResource(R.string.reverse_order), settings.reversed) { on -> onChange { it.copy(reversed = on) } }
            SwitchRow(stringResource(R.string.show_continue), settings.showContinue) { on -> onChange { it.copy(showContinue = on) } }
            SwitchRow(stringResource(R.string.group_series), settings.groupSeries) { on -> onChange { it.copy(groupSeries = on) } }
        }
    }
}

/** What the shelf is made of, with a piece of each to look at. */
@Composable
fun BackgroundChoices(chosen: ShelfBackground, onChoose: (ShelfBackground) -> Unit) {
    val natural = ImageBitmap.imageResource(R.drawable.wood_natural)
    val black = ImageBitmap.imageResource(R.drawable.wood_black)
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (background in ShelfBackground.entries) {
            val pieces = when (background) {
                ShelfBackground.AUTOMATIC -> listOf(natural, black)
                ShelfBackground.NATURAL -> listOf(natural)
                ShelfBackground.BLACK -> listOf(black)
                ShelfBackground.PLAIN -> emptyList()
            }
            FilterChip(
                selected = background == chosen,
                onClick = { onChoose(background) },
                label = { Text(stringResource(background.label)) },
                leadingIcon = if (pieces.isEmpty()) null else ({
                    Row(Modifier.clip(CircleShape)) {
                        for (piece in pieces) {
                            Image(piece, null, Modifier.size(20.dp / pieces.size, 20.dp), contentScale = ContentScale.Crop)
                        }
                    }
                }),
            )
        }
    }
    if (chosen == ShelfBackground.AUTOMATIC) {
        Text(
            stringResource(R.string.background_automatic_detail),
            Modifier.padding(20.dp, 0.dp, 20.dp, 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ShelfBackground.label
    get() = when (this) {
        ShelfBackground.AUTOMATIC -> R.string.background_automatic
        ShelfBackground.NATURAL -> R.string.background_natural
        ShelfBackground.BLACK -> R.string.background_black
        ShelfBackground.PLAIN -> R.string.background_plain
    }

private val ShelfLayout.label
    get() = when (this) {
        ShelfLayout.GRID -> R.string.layout_grid
        ShelfLayout.COVERS -> R.string.layout_covers
        ShelfLayout.LIST -> R.string.layout_list
    }

private val ShelfSort.label
    get() = when (this) {
        ShelfSort.RECENT -> R.string.sort_recent
        ShelfSort.ADDED -> R.string.sort_added
        ShelfSort.TITLE -> R.string.sort_title
        ShelfSort.AUTHOR -> R.string.sort_author
        ShelfSort.PROGRESS -> R.string.sort_progress
    }

private enum class BookDialog { EDIT, COLLECTIONS, NEW_COLLECTION, START_OVER, REMOVE }

/** Everything about one book, opened by holding its cover. */
@Composable
fun BookSheet(
    bookId: String,
    model: ShelfViewModel,
    collections: List<BookCollection>,
    actions: BookActions,
    onOpen: (Book) -> Unit,
    onDismiss: () -> Unit,
) {
    val books by model.books.collectAsStateWithLifecycle()
    val log by model.readingLog.collectAsStateWithLifecycle()
    val notes by remember(bookId) { model.notes(bookId) }.collectAsStateWithLifecycle(emptyList())
    var dialog by remember { mutableStateOf<BookDialog?>(null) }
    val book = books?.find { it.id == bookId }
    if (book == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBars()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(
                Modifier.padding(20.dp, 0.dp, 20.dp, 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(model.cover(book), book.title, book.author, Modifier.width(84.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge)
                    book.author?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    book.series?.let { series ->
                        Text(
                            listOfNotNull(series, book.seriesPlace?.let { stringResource(R.string.series_place, it) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val seconds = log?.secondsIn(bookId) ?: 0
                    val facts = listOfNotNull(
                        book.format.name,
                        when {
                            book.isFinished -> stringResource(R.string.finished)
                            book.isStarted -> stringResource(R.string.progress_percent, ((book.progress ?: 0.0) * 100).roundToInt())
                            else -> stringResource(R.string.not_started)
                        },
                        if (seconds >= 60) stringResource(R.string.time_read, readingTime(seconds)) else null,
                    )
                    Text(
                        facts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Button(
                onClick = {
                    onDismiss()
                    onOpen(book)
                },
                Modifier.fillMaxWidth().padding(20.dp, 0.dp, 20.dp, 8.dp),
            ) { Text(stringResource(if (book.isStarted) R.string.continue_reading else R.string.read)) }

            ActionRow(
                if (book.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                stringResource(if (book.isFavourite) R.string.remove_favourite else R.string.add_favourite),
            ) { model.setFavourite(book, !book.isFavourite) }
            ActionRow(
                Icons.Filled.CheckCircle,
                stringResource(if (book.isFinished) R.string.mark_unfinished else R.string.mark_finished),
            ) { model.setFinished(book, !book.isFinished) }
            ActionRow(
                Icons.AutoMirrored.Filled.LibraryBooks,
                stringResource(R.string.collections),
                collections.filter { book.id in it.books }.joinToString { it.name }.ifEmpty { null },
            ) { dialog = if (collections.isEmpty()) BookDialog.NEW_COLLECTION else BookDialog.COLLECTIONS }
            ActionRow(Icons.Filled.Edit, stringResource(R.string.edit_details)) { dialog = BookDialog.EDIT }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            if (notes.isNotEmpty()) {
                ActionRow(
                    Icons.Filled.FormatQuote,
                    stringResource(R.string.share_notes),
                    pluralStringResource(R.plurals.note_count, notes.size, notes.size),
                ) { actions.shareNotes(book) }
            }
            ActionRow(Icons.Filled.Share, stringResource(R.string.share_book)) { actions.shareBook(book) }
            if (book.source != null) {
                ActionRow(Icons.Filled.Language, stringResource(R.string.open_book_page)) { actions.openSource(book) }
            }
            if (book.isStarted || book.isFinished) {
                ActionRow(Icons.Filled.Replay, stringResource(R.string.start_over)) { dialog = BookDialog.START_OVER }
            }
            ActionRow(Icons.Filled.Delete, stringResource(R.string.remove_book_action)) { dialog = BookDialog.REMOVE }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        BookDialog.EDIT -> EditDialog(book, model, close)
        BookDialog.COLLECTIONS -> CollectionsDialog(book, collections, model, onNew = { dialog = BookDialog.NEW_COLLECTION }, close)
        BookDialog.NEW_COLLECTION -> TextDialog(
            title = stringResource(R.string.new_collection),
            label = stringResource(R.string.name),
            initial = "",
            action = stringResource(R.string.create),
            onDone = { model.createCollection(it, book) },
            onDismiss = close,
        )
        BookDialog.START_OVER -> ConfirmDialog(
            title = stringResource(R.string.start_over_title),
            body = stringResource(R.string.start_over_body),
            action = stringResource(R.string.start_over),
            onConfirm = { model.startOver(book) },
            onDismiss = close,
        )
        BookDialog.REMOVE -> ConfirmDialog(
            title = stringResource(R.string.remove_title, book.title),
            body = stringResource(R.string.remove_body),
            action = stringResource(R.string.remove),
            onConfirm = {
                onDismiss()
                model.remove(book)
            },
            onDismiss = close,
        )
        null -> Unit
    }
}

@Composable
private fun EditDialog(book: Book, model: ShelfViewModel, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.author.orEmpty()) }
    var series by remember { mutableStateOf(book.series.orEmpty()) }
    var number by remember { mutableStateOf(book.seriesPlace.orEmpty()) }
    AlertDialog(
        properties = TypingDialog,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_details)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.book_title)) })
                OutlinedTextField(author, { author = it }, label = { Text(stringResource(R.string.author)) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(series, { series = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.series)) })
                    OutlinedTextField(
                        number,
                        { text -> number = text.filter { it.isDigit() || it in ".," }.take(5) },
                        Modifier.width(84.dp),
                        label = { Text(stringResource(R.string.series_number), maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    model.changeDetails(book, title, author, series, number)
                },
                enabled = title.isNotBlank(),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CollectionsDialog(
    book: Book,
    collections: List<BookCollection>,
    model: ShelfViewModel,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.collections)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (collection in collections) {
                    val isMember = book.id in collection.books
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(isMember, { model.setInCollection(collection, book, it) })
                        Text(collection.name)
                    }
                }
                TextButton(onClick = onNew) { Text(stringResource(R.string.new_collection)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
