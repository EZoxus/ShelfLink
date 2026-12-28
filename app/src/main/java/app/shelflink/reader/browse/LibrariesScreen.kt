package app.shelflink.reader.browse

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.catalog.Library

@Composable
fun LibrariesScreen(model: LibrariesViewModel, onOpen: (Library) -> Unit, bottomBar: @Composable () -> Unit) {
    val libraries by model.libraries.collectAsStateWithLifecycle()
    val adding by model.adding.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Library?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.libraries)) }) },
        bottomBar = bottomBar,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = model::startAdding) {
                Text(stringResource(R.string.add_library))
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            items(libraries.orEmpty(), key = { it.url }) { library ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onOpen(library) },
                            onLongClick = { removing = library },
                            onLongClickLabel = stringResource(R.string.remove_library_action),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(library.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        library.url.substringAfter("://").substringBefore('/').removePrefix("www."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    adding?.let { AddLibraryDialog(it, onAdd = model::add, onClose = model::stopAdding) }

    removing?.let { library ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_title, library.title)) },
            text = { Text(stringResource(R.string.remove_library_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    model.remove(library)
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun AddLibraryDialog(state: AddLibraryState, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    val canAdd = address.isNotBlank() && !state.searching

    AlertDialog(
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
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { if (canAdd) onAdd(address) }),
                )
                if (state.searching) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.finding_catalog))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(address) }, enabled = canAdd) {
                Text(stringResource(R.string.add))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
        },
    )
}
