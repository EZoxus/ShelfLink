package app.shelflink.reader.reading

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.Bookmark
import app.shelflink.reader.data.Note
import app.shelflink.reader.data.NoteColor
import app.shelflink.reader.data.notesAsMarkdown
import app.shelflink.reader.ui.SheetBars
import app.shelflink.reader.ui.SwitchRow
import app.shelflink.reader.ui.shareText
import kotlin.math.roundToInt

/** Every way to jump somewhere: chapters, bookmarks and notes. */
@Composable
fun ContentsSheet(
    model: ReaderViewModel,
    ready: ReaderState.Ready,
    chapters: List<Chapter>,
    actions: PageActions,
    onNote: (Note) -> Unit,
    onClose: () -> Unit,
) {
    val book by model.book.collectAsStateWithLifecycle()
    val notes by model.notes.collectAsStateWithLifecycle()
    val location by model.location.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBars()
        Column(Modifier.fillMaxHeight(0.85f)) {
            PrimaryTabRow(tab, containerColor = Color.Transparent) {
                listOf(R.string.contents, R.string.bookmarks, R.string.notes).forEachIndexed { index, title ->
                    Tab(tab == index, onClick = { tab = index }, text = { Text(stringResource(title), maxLines = 1) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when (tab) {
                0 -> Chapters(chapters, chapters.indexAt(location)) {
                    onClose()
                    actions.open(it.link)
                }
                1 -> Bookmarks(model, book?.bookmarks.orEmpty(), chapters, isPdf = ready.book.format == BookFormat.PDF) {
                    onClose()
                    it.locator.toLocator()?.let(actions::open)
                }
                2 -> Notes(
                    model, notes,
                    onOpen = {
                        onClose()
                        it.locator.toLocator()?.let(actions::open)
                    },
                    onEdit = onNote,
                )
            }
        }
    }
}

@Composable
private fun Chapters(chapters: List<Chapter>, current: Int?, onOpen: (Chapter) -> Unit) {
    if (chapters.isEmpty()) return SheetMessage(stringResource(R.string.no_contents))
    val list = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, (current ?: 0) - 3))
    LazyColumn(state = list) {
        itemsIndexed(chapters) { index, chapter ->
            val isHere = index == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (isHere) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .selectable(isHere) { onOpen(chapter) }
                    .heightIn(min = 50.dp)
                    .padding(start = (24 + 16 * chapter.depth.coerceAtMost(5)).dp, top = 8.dp, end = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(chapter.title, Modifier.weight(1f), fontWeight = if (isHere) FontWeight.SemiBold else null)
                chapter.page?.let {
                    Text(
                        "${it + 1}",
                        Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Bookmarks(model: ReaderViewModel, bookmarks: List<Bookmark>, chapters: List<Chapter>, isPdf: Boolean, onOpen: (Bookmark) -> Unit) {
    if (bookmarks.isEmpty()) return SheetMessage(stringResource(R.string.no_bookmarks))
    LazyColumn {
        items(bookmarks.sortedBy { it.progress ?: 0.0 }) { bookmark ->
            val place = remember(bookmark) { bookmark.locator.toLocator() }
            val page = place?.locations?.position?.takeIf { isPdf }
            PlaceRow(
                title = bookmark.chapter ?: chapters.indexAt(place)?.let { chapters[it].title },
                detail = if (page != null) stringResource(R.string.page_number, page) else percent(bookmark.progress),
                onOpen = { onOpen(bookmark) },
            ) {
                IconButton(onClick = { model.deleteBookmark(bookmark) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.remove_bookmark), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun percent(progress: Double?) = stringResource(R.string.percent, ((progress ?: 0.0) * 100).roundToInt())

@Composable
private fun PlaceRow(title: String?, detail: String, onOpen: () -> Unit, button: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 56.dp).padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title ?: detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (title != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        button()
    }
}

@Composable
private fun Notes(model: ReaderViewModel, notes: List<Note>, onOpen: (Note) -> Unit, onEdit: (Note) -> Unit) {
    val book by model.book.collectAsStateWithLifecycle()
    val activity: Activity? = LocalActivity.current
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { model.notePage()?.let(onEdit) }, Modifier.weight(1f, fill = false)) {
            Text(stringResource(R.string.note_on_page))
        }
        Box(Modifier.weight(0.01f))
        if (notes.isNotEmpty()) {
            IconButton(onClick = { book?.let { activity?.shareText(notesAsMarkdown(it, notes), it.title) } }) {
                Icon(Icons.Filled.Share, stringResource(R.string.share_notes))
            }
        }
    }
    if (notes.isEmpty()) return SheetMessage(stringResource(R.string.no_notes))
    LazyColumn {
        items(notes, key = { it.id }) { note ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(note) }.padding(start = 24.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.width(4.dp).height(40.dp).clip(CircleShape).background(Color(note.color.rgb)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    note.quote?.let { Text(it, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    if (note.text.isNotEmpty()) {
                        Text(note.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                    }
                    val place = note.page?.let { stringResource(R.string.page_number, it) } ?: percent(note.progress)
                    Text(
                        if (note.chapter == null) place else "${note.chapter}  ·  $place",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onEdit(note) }) {
                    Icon(Icons.Filled.EditNote, stringResource(R.string.add_note), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private val NoteColor.title
    get() = when (this) {
        NoteColor.YELLOW -> R.string.colour_yellow
        NoteColor.GREEN -> R.string.colour_green
        NoteColor.BLUE -> R.string.colour_blue
        NoteColor.PINK -> R.string.colour_pink
        NoteColor.PURPLE -> R.string.colour_purple
    }

/** Changes a highlight's colour and its note. Everything is saved, also when the sheet is swiped away. */
@Composable
fun NoteSheet(note: Note, writes: Boolean, model: ReaderViewModel, actions: PageActions, onClose: () -> Unit) {
    var text by rememberSaveable(note.id) { mutableStateOf(note.text) }
    val focus = remember { FocusRequester() }
    val finish = {
        // An empty note about a page says nothing, so it isn't kept.
        if (note.quote == null && text.isBlank()) model.deleteNote(note) else model.saveNote(note.copy(text = text.trim()))
        onClose()
    }
    LaunchedEffect(note.id) { if (writes) focus.requestFocus() }

    ModalBottomSheet(onDismissRequest = finish, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBars()
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                note.quote ?: note.page?.let { stringResource(R.string.page_number, it) } ?: stringResource(R.string.page_note),
                Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            if (note.quote != null) {
                Row(Modifier.padding(horizontal = 18.dp)) {
                    for (color in NoteColor.entries) {
                        val name = stringResource(color.title)
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .selectable(note.color == color, role = Role.RadioButton) { model.saveNote(note.copy(color = color, text = text.trim())) }
                                .semantics { contentDescription = name }
                                .padding(6.dp)
                                .clip(CircleShape)
                                .background(Color(color.rgb)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (note.color == color) Icon(Icons.Filled.Check, null, tint = Color.Black.copy(alpha = 0.75f))
                        }
                    }
                }
                SwitchRow(stringResource(R.string.underline), note.underline) { model.saveNote(note.copy(underline = it, text = text.trim())) }
            }
            OutlinedTextField(
                text,
                onValueChange = { text = it },
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).focusRequester(focus),
                label = { Text(stringResource(R.string.your_note)) },
                minLines = 2,
                maxLines = 8,
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    model.deleteNote(note)
                    onClose()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                note.quote?.let { quote ->
                    TextButton(onClick = { actions.copy(quote) }) { Text(stringResource(R.string.copy)) }
                }
                Box(Modifier.weight(1f))
                Button(onClick = finish) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

@Composable
fun SheetMessage(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(32.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
