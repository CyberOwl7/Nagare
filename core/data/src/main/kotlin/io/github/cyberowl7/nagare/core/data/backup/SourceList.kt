package io.github.cyberowl7.nagare.core.data.backup

import io.github.cyberowl7.nagare.core.model.Addon
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The stream sources as a small file, to take them to another install without the rest of a backup. Like
 * [BackupManifest], new fields get defaults and unknown ones are ignored, so every later version reads earlier files.
 */
@Serializable
data class SourceList(
    val app: String = "",
    val kind: String = "",
    val format: Int = FORMAT,
    val sources: List<Entry> = emptyList(),
) {
    /** What an addon said of itself is kept too, so one that's down during the import can still be added. */
    @Serializable
    data class Entry(
        val url: String,
        val name: String = "",
        val enabled: Boolean = true,
        val id: String = "",
        val version: String = "",
        val description: String? = null,
        val streamTypes: List<String> = emptyList(),
        val streamIdPrefixes: List<String> = emptyList(),
    ) {
        fun toAddon(): Addon {
            val transportUrl = Addon.normalizeTransportUrl(url)
            return Addon(
                transportUrl, id.ifBlank { transportUrl }, name.ifBlank { transportUrl }, version, description,
                logoUrl = null, streamTypes = streamTypes, streamIdPrefixes = streamIdPrefixes, enabled = enabled,
            )
        }
    }

    companion object {
        const val FORMAT = 1
        private const val APP = "nagare"
        private const val KIND = "sources"

        /** Far more than anyone's sources take; a wrong file isn't read into memory whole. */
        const val MAX_BYTES = 1 shl 20
        private const val MAX_SOURCES = 100
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

        fun write(addons: List<Addon>): String = json.encodeToString(
            serializer(),
            SourceList(
                APP, KIND,
                sources = addons.map {
                    Entry("${it.transportUrl}/manifest.json", it.name, it.enabled, it.id, it.version, it.description, it.streamTypes, it.streamIdPrefixes)
                },
            ),
        )

        /** Reads a file [write] made. Throws [BackupException], with the reason in words, for any other. */
        fun read(bytes: ByteArray): SourceList {
            // A zip: most likely the full backup, which goes back in another way.
            if (bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                throw BackupException("This looks like a full backup, not a source list. Restore it in Settings → Backup and history.")
            }
            if (bytes.size > MAX_BYTES) throw BackupException("This file is too large to be a source list")
            val list = runCatching { json.decodeFromString(serializer(), bytes.decodeToString()) }
                .getOrElse { throw BackupException("This isn't a source list saved by Nagare", it) }
            if (list.app != APP || list.kind != KIND) throw BackupException("This isn't a source list saved by Nagare")
            if (list.format > FORMAT) throw BackupException("This source list is from a newer Nagare. Update Nagare first.")
            if (list.sources.isEmpty()) throw BackupException("This source list is empty")
            if (list.sources.size > MAX_SOURCES) throw BackupException("This source list has too many sources")
            return list
        }
    }
}
