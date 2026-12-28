package app.shelflink.reader.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.catalog.CatalogBook
import app.shelflink.reader.catalog.Download
import app.shelflink.reader.catalog.Folder

@Composable
fun BrowseScreen(
    model: BrowseViewModel,
    onClose: () -> Unit,
    onRead: (bookId: String) -> Unit,
    onOpenWebPage: (String) -> Unit,
) {
    val stops by model.stops.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val stop = stops.lastOrNull() ?: return
    // Keeps the place in each list for when the reader comes back to it.
    val screens = rememberSaveableStateHolder()

    BackHandler(enabled = stops.size > 1) { model.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stop.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (!model.back()) onClose() }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            screens.SaveableStateProvider(stop.id) {
                when (val content = stop.content) {
                    Content.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    is Content.Failed -> Failed(content)
                    is Content.Page -> Page(
                        content = content,
                        onSearch = if (search != null) model::searchFor else null,
                        onOpenFolder = model::open,
                        onOpenBook = model::open,
                        onLoadMore = { model.loadMore(stop) },
                    )
                    is Content.Book -> Book(
                        content = content,
                        onDownload = { model.download(stop, it) },
                        onRetryDetails = { model.retryDetails(stop) },
                        onRead = onRead,
                        onOpenWebPage = onOpenWebPage,
                    )
                }
            }
        }
    }
}

@Composable
private fun Failed(content: Content.Failed) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(content.message), textAlign = TextAlign.Center)
        Button(onClick = content.retry) { Text(stringResource(R.string.try_again)) }
    }
}

@Composable
private fun Page(
    content: Content.Page,
    onSearch: ((String) -> Unit)?,
    onOpenFolder: (Folder) -> Unit,
    onOpenBook: (CatalogBook) -> Unit,
    onLoadMore: () -> Unit,
) {
    val page = content.page
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (onSearch != null) item { SearchField(onSearch) }
        if (page.sections.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.nothing_here),
                    Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        for (section in page.sections) {
            if (section.title != null) {
                item {
                    Text(
                        section.title,
                        Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            items(section.items) { item ->
                when (item) {
                    is Folder -> FolderRow(
                        title = if (item.title == section.title) stringResource(R.string.see_all) else item.title,
                        subtitle = item.subtitle,
                        onOpen = { onOpenFolder(item) },
                    )
                    is CatalogBook -> BookRow(item) { onOpenBook(item) }
                }
            }
        }
        if (page.next != null) {
            item(key = page.next) { MoreRow(content.more, onLoadMore) }
        }
    }
}

@Composable
private fun SearchField(onSearch: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = words,
        onValueChange = { words = it },
        modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
        label = { Text(stringResource(R.string.search_library)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            focus.clearFocus()
            onSearch(words)
        }),
    )
}

@Composable
private fun FolderRow(title: String, subtitle: String?, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp, 14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BookRow(book: CatalogBook, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CatalogCover(book.cover, Modifier.width(52.dp))
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (book.authors.isNotEmpty()) {
                Text(
                    book.authors.joinToString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Loads the next part of the list when it comes into view. */
@Composable
private fun MoreRow(more: More, onLoadMore: () -> Unit) {
    if (more == More.IDLE) LaunchedEffect(Unit) { onLoadMore() }
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        if (more == More.FAILED) {
            TextButton(onClick = onLoadMore) { Text(stringResource(R.string.load_more_failed)) }
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun Book(
    content: Content.Book,
    onDownload: (Download) -> Unit,
    onRetryDetails: () -> Unit,
    onRead: (String) -> Unit,
    onOpenWebPage: (String) -> Unit,
) {
    val book = content.book
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CatalogCover(book.cover, Modifier.width(112.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge)
                if (book.authors.isNotEmpty()) {
                    Text(book.authors.joinToString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        when (val download = content.download) {
            is DownloadState.Running -> {
                Text(stringResource(R.string.downloading))
                if (download.progress == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator({ download.progress }, Modifier.fillMaxWidth())
                }
            }
            is DownloadState.Done -> {
                Text(stringResource(R.string.on_your_shelf))
                Button(onClick = { onRead(download.bookId) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.read_now))
                }
            }
            is DownloadState.Failed, DownloadState.Idle -> {
                if (download is DownloadState.Failed) {
                    Text(stringResource(download.message), color = MaterialTheme.colorScheme.error)
                }
                when (content.details) {
                    Details.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    Details.COMPLETE -> Downloads(book, onDownload)
                    Details.FAILED -> {
                        Text(stringResource(R.string.page_unreachable))
                        Button(onClick = onRetryDetails) { Text(stringResource(R.string.try_again)) }
                    }
                }
            }
        }

        book.webPage?.let { url ->
            OutlinedButton(onClick = { onOpenWebPage(url) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.open_web_page))
            }
        }
        book.summary?.let { Text(it) }
    }
}

@Composable
private fun Downloads(book: CatalogBook, onDownload: (Download) -> Unit) {
    if (book.downloads.isEmpty()) {
        Text(
            stringResource(
                if (book.webPage != null) R.string.no_download_but_page else R.string.no_download
            )
        )
        return
    }
    Column {
        book.downloads.forEachIndexed { index, download ->
            val name = stringResource(R.string.download_format, download.format.name)
            // One label for a single file; with several, say what makes each one different.
            val label = if (book.downloads.size > 1 && download.label != null) {
                "$name · ${download.label}"
            } else {
                name
            }
            if (index == 0) {
                Button(onClick = { onDownload(download) }, Modifier.fillMaxWidth()) { Text(label) }
            } else {
                TextButton(onClick = { onDownload(download) }, Modifier.fillMaxWidth()) { Text(label) }
            }
        }
    }
}
