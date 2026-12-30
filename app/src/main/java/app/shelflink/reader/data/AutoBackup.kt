package app.shelflink.reader.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.time.LocalDate

/** Where and how often to save a backup without being asked, and how that went. */
@Serializable
data class AutoBackupSettings(
    /** The folder that the user chose. Null means that there are no automatic backups. */
    val folder: String? = null,
    val everyDays: Int = 7,
    val lastSavedAt: Long? = null,
    /** The files that were saved, the newest one first. Only these are ever deleted. */
    val files: List<String> = emptyList(),
    /** A file that was being written. If the app was closed during that, it's of no use. */
    val unfinished: String? = null,
    /** What was in the last backup, to skip the next one if nothing has changed. */
    val contents: Int? = null,
    val failed: Boolean = false,
) {
    fun isDue(now: Long): Boolean =
        folder != null && (lastSavedAt == null || now - lastSavedAt >= everyDays * DAY - HOUR || now < lastSavedAt)

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DAY = 24 * HOUR
    }
}

/** Saves the shelf in a folder that the user chose, from time to time. */
class AutoBackup(
    private val resolver: ContentResolver,
    private val backup: Backup,
    private val books: BookStore,
    private val settings: SettingsStore<AppSettings>,
) {
    private val mutex = Mutex()

    private fun update(change: (AutoBackupSettings) -> AutoBackupSettings) = settings.update { it.copy(backup = change(it.backup)) }

    /** Starts to use [folder], which comes from Android's own folder picker. */
    fun use(folder: Uri) {
        stop()
        resolver.takePersistableUriPermission(folder, ACCESS)
        update { AutoBackupSettings(folder = folder.toString(), everyDays = it.everyDays) }
    }

    /** Files that were saved stay where they are. */
    fun stop() {
        settings.settings.value.backup.folder?.let {
            try {
                resolver.releasePersistableUriPermission(Uri.parse(it), ACCESS)
            } catch (e: SecurityException) {
                // Android had already taken it back, for example because the folder is gone.
            }
        }
        update { AutoBackupSettings(everyDays = it.everyDays) }
    }

    suspend fun saveIfDue(now: Long = System.currentTimeMillis()) {
        val current = settings.settings.value.backup
        // An empty shelf never replaces a full one.
        if (!current.isDue(now) || books.load().isEmpty()) return
        if (current.contents == backup.contents() && !current.failed) {
            update { it.copy(lastSavedAt = now) }
            return
        }
        save(now)
    }

    /** Returns whether it worked. The result is also kept in the settings. */
    suspend fun save(now: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        val folder = settings.settings.value.backup.folder?.let(Uri::parse) ?: return@withLock false
        withContext(Dispatchers.IO) {
            settings.settings.value.backup.unfinished?.let(::delete)
            var file: Uri? = null
            try {
                val contents = backup.contents()
                val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                val created = DocumentsContract.createDocument(resolver, parent, "application/zip", "ShelfLink-${LocalDate.now()}.zip")
                    ?: throw IOException("Can't make a file in this folder")
                file = created
                update { it.copy(unfinished = created.toString()) }
                backup.save(resolver.openOutputStream(created) ?: throw IOException("Can't write in this folder"))
                val files = listOf(created.toString()) + settings.settings.value.backup.files
                update { it.copy(lastSavedAt = now, contents = contents, failed = false, unfinished = null, files = files.take(KEPT)) }
                // Older ones only go once the new one is complete.
                files.drop(KEPT).forEach(::delete)
                true
            } catch (e: Exception) {
                // Folders can be on a memory card or in another app, which report problems in many ways.
                withContext(NonCancellable) { file?.let { delete(it.toString()) } }
                if (e is CancellationException) throw e
                update { it.copy(failed = true, unfinished = null) }
                false
            }
        }
    }

    private fun delete(file: String) {
        try {
            DocumentsContract.deleteDocument(resolver, Uri.parse(file))
        } catch (e: Exception) {
            // Someone has already moved or deleted it.
        }
    }

    private companion object {
        const val KEPT = 2
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
