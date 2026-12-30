package app.shelflink.reader.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.data.AppSettings
import app.shelflink.reader.ui.ShelfLinkTheme
import app.shelflink.reader.web.WebActivity
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

class SettingsActivity : AppCompatActivity() {

    private val model: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
                it?.let(model::saveBackup)
            }
            val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                it?.let(model::restoreBackup)
            }
            val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
                it?.let(model::startAutoBackup)
            }
            ShelfLinkTheme {
                SettingsScreen(
                    model = model,
                    onBack = ::finish,
                    onSaveBackup = { save.launch("ShelfLink-${LocalDate.now()}.zip") },
                    onRestoreBackup = { restore.launch(arrayOf("application/zip", "application/octet-stream")) },
                    onChooseFolder = { folder.launch(null) },
                    onOpenSourceCode = { startActivity(WebActivity.intent(this, SOURCE_CODE, "ShelfLink")) },
                )
            }
        }
    }

    companion object {
        private const val SOURCE_CODE = "https://github.com/EZoxus/ShelfLink"

        fun intent(context: Context) = Intent(context, SettingsActivity::class.java)
    }
}

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val _working = MutableStateFlow(false)

    val settings = app.settings.settings
    val working = _working.asStateFlow()

    fun update(change: (AppSettings) -> AppSettings) = app.settings.update(change)

    fun saveBackup(uri: Uri) = work {
        val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        app.backup.save(output)
        words.getString(R.string.backup_saved)
    }

    fun restoreBackup(uri: Uri) = work {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
        val added = input.use { app.backup.restore(it) }
        words.resources.getQuantityString(R.plurals.backup_restored, added, added)
    }

    /** Uses the folder from now on, and saves a first backup in it to see that it works. */
    fun startAutoBackup(folder: Uri) {
        app.autoBackup.use(folder)
        backUpNow()
    }

    fun backUpNow() = work {
        words.getString(if (app.autoBackup.save()) R.string.backup_saved else R.string.auto_backup_failed)
    }

    fun stopAutoBackup() = app.autoBackup.stop()

    /** The app itself keeps the phone's language on older versions of Android. Its screens don't. */
    private val words get() = ContextCompat.getContextForLanguage(app)

    /** Removes what the app can load again: pages, covers, and the cookies of websites. */
    fun clearLibraryData() = work {
        app.catalogs.forgetPages()
        SingletonImageLoader.get(app).run {
            memoryCache?.clear()
            withContext(Dispatchers.IO) { diskCache?.clear() }
        }
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        words.getString(R.string.library_data_cleared)
    }

    /** Runs in the app's scope, so that leaving the screen can't cut a backup in half. */
    private fun work(job: suspend () -> String) {
        if (_working.value) return
        _working.value = true
        app.scope.launch {
            val message = try {
                job()
            } catch (e: IOException) {
                words.getString(R.string.backup_failed)
            } finally {
                _working.value = false
            }
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }
}
