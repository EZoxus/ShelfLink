package app.shelflink.reader.reading

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import kotlin.math.roundToInt

/** Finds words in the book. Results appear while the rest of the book is still being searched. */
@Composable
fun SearchScreen(
    model: ReaderViewModel,
    ready: ReaderState.Ready,
    chapters: List<Chapter>,
    onOpen: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val search by model.search.collectAsStateWithLifecycle()
    var words by rememberSaveable { mutableStateOf(search.words) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (search.words.isEmpty()) focus.requestFocus() }
    BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                TextField(
                    words,
                    onValueChange = { words = it },
                    Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text(stringResource(R.string.search_book)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        model.startSearch(words)
                    }),
                    trailingIcon = {
                        if (words.isNotEmpty()) {
                            IconButton(onClick = {
                                words = ""
                                model.stopSearch()
                                focus.requestFocus()
                            }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
            if (search.isRunning) LinearProgressIndicator({ search.progress }, Modifier.fillMaxWidth())
            when {
                search.words.isEmpty() -> Unit
                search.hits.isNotEmpty() -> Hits(search, ready, chapters, onOpen)
                search.isRunning -> Unit
                search.hasNoText -> SheetMessage(stringResource(R.string.no_text_in_pdf))
                else -> SheetMessage(stringResource(R.string.no_hits, search.words))
            }
        }
    }
}

@Composable
private fun Hits(search: SearchState, ready: ReaderState.Ready, chapters: List<Chapter>, onOpen: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = search.shown ?: 0)
    Text(
        pluralStringResource(R.plurals.hits, search.hits.size, search.hits.size),
        Modifier.padding(20.dp, 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyColumn(state = list) {
        itemsIndexed(search.hits) { index, hit ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(index) }.padding(20.dp, 10.dp)) {
                val bold = SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(
                    buildAnnotatedString {
                        append(hit.before.trimStart().replace('\n', ' '))
                        withStyle(bold) { append(hit.match) }
                        append(hit.after.trimEnd().replace('\n', ' '))
                    },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val place = if (hit.page != null) {
                    stringResource(R.string.page_number, hit.page + 1)
                } else {
                    stringResource(R.string.percent, ((hit.locator.locations.totalProgression ?: 0.0) * 100).roundToInt())
                }
                val chapter = remember(hit, ready) { chapters.indexAt(hit.locator)?.let { chapters[it].title } }
                Text(
                    if (chapter == null) place else "$chapter  ·  $place",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
