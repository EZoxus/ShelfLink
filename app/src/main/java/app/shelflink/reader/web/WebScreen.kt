package app.shelflink.reader.web

import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.books.DownloadItem
import app.shelflink.reader.books.DownloadProblem
import app.shelflink.reader.books.DownloadState
import app.shelflink.reader.browse.DownloadProgress
import app.shelflink.reader.browse.message
import app.shelflink.reader.catalog.Urls
import app.shelflink.reader.ui.Message
import kotlinx.coroutines.flow.StateFlow

interface WebActions {
    fun close()
    fun reload()
    fun goForward()
    fun goHome()
    fun setDesktopSite(on: Boolean)
    fun openOutside()
    fun share()
    fun addToLibraries()
    fun noticeShown()
    fun openReader()
    fun closeLocked()

    /** A null [name] means that the user doesn't want to sign in. */
    fun answerPassword(name: String?, password: String)
    fun read(bookId: String)
    fun dismissDownload(id: String)
    fun cancelDownload(id: String)

    /** Shows the page that a site sent in place of a book. */
    fun openDownload(id: String)
}

@Composable
fun WebScreen(
    webView: WebView,
    state: WebState,
    downloads: StateFlow<List<DownloadItem>>,
    started: Set<String>,
    locked: LockedBook?,
    passwordRequest: PasswordRequest?,
    notice: Int?,
    actions: WebActions,
) {
    val items by downloads.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(context.getString(notice))
            actions.noticeShown()
        }
    }

    Scaffold(
        topBar = { WebBar(state, actions) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            items.lastOrNull { it.id in started }?.let { DownloadBar(it, actions) }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Box(Modifier.fillMaxSize()) {
                AndroidView({ webView }, Modifier.fillMaxSize())
                if (state.problem != null) {
                    Surface(Modifier.fillMaxSize()) {
                        Message(
                            title = stringResource(R.string.offline_title),
                            body = stringResource(state.problem, Urls.host(state.url)),
                            icon = Icons.Filled.CloudOff,
                        ) {
                            Button(onClick = actions::reload) { Text(stringResource(R.string.try_again)) }
                        }
                    }
                }
                if (state.progress != null) {
                    LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
                }
            }
        }
    }

    locked?.let { LockedDialog(it, actions) }
    passwordRequest?.let { PasswordDialog(it, actions) }
}

@Composable
private fun WebBar(state: WebState, actions: WebActions) {
    var menu by remember { mutableStateOf(false) }

    @Composable
    fun Choice(text: Int, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(text)) },
        onClick = {
            menu = false
            onClick()
        },
    )

    TopAppBar(
        navigationIcon = {
            IconButton(onClick = actions::close) { Icon(Icons.Filled.Close, stringResource(R.string.close_website)) }
        },
        title = {
            Column {
                Text(state.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    Urls.host(state.url),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        actions = {
            IconButton(onClick = actions::reload) { Icon(Icons.Filled.Refresh, stringResource(R.string.reload)) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                if (state.canGoForward) Choice(R.string.go_forward, actions::goForward)
                Choice(R.string.go_home, actions::goHome)
                Choice(R.string.add_page_to_libraries, actions::addToLibraries)
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.desktop_site)) },
                    trailingIcon = { Checkbox(state.desktopSite, onCheckedChange = null) },
                    onClick = {
                        menu = false
                        actions.setDesktopSite(!state.desktopSite)
                    },
                )
                Choice(R.string.share_link, actions::share)
                Choice(R.string.open_outside, actions::openOutside)
            }
        },
    )
}

/** Says what is happening to the last book that was downloaded here. */
@Composable
private fun DownloadBar(item: DownloadItem, actions: WebActions) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when (val state = item.state) {
                            is DownloadState.Running -> stringResource(R.string.downloading)
                            is DownloadState.Done -> stringResource(if (state.wasOnShelf) R.string.already_on_shelf else R.string.on_your_shelf)
                            is DownloadState.Failed -> stringResource(state.problem.message)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.state is DownloadState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (val state = item.state) {
                    is DownloadState.Running ->
                        TextButton(onClick = { actions.cancelDownload(item.id) }) { Text(stringResource(R.string.cancel)) }
                    is DownloadState.Done ->
                        TextButton(onClick = { actions.read(state.bookId) }) { Text(stringResource(R.string.read)) }
                    is DownloadState.Failed ->
                        if (item.id.startsWith("http") && (state.problem == DownloadProblem.NOT_A_BOOK || state.problem == DownloadProblem.REFUSED)) {
                            TextButton(onClick = { actions.openDownload(item.id) }) { Text(stringResource(R.string.open_page)) }
                        }
                }
                if (item.state !is DownloadState.Running) {
                    IconButton(onClick = { actions.dismissDownload(item.id) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.dismiss))
                    }
                }
            }
            (item.state as? DownloadState.Running)?.let { DownloadProgress(it.progress) }
        }
    }
}

@Composable
private fun LockedDialog(locked: LockedBook, actions: WebActions) {
    val hasReader = locked == LockedBook.HAS_READER
    AlertDialog(
        onDismissRequest = actions::closeLocked,
        title = { Text(stringResource(R.string.locked_title)) },
        text = { Text(stringResource(if (hasReader) R.string.locked_has_reader else R.string.locked_no_reader)) },
        confirmButton = {
            if (hasReader) {
                TextButton(onClick = actions::openReader) { Text(stringResource(R.string.open_site_reader)) }
            } else {
                TextButton(onClick = actions::closeLocked) { Text(stringResource(R.string.ok)) }
            }
        },
        dismissButton = {
            if (hasReader) TextButton(onClick = actions::closeLocked) { Text(stringResource(R.string.not_now)) }
        },
    )
}

@Composable
private fun PasswordDialog(request: PasswordRequest, actions: WebActions) {
    var name by remember(request) { mutableStateOf("") }
    var password by remember(request) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { actions.answerPassword(null, "") },
        title = { Text(stringResource(R.string.sign_in)) },
        text = {
            Column {
                Text(stringResource(R.string.website_sign_in, request.host), Modifier.padding(bottom = 12.dp))
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.user_name)) }, singleLine = true)
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { actions.answerPassword(name, password) }) { Text(stringResource(R.string.sign_in)) }
        },
        dismissButton = {
            TextButton(onClick = { actions.answerPassword(null, "") }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
