package app.shelflink.reader.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Theme

data class ReadingSettings(
    val theme: Theme = Theme.LIGHT,
    /** Text size as a percentage of the book's own size. */
    val textSize: Int = 100,
) {
    fun toEpubPreferences() = EpubPreferences(theme = theme, fontSize = textSize / 100.0)

    companion object {
        val TEXT_SIZES = 60..300
        const val TEXT_SIZE_STEP = 10
    }
}

/** One set of reading settings, shared by all books. */
class ReadingSettingsStore(context: Context) {

    private val preferences = context.getSharedPreferences("reading", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())

    val settings: StateFlow<ReadingSettings> = _settings.asStateFlow()

    fun update(settings: ReadingSettings) {
        _settings.value = settings
        preferences.edit {
            putString("theme", settings.theme.name)
            putInt("textSize", settings.textSize)
        }
    }

    private fun read(): ReadingSettings {
        val defaults = ReadingSettings()
        val theme = preferences.getString("theme", null)
        return ReadingSettings(
            theme = Theme.entries.find { it.name == theme } ?: defaults.theme,
            textSize = preferences.getInt("textSize", defaults.textSize)
                .coerceIn(ReadingSettings.TEXT_SIZES),
        )
    }
}
