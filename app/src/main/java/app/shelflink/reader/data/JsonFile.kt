package app.shelflink.reader.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** A value kept in a small JSON file. */
class JsonFile<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val default: () -> T,
) {
    // Unknown fields and values can come from a newer version of the app. Skipping them is better
    // than losing the whole file.
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun read(): T {
        if (!file.exists()) return default()
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: SerializationException) {
            // Keep the damaged file, so that the next save doesn't destroy it.
            val copy = File(file.parentFile, "${file.nameWithoutExtension}.damaged.json")
            file.copyTo(copy, overwrite = true)
            default()
        }
    }

    /** Writes to a temporary file first, so a crash can't leave a half-written one. */
    fun write(value: T) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.encodeToString(serializer, value))
        if (!temp.renameTo(file)) throw IOException("Could not save ${file.name}")
    }
}
