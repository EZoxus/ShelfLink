package app.shelflink.reader.ui

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import app.shelflink.reader.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

fun Activity.shareText(text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

/** Shares a copy of [file] called [name], because the app's own names mean nothing to people. */
suspend fun Activity.shareFile(file: File, name: String, mediaType: String) {
    val copy = try {
        withContext(Dispatchers.IO) {
            val folder = File(cacheDir, "shared").apply {
                deleteRecursively()
                mkdirs()
            }
            file.copyTo(File(folder, name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().takeLast(100)))
        }
    } catch (e: IOException) {
        Toast.makeText(this, R.string.error_storage, Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(this, "$packageName.files", copy)
    val send = Intent(Intent.ACTION_SEND)
        .setType(mediaType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null))
}
