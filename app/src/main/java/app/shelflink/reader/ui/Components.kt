package app.shelflink.reader.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.shelflink.reader.R

@Composable
fun ScreenBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        },
        actions = actions,
    )
}

/**
 * Grey shapes where a list of books is about to appear.
 *
 * They're drawn with the same parts as the real rows. Whatever the phone has to prepare for those is
 * then done while the list is still on its way, and not after it has come.
 */
@Composable
fun ListPlaceholder(modifier: Modifier = Modifier, withCovers: Boolean = true) {
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        repeat(9) { PlaceholderRow(it, withCovers) }
    }
}

@Composable
fun PlaceholderRow(index: Int, withCover: Boolean = true) {
    val shape = MaterialTheme.colorScheme.surfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(16.dp, 8.dp).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (withCover) BookCover(null, "", null, Modifier.width(52.dp), cloth = shape)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val length = 0.55f + (index * 37 % 40) / 100f
            Box(Modifier.fillMaxWidth(length).height(16.dp).background(shape, RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(length * 0.6f).height(12.dp).background(shape, RoundedCornerShape(4.dp)))
        }
    }
}

/** What to show in place of a list that has nothing in it, or that couldn't be loaded. */
@Composable
fun Message(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    icon: ImageVector? = null,
    buttons: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(4.dp))
        buttons()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** One row that does something when it's tapped. */
@Composable
fun ActionRow(icon: ImageVector?, text: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(20.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        RowText(text, detail, Modifier.weight(1f))
    }
}

@Composable
fun SwitchRow(text: String, checked: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(20.dp, 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(text, detail, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun ChoiceRow(text: String, selected: Boolean, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(20.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(text, detail, Modifier.weight(1f))
        if (selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun RowText(text: String, detail: String?, modifier: Modifier) {
    Column(modifier) {
        Text(text)
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * For dialogs with a text field. They move up when the keyboard opens, so a tap on a button can land
 * outside. That shouldn't throw away what was typed.
 */
val TypingDialog = DialogProperties(dismissOnClickOutside = false)

/** Asks for one piece of text, such as a new name. */
@Composable
fun TextDialog(
    title: String,
    label: String,
    initial: String,
    action: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
    singleLine: Boolean = true,
    allowEmpty: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        properties = TypingDialog,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(label) },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 4,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onDone(text.trim())
                },
                enabled = allowEmpty || text.isNotBlank(),
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun GoalDialog(goal: Int, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.daily_goal)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (minutes in listOf(0, 10, 15, 20, 30, 45, 60, 90, 120)) {
                    ChoiceRow(
                        if (minutes == 0) stringResource(R.string.no_goal) else stringResource(R.string.minutes, minutes),
                        selected = goal == minutes,
                    ) {
                        onDismiss()
                        onChoose(minutes)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A sheet has a window of its own, so it needs to be told whether the clock above it should be light or dark. */
@Composable
fun SheetBars() {
    val view = LocalView.current
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    SideEffect {
        val window = generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
        if (window != null) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = isLight
                isAppearanceLightNavigationBars = isLight
            }
        }
    }
}

/**
 * Makes the phone's clock and signs dark on a light screen, whatever the phone's own theme is.
 *
 * [behind] is the colour of the app around this screen. When that changes, this has to be done again.
 */
@Composable
fun WindowBars(isLight: Boolean, behind: Color? = null) {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, isLight, behind) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = isLight
        bars.isAppearanceLightNavigationBars = isLight
        onDispose {
            bars.isAppearanceLightStatusBars = before
            bars.isAppearanceLightNavigationBars = before
        }
    }
}
