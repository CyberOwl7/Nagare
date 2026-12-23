package io.github.cyberowl7.nagare.core.data.backup

import android.util.Log
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * A small JSON file, written whole, with automatic copies ([backups]): when it's damaged or lost, it's put back from
 * the newest copy that can be read. [recovered] is told when that copy was made, or null when there was none.
 */
class BackedUpJsonFile<T>(
    private val backups: FileBackups,
    private val serializer: KSerializer<T>,
    private val recovered: (copyMadeAt: Long?) -> Unit,
) {
    private val file = backups.file
    private val json = Json { ignoreUnknownKeys = true }

    /** What the file holds, or null when nothing was ever written (or none of it can be read any more). */
    @Synchronized
    fun read(): T? {
        decode(file)?.let { value ->
            // Written before there were copies.
            if (backups.copies().isEmpty()) runCatching { backups.keep() }
            return value
        }
        for (copy in backups.copies()) {
            val value = decode(copy) ?: continue
            val madeAt = copy.lastModified()
            runCatching { file.writeWhole(copy.readBytes()) }
            recovered(madeAt)
            return value
        }
        if (file.exists()) {
            // Out of the way, so this is said once.
            runCatching { file.moveOver(java.io.File("${file.path}.damaged")) }
            recovered(null)
        }
        return null
    }

    /** When it can't be written (a full disk), what's there stays. */
    @Synchronized
    fun write(value: T) {
        runCatching {
            file.writeWhole(json.encodeToString(serializer, value).toByteArray())
            backups.keep()
        }.onFailure { Log.w("NagareBackup", "Couldn't write ${file.name}", it) }
    }

    private fun decode(from: java.io.File): T? = runCatching { json.decodeFromString(serializer, from.readText()) }.getOrNull()
}
