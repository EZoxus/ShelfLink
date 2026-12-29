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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.catalog.Library
import app.shelflink.reader.catalog.LibraryKind
import app.shelflink.reader.catalog.LibraryStore
import app.shelflink.reader.catalog.Urls
import app.shelflink.reader.ui.TextDialog
import app.shelflink.reader.ui.TypingDialog
import kotlinx.coroutines.launch

@Composable
fun LibrariesScreen(
    model: LibrariesViewModel,
    /** The words are set when results of a search should open. */
    onOpen: (library: Library, words: String?) -> Unit,
    onOpenWebsite: (url: String, title: String) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val libraries by model.libraries.collectAsStateWithLifecycle()
    val adding by model.adding.collectAsStateWithLifecycle()
    val opened by model.opened.collectAsStateWithLifecycle()
    val results by model.results.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<Library?>(null) }
    var showMore by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(Unit) { model.prepare() }
    LaunchedEffect(opened) {
        opened?.let {
            model.openedShown()
            onOpen(it, null)
        }
    }
    BackHandler(enabled = results != null) { model.search("") }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.libraries)) }) },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (results == null) {
                ExtendedFloatingActionButton(onClick = model::startAdding) { Text(stringResource(R.string.add_library)) }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "search") {
                // A new field once the search is closed, so that the old words are gone.
                key(results == null) {
                    SearchField(stringResource(R.string.search_all), results?.words.orEmpty(), model::search)
                }
            }
            val found = results
            if (found != null) {
                searchResults(found, onOpen, model)
                return@LazyColumn
            }
            val shown = libraries.orEmpty()
            itemsIndexed(shown, key = { _, library -> library.url }) { index, library ->
                LibraryRow(
                    library = library,
                    isFirst = index == 0,
                    isLast = index == shown.lastIndex,
                    model = model,
                    onOpen = { onOpen(library, null) },
                    onOpenWebsite = library.website?.let { { onOpenWebsite(it, library.title) } },
                    onRename = { renaming = library },
                    onRemove = {
                        model.remove(library)
                        scope.launch {
                            val answer = snackbar.showSnackbar(
                                context.getString(R.string.library_removed, library.title),
                                actionLabel = context.getString(R.string.undo),
                            )
                            if (answer == SnackbarResult.ActionPerformed) model.restore(library, index)
                        }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            val more = LibraryStore.SUGGESTIONS.filter { suggestion -> shown.none { it.url == suggestion.url } }
            if (libraries != null && more.isNotEmpty()) {
                item(key = "more") {
                    Row(
                        Modifier.fillMaxWidth().clickable { showMore = !showMore }.padding(20.dp, 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.more_libraries),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            if (showMore) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (showMore) items(more, key = { "more " + it.url }) { library ->
                    LibraryLine(library, onClick = { model.addSuggestion(library) }, Modifier.animateItem()) {
                        IconButton(onClick = { model.addSuggestion(library) }) {
                            Icon(Icons.Filled.Add, stringResource(R.string.add_named, library.title))
                        }
                    }
                }
            }
        }
    }

    adding?.let { AddLibraryDialog(it, onAdd = model::add, onClose = model::stopAdding) }
    renaming?.let { library ->
        TextDialog(
            title = stringResource(R.string.rename_library),
            label = stringResource(R.string.name),
            initial = library.title,
            action = stringResource(R.string.save),
            onDone = { model.rename(library, it) },
            onDismiss = { renaming = null },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.searchResults(
    found: AllResults,
    onOpen: (Library, String?) -> Unit,
    model: LibrariesViewModel,
) {
    // Libraries with results first; the empty ones only say so once everything is in.
    for (result in found.libraries) {
        val items = result.items
        if (items != null && items.isEmpty() && !result.failed) continue
        item(key = "title " + result.library.url) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(result.library.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (!items.isNullOrEmpty()) {
                    TextButton(onClick = { onOpen(result.library, found.words) }) { Text(stringResource(R.string.see_all)) }
                }
            }
            when {
                items == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp, 12.dp))
                result.failed -> Text(
                    stringResource(R.string.library_did_not_answer),
                    Modifier.padding(16.dp, 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(items.orEmpty().take(5)) { item ->
            CatalogRow(
                item,
                onOpenFolder = { onOpen(Library(it.title, it.url), null) },
                onOpenBook = { onOpen(result.library, found.words) },
            )
        }
    }
    if (found.libraries.all { it.items != null } && found.libraries.all { it.items!!.isEmpty() && !it.failed }) {
        item(key = "nothing") { Text(stringResource(R.string.nothing_here), Modifier.padding(24.dp)) }
    }
}

@Composable
private fun LibraryRow(
    library: Library,
    isFirst: Boolean,
    isLast: Boolean,
    model: LibrariesViewModel,
    onOpen: () -> Unit,
    onOpenWebsite: (() -> Unit)?,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier,
) {
    var menu by remember { mutableStateOf(false) }

    @Composable
    fun Choice(text: Int, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(text)) },
        onClick = {
            menu = false
            onClick()
        },
    )

    LibraryLine(library, onOpen, modifier) {
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.options_for, library.title))
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                if (onOpenWebsite != null) Choice(R.string.open_website, onOpenWebsite)
                Choice(R.string.rename, onRename)
                if (!isFirst) Choice(R.string.move_up) { model.move(library, -1) }
                if (!isLast) Choice(R.string.move_down) { model.move(library, 1) }
                if (menu && model.isSignedIn(library)) Choice(R.string.sign_out) { model.signOut(library) }
                Choice(R.string.remove, onRemove)
            }
        }
    }
}

@Composable
private fun LibraryLine(library: Library, onClick: () -> Unit, modifier: Modifier, action: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (library.kind == LibraryKind.WEBSITE) Icons.Filled.Language else Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(library.title, style = MaterialTheme.typography.titleMedium)
            Text(
                Urls.host(library.url),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        action()
    }
}

@Composable
private fun AddLibraryDialog(state: AddLibraryState, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    val canAdd = address.isNotBlank() && !state.searching

    AlertDialog(
        properties = TypingDialog,
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.add_library)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.add_library_body))
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.library_address)) },
                    placeholder = { Text("gutenberg.org") },
                    singleLine = true,
                    isError = state.problem != null,
                    supportingText = state.problem?.let { problem ->
                        @Composable { Text(stringResource(problem)) }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (canAdd) onAdd(address) }),
                )
                if (state.searching) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.finding_catalog))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(address) }, enabled = canAdd) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
