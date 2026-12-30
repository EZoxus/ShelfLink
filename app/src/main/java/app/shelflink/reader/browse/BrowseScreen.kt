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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.books.DownloadProblem
import app.shelflink.reader.books.DownloadState
import app.shelflink.reader.catalog.CatalogBook
import app.shelflink.reader.catalog.CatalogItem
import app.shelflink.reader.catalog.Download
import app.shelflink.reader.catalog.Folder
import app.shelflink.reader.catalog.PageState
import app.shelflink.reader.catalog.Urls
import app.shelflink.reader.ui.BookCover
import app.shelflink.reader.ui.Message
import app.shelflink.reader.ui.PlaceholderRow
import app.shelflink.reader.ui.ScreenBar

@Composable
fun BrowseScreen(
    model: BrowseViewModel,
    onClose: () -> Unit,
    onRead: (bookId: String) -> Unit,
    onOpenWebPage: (url: String, title: String) -> Unit,
    website: String?,
    /** Stops asking for a sign-in, and opens the library's website in place of its catalog. */
    onUseWebsite: () -> Unit,
) {
    val stops by model.stops.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val stop = stops.lastOrNull() ?: return
    // Keeps the place in each list for when the reader comes back to it.
    val screens = rememberSaveableStateHolder()

    BackHandler(enabled = stops.size > 1) { model.back() }

    Scaffold(
        topBar = {
            ScreenBar(stop.title, onBack = { if (!model.back()) onClose() }) {
                if (website != null) {
                    IconButton(onClick = { onOpenWebPage(website, stops.first().title) }) {
                        Icon(Icons.Filled.Language, stringResource(R.string.open_website))
                    }
                }
            }
        },
    ) { padding ->
        // Switches at once. Moving two lists past each other would only delay the one that was asked for.
        Box(Modifier.fillMaxSize().padding(padding)) {
            val shown = stop
            screens.SaveableStateProvider(shown.id) {
                when (val content = shown.content) {
                    is Content.Failed -> Message(
                        title = stringResource(content.title),
                        body = stringResource(content.message),
                        icon = Icons.Filled.CloudOff,
                    ) {
                        Button(onClick = { model.refresh(shown) }) { Text(stringResource(R.string.try_again)) }
                        if (website != null) {
                            TextButton(onClick = { onOpenWebPage(website, stops.first().title) }) {
                                Text(stringResource(R.string.open_website))
                            }
                        }
                    }
                    is Content.SignIn -> SignInForm(
                        content,
                        onSignIn = { name, password -> model.signIn(shown, name, password) },
                        onUseWebsite = onUseWebsite.takeIf { website != null },
                    )
                    is Content.Loading, is Content.Page -> {
                        val preview = (content as? Content.Loading)?.preview
                        if (preview != null) {
                            BookPage(Content.Book(preview, Details.LOADING), model, shown, onRead, onOpenWebPage)
                        } else {
                            // The same list before and after loading, so the books only have to be filled in.
                            PageList(
                                content = content as? Content.Page,
                                onSearch = if (search != null) model::searchFor else null,
                                onRefresh = { model.refresh(shown) },
                                onOpenFolder = model::open,
                                onOpenBook = model::open,
                                onLoadMore = { model.loadMore(shown) },
                            )
                        }
                    }
                    is Content.Book -> BookPage(content, model, shown, onRead, onOpenWebPage)
                }
            }
        }
    }
}

