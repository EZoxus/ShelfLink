package app.shelflink.reader.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Settings that are ready as soon as the app starts, and are saved whenever they change. */
class SettingsStore<T>(
    private val preferences: SharedPreferences,
    private val serializer: KSerializer<T>,
    /** Used when nothing has been saved yet. */
    default: (SharedPreferences) -> T,
) {
    private val _settings = MutableStateFlow(
        preferences.getString(KEY, null)?.let { decodeSettings(serializer, it) } ?: default(preferences)
    )

    val settings: StateFlow<T> = _settings.asStateFlow()

    fun update(change: (T) -> T) {
        val updated = change(_settings.value)
        if (updated == _settings.value) return
        _settings.value = updated
        preferences.edit { putString(KEY, json.encodeToString(serializer, updated)) }
    }

    private companion object {
        const val KEY = "settings"
    }
}

// Values from a newer version of the app are skipped, and only those go back to their defaults.
private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

fun <T> decodeSettings(serializer: KSerializer<T>, text: String): T? = try {
    json.decodeFromString(serializer, text)
} catch (e: SerializationException) {
    null
} catch (e: IllegalArgumentException) {
    null
}

fun appSettingsStore(context: Context) = SettingsStore(
    context.getSharedPreferences("app", Context.MODE_PRIVATE),
    AppSettings.serializer(),
) { AppSettings() }

fun readingSettingsStore(context: Context) = SettingsStore(
    context.getSharedPreferences("reading", Context.MODE_PRIVATE),
    ReadingSettings.serializer(),
) { old ->
    // Versions before 0.3 only had these two settings.
    ReadingSettings.fromFirstVersions(old.getString("theme", null), old.getInt("textSize", 100))
}
