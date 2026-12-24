package io.github.cyberowl7.nagare.core.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * What a backup holds; the archive's first entry, [BackupArchive.MANIFEST].
 *
 * Compatibility rules, so every later version restores every earlier backup:
 * - New fields get defaults (old backups lack them); unknown fields are ignored (a newer backup's extras).
 * - [format] goes up only when the archive's layout changes in a way an older reader would get wrong, and the reader
 *   keeps handling every earlier format.
 * - The database is Room's own file at [databaseVersion]: the app migrates it on open like after an update, so the
 *   Room migrations must never be removed (DatabaseMigrationTest checks every exported schema still migrates).
 */
@Serializable
data class BackupManifest(
    val format: Int = BackupArchive.FORMAT,
    val app: String = BackupArchive.APP,
    val appVersion: String = "",
    /** Epoch ms. */
    val createdAt: Long = 0,
    /** Room's schema version of the database in the archive. */
    val databaseVersion: Int,
    /** Each file's SHA-256 (hex), by its name in the archive. */
    val files: Map<String, String> = emptyMap(),
)

/** A backup that can't be restored, with the reason in words for the user. */
class BackupException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Writes and reads Nagare's backup archives: a zip of a manifest and the files it lists, each checksummed. */
object BackupArchive {
    const val FORMAT = 1
    const val APP = "nagare"
    const val MANIFEST = "manifest.json"
    private const val MAX_MANIFEST_BYTES = 1 shl 20

    /** Most a backup may unpack to; a damaged or hostile zip could otherwise fill the storage. */
    const val MAX_UNPACKED_BYTES = 512L shl 20

    /** Plain file names only: an entry can never land outside the folder it's read into. */
    private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun isValidName(name: String) = name != MANIFEST && NAME.matches(name)

    /** Writes [files] (name in the archive → file) to [out] after a manifest that lists them with their checksums. */
    fun write(out: OutputStream, manifest: BackupManifest, files: Map<String, File>, maxBytes: Long = MAX_UNPACKED_BYTES) {
        files.keys.forEach { require(isValidName(it)) { "Bad backup entry name: $it" } }
        // A backup [read] would refuse is no backup: say so now, not when it's needed.
        if (files.values.sumOf { it.length() } > maxBytes) {
            throw BackupException("Your data is too large to back up (over ${maxBytes shr 20} MB)")
        }
        val listed = manifest.copy(format = FORMAT, app = APP, files = files.mapValues { (_, f) -> sha256(f) })
        ZipOutputStream(BufferedOutputStream(out)).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(json.encodeToString(BackupManifest.serializer(), listed).toByteArray())
            zip.closeEntry()
            for ((name, file) in files) {
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Unpacks the archive in [input] into [dir] (emptied first) and checks it whole: a manifest from Nagare, a format
     * and database this version can read ([maxDatabaseVersion]), and every listed file present with its checksum.
     * Files the manifest doesn't list are dropped. Throws [BackupException] otherwise, also when the files come to
     * more than [maxBytes].
     */
    fun read(input: InputStream, dir: File, maxDatabaseVersion: Int, maxBytes: Long = MAX_UNPACKED_BYTES): BackupManifest {
        dir.deleteRecursively()
        if (!dir.mkdirs()) throw IOException("Couldn't create $dir")
        var manifest: BackupManifest? = null
        var unpacked = 0L
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when {
                        entry.isDirectory -> Unit
                        entry.name == MANIFEST -> manifest = parse(zip.readLimited(MAX_MANIFEST_BYTES))
                        isValidName(entry.name) -> File(dir, entry.name).outputStream().use { unpacked += zip.copyLimited(it, maxBytes - unpacked) }
                        else -> Unit // not something this format writes: ignored
                    }
                }
            }
        } catch (e: BackupException) {
            dir.deleteRecursively()
            throw e
        } catch (e: IOException) {
            dir.deleteRecursively()
            throw BackupException("This file isn't a Nagare backup, or it's damaged (${e.message})")
        }
        val m = manifest ?: throw BackupException("This file isn't a Nagare backup")
        if (m.app != APP) throw BackupException("This file isn't a Nagare backup")
        if (m.format > FORMAT || m.databaseVersion > maxDatabaseVersion) {
            throw BackupException("This backup was made by a newer Nagare (${m.appVersion.ifBlank { "unknown version" }}): update Nagare to restore it")
        }
        for ((name, sum) in m.files) {
            val f = File(dir, name)
            if (!isValidName(name) || !f.isFile || sha256(f) != sum) throw BackupException("This backup is damaged ($name doesn't match)")
        }
        dir.listFiles()?.filter { it.name !in m.files }?.forEach { it.delete() }
        return m
    }

    private fun parse(bytes: ByteArray): BackupManifest = try {
        json.decodeFromString(BackupManifest.serializer(), bytes.decodeToString())
    } catch (e: Exception) {
        throw BackupException("This backup's manifest can't be read")
    }

    /** Copies the rest of this stream to [out] and returns how many bytes that was; throws past [max]. */
    private fun InputStream.copyLimited(out: OutputStream, max: Long): Long {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) return total
            total += n
            if (total > max) throw BackupException("This backup is too large to restore")
            out.write(buf, 0, n)
        }
    }

    private fun InputStream.readLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw BackupException("This backup's manifest is too large")
        }
        return out.toByteArray()
    }

    fun sha256(file: File): String = file.inputStream().use(::sha256)

    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
