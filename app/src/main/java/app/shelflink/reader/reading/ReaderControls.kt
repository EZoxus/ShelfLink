package app.shelflink.reader.reading

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.BookFormat
import app.shelflink.reader.data.Bookmark
import app.shelflink.reader.data.ReadingSettings
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import kotlin.math.roundToInt

private enum class Sheet { CONTENTS, BOOKMARKS, TEXT }

/** Everything drawn on top of the page. Touches outside the bars go through to the page. */
@Composable
fun ReaderControls(
    model: ReaderViewModel,
    visible: Boolean,
    onBack: () -> Unit,
    onOpenLink: (Link) -> Unit,
    onOpenLocator: (Locator) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            ReaderState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is ReaderState.Failed -> Problem(stringResource(current.message), onBack)
            is ReaderState.Ready -> {
                var sheet by remember { mutableStateOf<Sheet?>(null) }
                if (visible) {
                    TopBar(current.book.title, onBack, Modifier.align(Alignment.TopCenter))
                    BottomBar(
                        model = model,
                        // A PDF's pages are fixed, so its text can't be resized or recoloured.
                        hasTextSettings = current.book.format == BookFormat.EPUB,
                        onOpenSheet = { sheet = it },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                val close = { sheet = null }
                when (sheet) {
                    Sheet.CONTENTS -> ModalBottomSheet(onDismissRequest = close) {
                        Contents(current.publication.tableOfContents) {
                            close()
                            onOpenLink(it)
                        }
                    }
                    Sheet.BOOKMARKS -> ModalBottomSheet(onDismissRequest = close) {
                        Bookmarks(model) {
                            close()
                            onOpenLocator(it)
                        }
                    }
                    Sheet.TEXT -> ModalBottomSheet(onDismissRequest = close) { TextSettings(model) }
                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun Problem(message: String, onBack: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(message, textAlign = TextAlign.Center)
            Button(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, modifier: Modifier) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun BottomBar(
    model: ReaderViewModel,
    hasTextSettings: Boolean,
    onOpenSheet: (Sheet) -> Unit,
    modifier: Modifier,
) {
    val location by model.location.collectAsStateWithLifecycle()

    Surface(modifier.fillMaxWidth()) {
        Column(
            Modifier.navigationBarsPadding().padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            location?.locations?.totalProgression?.let {
                Text(
                    stringResource(R.string.progress_percent, (it * 100).roundToInt()),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { onOpenSheet(Sheet.CONTENTS) }) {
                    Text(stringResource(R.string.contents))
                }
                TextButton(onClick = { onOpenSheet(Sheet.BOOKMARKS) }) {
                    Text(stringResource(R.string.bookmarks))
                }
                if (hasTextSettings) {
                    TextButton(onClick = { onOpenSheet(Sheet.TEXT) }) {
                        Text(stringResource(R.string.text_settings))
                    }
                }
            }
        }
    }
}

private data class Chapter(val link: Link, val depth: Int)

private fun List<Link>.flatten(depth: Int = 0): List<Chapter> =
    flatMap { listOf(Chapter(it, depth)) + it.children.flatten(depth + 1) }

@Composable
private fun Contents(links: List<Link>, onOpen: (Link) -> Unit) {
    val chapters = remember(links) { links.flatten() }

    if (chapters.isEmpty()) {
        SheetMessage(stringResource(R.string.no_contents))
        return
    }
    LazyColumn {
        items(chapters) { (link, depth) ->
            Text(
                link.title ?: link.href.toString(),
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(link) }
                    .padding(start = (24 + 16 * depth).dp, top = 14.dp, end = 24.dp, bottom = 14.dp),
            )
        }
    }
}

@Composable
private fun Bookmarks(model: ReaderViewModel, onOpen: (Locator) -> Unit) {
    val bookmarks by model.bookmarks.collectAsStateWithLifecycle()

    Button(onClick = model::addBookmark, Modifier.padding(horizontal = 24.dp)) {
        Text(stringResource(R.string.add_bookmark))
    }
    if (bookmarks.isEmpty()) {
        SheetMessage(stringResource(R.string.no_bookmarks))
        return
    }
    LazyColumn(Modifier.padding(top = 8.dp)) {
        items(bookmarks.sortedBy { it.progress ?: 0.0 }) { bookmark ->
            BookmarkRow(
                bookmark = bookmark,
                onOpen = { bookmark.locator.toLocator()?.let(onOpen) },
                onDelete = { model.deleteBookmark(bookmark) },
            )
        }
    }
}

@Composable
private fun BookmarkRow(bookmark: Bookmark, onOpen: () -> Unit, onDelete: () -> Unit) {
    val place = bookmark.progress?.let {
        stringResource(R.string.bookmark_at, (it * 100).roundToInt())
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(
                bookmark.chapter ?: place.orEmpty(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bookmark.chapter != null && place != null) {
                Text(
                    place,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.delete_bookmark)) }
    }
}

@Composable
private fun TextSettings(model: ReaderViewModel) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val smaller = stringResource(R.string.smaller_text)
    val larger = stringResource(R.string.larger_text)

    fun resize(change: Int) {
        val size = (settings.textSize + change).coerceIn(ReadingSettings.TEXT_SIZES)
        model.updateSettings(settings.copy(textSize = size))
    }

    Column(
        Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.text_size), style = MaterialTheme.typography.titleSmall)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { resize(-ReadingSettings.TEXT_SIZE_STEP) },
                modifier = Modifier.weight(1f).semantics { contentDescription = smaller },
            ) { Text("A", style = MaterialTheme.typography.bodySmall) }
            Text("${settings.textSize}%")
            OutlinedButton(
                onClick = { resize(ReadingSettings.TEXT_SIZE_STEP) },
                modifier = Modifier.weight(1f).semantics { contentDescription = larger },
            ) { Text("A", style = MaterialTheme.typography.titleLarge) }
        }
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (theme in Theme.entries) {
                FilterChip(
                    selected = settings.theme == theme,
                    onClick = { model.updateSettings(settings.copy(theme = theme)) },
                    label = { Text(stringResource(theme.label)) },
                )
            }
        }
    }
}

private val Theme.label: Int
    get() = when (this) {
        Theme.LIGHT -> R.string.theme_light
        Theme.DARK -> R.string.theme_dark
        Theme.SEPIA -> R.string.theme_sepia
    }

@Composable
private fun SheetMessage(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(24.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