@Composable
private fun SignInForm(
    content: Content.SignIn,
    onSignIn: (String, String) -> Unit,
    onUseWebsite: (() -> Unit)?,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val submit = { if (name.isNotBlank()) onSignIn(name.trim(), password) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(
                if (content.wasRefused) R.string.sign_in_refused else R.string.sign_in_body,
                Urls.host(content.url),
            ),
            color = if (content.wasRefused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.user_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        Button(onClick = submit, enabled = name.isNotBlank()) { Text(stringResource(R.string.sign_in)) }
        if (onUseWebsite != null) {
            TextButton(onClick = onUseWebsite) { Text(stringResource(R.string.use_website)) }
        }
    }
}

/** Something to draw in the list: a section's title, or one of its items. */
private sealed interface Row {
    data class Title(val text: String) : Row
    data class Item(val item: CatalogItem, val section: String?) : Row
}

/** A page of a library, or grey shapes while [content] is still null. */
@Composable
private fun PageList(
    content: Content.Page?,
    onSearch: ((String) -> Unit)?,
    onRefresh: () -> Unit,
    onOpenFolder: (Folder) -> Unit,
    onOpenBook: (CatalogBook) -> Unit,
    onLoadMore: () -> Unit,
) {
    val page = content?.page
    val rows = remember(page?.sections) {
        page?.sections.orEmpty().flatMap { section ->
            listOfNotNull(section.title?.let(Row::Title)) + section.items.map { Row.Item(it, section.title) }
        }
    }
    if (rows.isNotEmpty()) SideEffect { android.util.Log.i("ShelfLinkTime", "rows composed") }
    val list = rememberLazyListState()
    // Ask for the next part early enough that the end of the list is rarely seen.
    val nearEnd by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, page?.next, content?.state) {
        if (page?.next == null || content?.more != More.IDLE) return@LaunchedEffect
        // Until the new rows have been laid out, the list doesn't know where its end is.
        withFrameNanos { }
        if (nearEnd) onLoadMore()
    }
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(content?.state) { if (content?.state != PageState.REFRESHING) pulled = false }

    Column(Modifier.fillMaxSize()) {
        if (content?.state == PageState.OFFLINE) {
            Text(
                stringResource(R.string.saved_copy),
                Modifier.fillMaxWidth().padding(16.dp, 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = {
                pulled = true
                onRefresh()
            },
        ) {
            LazyColumn(
                Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    if (rows.isNotEmpty()) android.util.Log.i("ShelfLinkTime", "rows drawn")
                },
                list,
                contentPadding = PaddingValues(bottom = 24.dp),
                userScrollEnabled = content != null,
            ) {
                if (onSearch != null) {
                    item(contentType = "search") { SearchField(stringResource(R.string.search_library), onSearch = onSearch) }
                }
                if (content == null) items(9, contentType = { "placeholder" }) { PlaceholderRow(it) }
                if (content != null && rows.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.nothing_here),
                            Modifier.fillMaxWidth().padding(32.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                itemsIndexed(
                    rows,
                    contentType = { _, row -> if (row is Row.Title) 0 else if ((row as Row.Item).item is Folder) 1 else 2 },
                ) { _, row ->
                    when (row) {
                        is Row.Title -> Text(
                            row.text,
                            Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        is Row.Item -> CatalogRow(
                            item = row.item,
                            title = if (row.item.title == row.section) stringResource(R.string.see_all) else row.item.title,
                            onOpenFolder = onOpenFolder,
                            onOpenBook = onOpenBook,
                        )
                    }
                }
                if (page?.next != null) {
                    item(contentType = "more") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            if (content?.more == More.FAILED) {
                                TextButton(onClick = onLoadMore) { Text(stringResource(R.string.load_more_failed)) }
                            } else {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchField(label: String, initial: String = "", onSearch: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf(initial) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = words,
        onValueChange = { words = it },
        modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
        placeholder = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            focus.clearFocus()
            onSearch(words)
        }),
    )
}

@Composable
fun CatalogRow(
    item: CatalogItem,
    title: String = item.title,
    onOpenFolder: (Folder) -> Unit,
    onOpenBook: (CatalogBook) -> Unit,
) {
    when (item) {
        is CatalogBook -> CoverRow(title, item.authors.joinToString(), item.thumbnail) { onOpenBook(item) }
        is Folder ->
            if (item.thumbnail != null) {
                CoverRow(title, item.subtitle.orEmpty(), item.thumbnail) { onOpenFolder(item) }
            } else {
                FolderRow(title, item.subtitle) { onOpenFolder(item) }
            }
    }
}

@Composable
private fun FolderRow(title: String, subtitle: String?, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp, 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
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
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CoverRow(title: String, author: String, cover: String?, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(cover, title, author, Modifier.width(52.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (author.isNotEmpty()) {
                Text(
                    author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BookPage(
    content: Content.Book,
    model: BrowseViewModel,
    stop: Stop,
    onRead: (String) -> Unit,
    onOpenWebPage: (String, String) -> Unit,
) {
    val book = content.book
    val downloads by model.downloads.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            BookCover(book.cover, book.title, book.authors.joinToString(), Modifier.width(120.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge)
                if (book.authors.isNotEmpty()) {
                    Text(book.authors.joinToString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        val started = book.downloads.firstNotNullOfOrNull { download ->
            downloads.find { it.id == download.url }?.let { download to it.state }
        }
        when (val state = started?.second) {
            is DownloadState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.downloading), Modifier.weight(1f))
                    TextButton(onClick = { model.cancelDownload(started.first) }) { Text(stringResource(R.string.cancel)) }
                }
                DownloadProgress(state.progress)
            }
            is DownloadState.Done -> {
                Text(stringResource(R.string.on_your_shelf))
                Button(onClick = { onRead(state.bookId) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.read_now))
                }
            }
            is DownloadState.Failed, null -> {
                if (state is DownloadState.Failed) {
                    Text(stringResource(state.problem.message), color = MaterialTheme.colorScheme.error)
                }
                if (book.downloads.isNotEmpty()) DownloadButtons(book.downloads) { model.download(book, it) }
                when {
                    content.details == Details.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    book.downloads.isNotEmpty() -> Unit
                    content.details == Details.FAILED -> {
                        Text(stringResource(R.string.page_unreachable))
                        Button(onClick = { model.retryDetails(stop) }) { Text(stringResource(R.string.try_again)) }
                    }
                    else -> Text(
                        stringResource(if (book.webPage != null) R.string.no_download_but_page else R.string.no_download)
                    )
                }
            }
        }

        book.webPage?.let { url ->
            val open = { onOpenWebPage(url, book.title) }
            // When there is nothing to download, the website's own reader is the way to read it.
            if (book.downloads.isEmpty() && content.details == Details.COMPLETE) {
                Button(onClick = open, Modifier.fillMaxWidth()) { Text(stringResource(R.string.read_on_website)) }
            } else {
                OutlinedButton(onClick = open, Modifier.fillMaxWidth()) { Text(stringResource(R.string.open_web_page)) }
            }
        }
        book.summary?.let { Text(it) }
    }
}

@Composable
fun DownloadProgress(progress: Float?) {
    if (progress == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DownloadButtons(downloads: List<Download>, onDownload: (Download) -> Unit) {
    Column {
        downloads.forEachIndexed { index, download ->
            val name = stringResource(R.string.download_format, download.format.name)
            // One label for a single file; with several, say what makes each one different.
            val label = if (downloads.size > 1 && download.label != null) "$name · ${download.label}" else name
            if (index == 0) {
                Button(onClick = { onDownload(download) }, Modifier.fillMaxWidth()) { Text(label) }
            } else {
                TextButton(onClick = { onDownload(download) }, Modifier.fillMaxWidth()) { Text(label) }
            }
        }
    }
}

val DownloadProblem.message: Int
    get() = when (this) {
        DownloadProblem.LOCKED -> R.string.error_locked
        DownloadProblem.NOT_A_BOOK -> R.string.download_not_a_book
        DownloadProblem.REFUSED -> R.string.download_refused
        DownloadProblem.UNREADABLE -> R.string.error_unreadable
        DownloadProblem.STORAGE -> R.string.error_storage
        DownloadProblem.NETWORK -> R.string.download_failed
    }
