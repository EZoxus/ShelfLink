package app.shelflink.reader.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    private val saved = SavedValues()

    private fun readingStore() = SettingsStore(saved, ReadingSettings.serializer()) {
        ReadingSettings.fromFirstVersions(it.getString("theme", null), it.getInt("textSize", 100))
    }

    @Test
    fun `settings are still there after a restart`() {
        val changed = ReadingSettings(
            theme = PageTheme.SAGE,
            followPhone = true,
            darkTheme = PageTheme.BLACK,
            brightness = 0.3f,
            font = ReadingFont.DYSLEXIC,
            textSize = 140,
            lineSpacing = 160,
            alignment = PageAlignment.JUSTIFY,
            scroll = true,
            volumeKeys = true,
            pdf = PdfSettings(PdfLayout.PAGES, fitWidth = false, useTheme = false),
            speech = SpeechSettings(speed = 1.4f, voice = "en-gb-x"),
        )
        readingStore().update { changed }
        assertEquals(changed, readingStore().settings.value)
    }

    @Test
    fun `app settings are still there after a restart`() {
        fun store() = SettingsStore(saved, AppSettings.serializer()) { AppSettings() }
        val changed = AppSettings(
            AppMode.BLACK, Accent.PLUM, ShelfSettings(ShelfLayout.LIST, ShelfSort.AUTHOR, reversed = true, showContinue = false), dailyGoal = 45,
        )
        store().update { changed }
        assertEquals(changed, store().settings.value)
    }

    @Test
    fun `the theme and text size from the first versions are kept`() {
        saved.values["theme"] = "SEPIA"
        saved.values["textSize"] = 130
        assertEquals(ReadingSettings(theme = PageTheme.SEPIA, textSize = 130), readingStore().settings.value)
    }

    @Test
    fun `a value from a newer version only resets itself`() {
        val settings = decodeSettings(
            ReadingSettings.serializer(),
            """{"theme":"NEON","textSize":150,"somethingNew":[1],"font":"LORA"}""",
        )
        assertEquals(ReadingSettings(textSize = 150, font = ReadingFont.LORA), settings)
    }

    @Test
    fun `damaged settings go back to the defaults`() {
        saved.values["settings"] = "{ damaged"
        assertEquals(ReadingSettings(), readingStore().settings.value)
    }

    @Test
    fun `the dark theme is only used when the phone is dark and it's asked for`() {
        val settings = ReadingSettings(theme = PageTheme.PAPER, darkTheme = PageTheme.DUSK)
        assertEquals(PageTheme.PAPER, settings.themeFor(phoneIsDark = true))
        assertEquals(PageTheme.DUSK, settings.copy(followPhone = true).themeFor(phoneIsDark = true))
        assertEquals(PageTheme.PAPER, settings.copy(followPhone = true).themeFor(phoneIsDark = false))
    }

    @Test
    fun `resetting the text keeps everything that isn't about text`() {
        val settings = ReadingSettings(theme = PageTheme.DARK, volumeKeys = true, font = ReadingFont.LORA, textSize = 200, wordSpacing = 20)
        assertTrue(settings.replacesPublisherStyles)
        val reset = settings.withoutTextChanges()
        assertFalse(reset.replacesPublisherStyles)
        assertEquals(ReadingSettings(theme = PageTheme.DARK, volumeKeys = true), reset)
    }
}

/** Android's saved values, kept in memory. */
private class SavedValues : SharedPreferences, SharedPreferences.Editor {
    val values = mutableMapOf<String, Any?>()

    override fun getString(key: String, default: String?) = values[key] as String? ?: default
    override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
    override fun edit() = this
    override fun putString(key: String, value: String?) = apply { values[key] = value }
    override fun apply() = Unit
    override fun commit() = true
    override fun contains(key: String) = key in values
    override fun getAll() = values
    override fun getStringSet(key: String, default: Set<String>?) = error("Not used")
    override fun getLong(key: String, default: Long) = error("Not used")
    override fun getFloat(key: String, default: Float) = error("Not used")
    override fun getBoolean(key: String, default: Boolean) = error("Not used")
    override fun putStringSet(key: String, value: Set<String>?) = error("Not used")
    override fun putInt(key: String, value: Int) = error("Not used")
    override fun putLong(key: String, value: Long) = error("Not used")
    override fun putFloat(key: String, value: Float) = error("Not used")
    override fun putBoolean(key: String, value: Boolean) = error("Not used")
    override fun remove(key: String) = error("Not used")
    override fun clear() = error("Not used")
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
}
