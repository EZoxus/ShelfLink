package app.shelflink.reader.settings

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.Accent
import app.shelflink.reader.data.AppMode
import app.shelflink.reader.data.AutoBackupSettings
import app.shelflink.reader.shelf.BackgroundChoices
import app.shelflink.reader.ui.ActionRow
import app.shelflink.reader.ui.ChoiceRow
import app.shelflink.reader.ui.ConfirmDialog
import app.shelflink.reader.ui.GoalDialog
import app.shelflink.reader.ui.ScreenBar
import app.shelflink.reader.ui.SectionTitle
import app.shelflink.reader.ui.ink
import app.shelflink.reader.words.appLanguage
import app.shelflink.reader.words.languageName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private enum class Dialog { GOAL, CLEAR, LICENCES, AUTO_BACKUP }

@Composable
fun SettingsScreen(
    model: SettingsViewModel,
    onBack: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onChooseFolder: () -> Unit,
    onOpenSourceCode: () -> Unit,
) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val working by model.working.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }

    Scaffold(topBar = { ScreenBar(stringResource(R.string.settings), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            SectionTitle(stringResource(R.string.app_theme))
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in AppMode.entries) {
                    FilterChip(
                        selected = settings.mode == mode,
                        onClick = { model.update { it.copy(mode = mode) } },
                        label = { Text(stringResource(mode.label)) },
                    )
                }
            }
            SectionTitle(stringResource(R.string.accent_colour))
            FlowRow(
                Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (accent in Accent.entries) {
                    // Colours from the wallpaper need Android 12.
                    if (accent == Accent.PHONE && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) continue
                    AccentChoice(accent, settings.accent == accent) { model.update { it.copy(accent = accent) } }
                }
            }
            SectionTitle(stringResource(R.string.language))
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chosen = AppCompatDelegate.getApplicationLocales()[0]?.language
                for (language in listOf(null) + LANGUAGES) {
                    FilterChip(
                        selected = chosen == language,
                        // Opens the app's screens again, in that language.
                        onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.orEmpty())) },
                        label = { Text(if (language == null) stringResource(R.string.mode_system) else languageName(language)) },
                    )
                }
            }
            SectionTitle(stringResource(R.string.shelf_background))
            BackgroundChoices(settings.shelf.background) { chosen -> model.update { it.copy(shelf = it.shelf.copy(background = chosen)) } }
            SectionTitle(stringResource(R.string.your_reading))
            ActionRow(
                Icons.Filled.Flag,
                stringResource(R.string.daily_goal),
                if (settings.dailyGoal == 0) stringResource(R.string.no_goal) else stringResource(R.string.minutes, settings.dailyGoal),
            ) { dialog = Dialog.GOAL }
            SectionTitle(stringResource(R.string.your_data))
            ActionRow(Icons.Filled.Autorenew, stringResource(R.string.auto_backup), autoBackupDetail(settings.backup)) {
                if (settings.backup.folder == null) onChooseFolder() else dialog = Dialog.AUTO_BACKUP
            }
            ActionRow(Icons.Filled.Backup, stringResource(R.string.save_backup), stringResource(R.string.save_backup_detail), onSaveBackup)
            ActionRow(Icons.Filled.Restore, stringResource(R.string.restore_backup), stringResource(R.string.restore_backup_detail), onRestoreBackup)
            ActionRow(Icons.Filled.CleaningServices, stringResource(R.string.clear_library_data), stringResource(R.string.clear_library_data_detail)) {
                dialog = Dialog.CLEAR
            }
            SectionTitle(stringResource(R.string.about))
            ActionRow(Icons.Filled.Code, stringResource(R.string.source_code), stringResource(R.string.about_detail, version.orEmpty()), onOpenSourceCode)
            ActionRow(Icons.Filled.Description, stringResource(R.string.licences)) { dialog = Dialog.LICENCES }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        Dialog.GOAL -> GoalDialog(settings.dailyGoal, { minutes -> model.update { it.copy(dailyGoal = minutes) } }, close)
        Dialog.CLEAR -> ConfirmDialog(
            title = stringResource(R.string.clear_library_data),
            body = stringResource(R.string.clear_library_data_body),
            action = stringResource(R.string.clear),
            onConfirm = model::clearLibraryData,
            onDismiss = close,
        )
        Dialog.AUTO_BACKUP -> AutoBackupDialog(settings.backup, model, onChooseFolder, close)
        Dialog.LICENCES -> {
            val text = remember { context.assets.open("notices.txt").bufferedReader().use { it.readText() } }
            AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(R.string.licences)) },
                text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
                confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.done)) } },
            )
        }
        null -> Unit
    }
}

/** The languages that the app has been translated to. */
private val LANGUAGES = listOf("en", "tr")

@Composable
private fun autoBackupDetail(backup: AutoBackupSettings): String = when {
    backup.folder == null -> stringResource(R.string.auto_backup_off)
    backup.failed -> stringResource(R.string.auto_backup_failed)
    backup.lastSavedAt == null -> stringResource(R.string.auto_backup_waiting)
    else -> {
        val date = Instant.ofEpochMilli(backup.lastSavedAt).atZone(ZoneId.systemDefault())
        val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.forLanguageTag(appLanguage()))
        stringResource(R.string.auto_backup_last, format.format(date))
    }
}

@Composable
private fun AutoBackupDialog(backup: AutoBackupSettings, model: SettingsViewModel, onChooseFolder: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auto_backup)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(autoBackupDetail(backup), Modifier.padding(bottom = 8.dp))
                Text(stringResource(R.string.auto_backup_about), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
                for ((days, name) in listOf(1 to R.string.every_day, 7 to R.string.every_week, 30 to R.string.every_month)) {
                    ChoiceRow(stringResource(name), selected = backup.everyDays == days) {
                        model.update { it.copy(backup = it.backup.copy(everyDays = days)) }
                    }
                }
                fun then(action: () -> Unit) = { onDismiss(); action() }
                ActionRow(null, stringResource(R.string.back_up_now), onClick = then(model::backUpNow))
                ActionRow(null, stringResource(R.string.other_folder), onClick = then(onChooseFolder))
                ActionRow(null, stringResource(R.string.turn_off), onClick = then(model::stopAutoBackup))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

private val AppMode.label
    get() = when (this) {
        AppMode.SYSTEM -> R.string.mode_system
        AppMode.LIGHT -> R.string.mode_light
        AppMode.DARK -> R.string.mode_dark
        AppMode.BLACK -> R.string.mode_black
    }

private val Accent.label
    get() = when (this) {
        Accent.FOREST -> R.string.accent_forest
        Accent.OCEAN -> R.string.accent_ocean
        Accent.PLUM -> R.string.accent_plum
        Accent.EMBER -> R.string.accent_ember
        Accent.GRAPHITE -> R.string.accent_graphite
        Accent.PHONE -> R.string.accent_phone
    }

@Composable
private fun AccentChoice(accent: Accent, selected: Boolean, onSelect: () -> Unit) {
    val name = stringResource(accent.label)
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent
        Box(
            Modifier.size(42.dp).border(2.dp, ring, CircleShape).padding(4.dp).background(accent.ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val icon = if (selected) Icons.Filled.Check else if (accent == Accent.PHONE) Icons.Filled.Smartphone else null
            if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = Color.White)
        }
    }
}
