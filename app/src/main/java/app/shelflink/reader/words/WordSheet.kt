package app.shelflink.reader.words

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shelflink.reader.R
import app.shelflink.reader.ui.SheetBars
import java.util.Locale

/** What was found about the words that someone selected. */
data class LookUp(
    val text: String,
    val meaning: Meaning,
    val translation: Translation = Translation.None,
    /** The languages to offer, with the likely one first. */
    val languages: List<String> = emptyList(),
)

sealed interface Meaning {
    /** For more than a few words, which no dictionary has. */
    data object NotAWord : Meaning
    data object Loading : Meaning
    data object Missing : Meaning
    data object Offline : Meaning
    data class Found(val entry: WordEntry) : Meaning
}

sealed interface Translation {
    data object None : Translation
    data object Loading : Translation
    data object Failed : Translation
    data object LimitReached : Translation
    data class Done(val text: String, val language: String) : Translation
}

@Composable
fun WordSheet(
    state: LookUp,
    onTranslate: (language: String) -> Unit,
    onOpenPage: (url: String) -> Unit,
    onOpenInApp: () -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose) {
        SheetBars()
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val margin = Modifier.padding(horizontal = 24.dp)
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            val entry = (state.meaning as? Meaning.Found)?.entry
            Text(
                entry?.word ?: state.text,
                margin,
                style = if (state.meaning == Meaning.NotAWord) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineSmall,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            when (state.meaning) {
                Meaning.NotAWord -> Unit
                Meaning.Loading -> LinearProgressIndicator(margin.fillMaxWidth())
                Meaning.Missing -> Text(stringResource(R.string.word_missing), margin, color = quiet)
                Meaning.Offline -> Text(stringResource(R.string.word_offline), margin, color = quiet)
                is Meaning.Found -> {
                    SelectionContainer(margin) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (kind in state.meaning.entry.kinds) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(kind.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    kind.meanings.forEachIndexed { index, meaning ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("${index + 1}", color = quiet)
                                            Text(meaning)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Its licence asks for the name and a link.
                    TextButton(onClick = { onOpenPage(state.meaning.entry.page) }, Modifier.padding(horizontal = 12.dp)) {
                        Text(stringResource(R.string.more_in_wiktionary))
                    }
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.translate_to), margin, style = MaterialTheme.typography.labelLarge)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (language in state.languages) {
                    AssistChip(onClick = { onTranslate(language) }, label = { Text(languageName(language)) })
                }
            }
            when (val translation = state.translation) {
                Translation.None -> Text(stringResource(R.string.translation_note), margin, style = MaterialTheme.typography.bodySmall, color = quiet)
                Translation.Loading -> LinearProgressIndicator(margin.fillMaxWidth())
                Translation.Failed -> Text(stringResource(R.string.translation_failed), margin, color = MaterialTheme.colorScheme.error)
                Translation.LimitReached -> Text(stringResource(R.string.translation_limit), margin, color = MaterialTheme.colorScheme.error)
                is Translation.Done -> {
                    SelectionContainer(margin) { Text(translation.text, style = MaterialTheme.typography.bodyLarge) }
                    Text(stringResource(R.string.translation_source), margin, style = MaterialTheme.typography.bodySmall, color = quiet)
                }
            }
            TextButton(onClick = onOpenInApp, Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.open_in_app)) }
        }
    }
}

/** The name of a language in that language, so that everyone finds their own. */
fun languageName(code: String): String {
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}
