package app.shelflink.reader.words

import androidx.appcompat.app.AppCompatDelegate
import app.shelflink.reader.data.AppSettings
import app.shelflink.reader.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/** The language that the app is shown in: the one chosen in its settings, or else the phone's. */
fun appLanguage(): String = (AppCompatDelegate.getApplicationLocales()[0] ?: Locale.getDefault()).language

/** Looks up the words that someone selects in a book. */
class LookUpModel(
    private val scope: CoroutineScope,
    private val dictionary: Dictionary,
    private val translator: Translator,
    private val settings: SettingsStore<AppSettings>,
) {
    private val _state = MutableStateFlow<LookUp?>(null)
    private var job: Job? = null
    private var from: String? = null

    /** Null while nothing is looked up. */
    val state: StateFlow<LookUp?> = _state.asStateFlow()

    fun start(words: String, bookLanguage: String?) {
        val text = words.trim().replace(Regex("\\s+"), " ").take(Translator.MAX_LENGTH)
        from = bookLanguage?.substringBefore('-')?.lowercase()?.takeIf { it.length == 2 }
        val language = appLanguage()
        val likely = listOfNotNull(settings.settings.value.translateTo, language, "en", "tr") + LANGUAGES
        val isWord = text.count { it == ' ' } < 3 && text.length < 60
        job?.cancel()
        _state.value = LookUp(text, if (isWord) Meaning.Loading else Meaning.NotAWord, languages = likely.distinct().filter { it != from })
        if (!isWord) return
        job = scope.launch {
            val meaning = try {
                dictionary.find(text, from, language)?.let(Meaning::Found) ?: Meaning.Missing
            } catch (e: IOException) {
                Meaning.Offline
            }
            _state.update { it?.copy(meaning = meaning) }
        }
    }

    fun translate(to: String) {
        val text = _state.value?.text ?: return
        settings.update { it.copy(translateTo = to) }
        _state.update { it?.copy(translation = Translation.Loading) }
        scope.launch {
            val result = try {
                Translation.Done(translator.translate(text, from, to), to)
            } catch (e: TranslationLimitException) {
                Translation.LimitReached
            } catch (e: IOException) {
                Translation.Failed
            }
            // Someone may have gone on to other words.
            _state.update { if (it?.text == text) it.copy(translation = result) else it }
        }
    }

    fun close() {
        job?.cancel()
        _state.value = null
    }

    private companion object {
        val LANGUAGES = listOf("de", "fr", "es", "it", "pt", "nl", "ru", "ar", "az")
    }
}
