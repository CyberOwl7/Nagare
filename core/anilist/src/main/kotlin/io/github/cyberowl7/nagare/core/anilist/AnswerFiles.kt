package io.github.cyberowl7.nagare.core.anilist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okio.ByteString.Companion.encodeUtf8
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * AniList's answers on disk, so Discover and show pages open with what they showed last time instead of waiting for
 * the network. Only a cache: a file that can't be read or written counts as not there. One gzipped file per key, up
 * to [maxBytes] together, the oldest answers going first. Its calls read and write files, so not on the main thread.
 */
class AnswerFiles(private val dir: File, private val maxBytes: Long = 16L shl 20) {
    /** The answer kept for [key] and when it was given, or null. */
    internal fun read(key: String): Pair<Long, JsonObject>? {
        val file = fileOf(key)
        if (!file.exists()) return null
        return runCatching {
            // The file is closed even when it isn't gzip (GZIPInputStream's constructor throws): Windows can't delete an open one.
            val text = file.inputStream().use { GZIPInputStream(it).readBytes().decodeToString() }
            val root = Json.parseToJsonElement(text).jsonObject
            root.getValue("at").jsonPrimitive.long to root.getValue("data").jsonObject
        }.onFailure { file.delete() }.getOrNull()
    }

    @Synchronized
    internal fun write(key: String, at: Long, data: JsonObject) {
        runCatching {
            dir.mkdirs()
            // Written aside and renamed, so a read never sees half a file.
            val part = File(dir, "writing.tmp")
            GZIPOutputStream(part.outputStream()).use { out ->
                out.write(buildJsonObject { put("at", at); put("data", data) }.toString().encodeToByteArray())
            }
            val file = fileOf(key)
            if (!part.renameTo(file)) {
                file.delete()
                part.renameTo(file)
            }
            trim()
        }
    }

    private fun trim() {
        val files = dir.listFiles().orEmpty()
        var size = files.sumOf { it.length() }
        if (size <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            size -= f.length()
            f.delete()
            if (size <= maxBytes) return
        }
    }

    private fun fileOf(key: String) = File(dir, key.encodeUtf8().sha256().hex().take(32) + ".json.gz")
}
