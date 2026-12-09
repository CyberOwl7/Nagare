package io.github.cyberowl7.nagare.core.data.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun archive(manifest: BackupManifest = BackupManifest(databaseVersion = 3, appVersion = "1.0")): ByteArray {
        val db = tmp.newFile("nagare.db").apply { writeText("database") }
        val settings = tmp.newFile("settings.preferences_pb").apply { writeText("settings") }
        return ByteArrayOutputStream().also { BackupArchive.write(it, manifest, mapOf("nagare.db" to db, "settings.preferences_pb" to settings)) }.toByteArray()
    }

    /** A zip with [manifest] as its manifest and [entries] as files, written by hand. */
    private fun zip(manifest: String?, entries: Map<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            manifest?.let { z.putNextEntry(ZipEntry(BackupArchive.MANIFEST)); z.write(it.toByteArray()); z.closeEntry() }
            entries.forEach { (n, v) -> z.putNextEntry(ZipEntry(n)); z.write(v.toByteArray()); z.closeEntry() }
        }
    }.toByteArray()

    @Test
    fun `a backup reads back whole`() {
        val dir = tmp.newFolder("out")
        val m = BackupArchive.read(ByteArrayInputStream(archive()), dir, maxDatabaseVersion = 3)
        assertThat(m.databaseVersion).isEqualTo(3)
        assertThat(m.appVersion).isEqualTo("1.0")
        assertThat(m.files.keys).containsExactly("nagare.db", "settings.preferences_pb")
        assertThat(dir.resolve("nagare.db").readText()).isEqualTo("database")
        assertThat(dir.resolve("settings.preferences_pb").readText()).isEqualTo("settings")
    }

    @Test
    fun `an older database version reads, a newer one is refused`() {
        val old = archive(BackupManifest(databaseVersion = 1))
        assertThat(BackupArchive.read(ByteArrayInputStream(old), tmp.newFolder(), maxDatabaseVersion = 3).databaseVersion).isEqualTo(1)
        tmp.root.resolve("nagare.db").delete()
        tmp.root.resolve("settings.preferences_pb").delete()
        val newer = archive(BackupManifest(databaseVersion = 4, appVersion = "9.0"))
        val e = assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream(newer), tmp.newFolder(), maxDatabaseVersion = 3) }
        assertThat(e.message).contains("newer Nagare")
    }

    @Test
    fun `a newer format is refused, unknown manifest fields are not`() {
        val newer = zip("""{"format":2,"app":"nagare","databaseVersion":1}""", emptyMap())
        assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream(newer), tmp.newFolder(), 3) }
        // A field a later version adds (in the same format) is ignored.
        val extra = zip("""{"format":1,"app":"nagare","databaseVersion":1,"somethingNew":[1,2]}""", emptyMap())
        assertThat(BackupArchive.read(ByteArrayInputStream(extra), tmp.newFolder(), 3).databaseVersion).isEqualTo(1)
    }

    @Test
    fun `a damaged file is refused`() {
        val sum = "0".repeat(64)
        val bad = zip("""{"format":1,"app":"nagare","databaseVersion":1,"files":{"nagare.db":"$sum"}}""", mapOf("nagare.db" to "x"))
        val e = assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream(bad), tmp.newFolder(), 3) }
        assertThat(e.message).contains("damaged")
    }

    @Test
    fun `something else is not a backup`() {
        assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream(zip(null, mapOf("a.txt" to "a"))), tmp.newFolder(), 3) }
        assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream("not a zip".toByteArray()), tmp.newFolder(), 3) }
        assertThrows(BackupException::class.java) {
            BackupArchive.read(ByteArrayInputStream(zip("""{"format":1,"app":"other","databaseVersion":1}""", emptyMap())), tmp.newFolder(), 3)
        }
    }

    @Test
    fun `entries can't land outside the folder, and unlisted ones are dropped`() {
        val dir = tmp.newFolder("in")
        val evil = zip("""{"format":1,"app":"nagare","databaseVersion":1}""", mapOf("../escape.db" to "x", "extra.txt" to "y"))
        BackupArchive.read(ByteArrayInputStream(evil), dir, 3)
        assertThat(tmp.root.resolve("escape.db").exists()).isFalse()
        assertThat(dir.list()!!.toList()).isEmpty()
    }

    @Test
    fun `a backup that unpacks too large is refused and nothing is left`() {
        val dir = tmp.newFolder("big")
        val big = zip("""{"format":1,"app":"nagare","databaseVersion":1}""", mapOf("nagare.db" to "x".repeat(2_000)))
        val e = assertThrows(BackupException::class.java) { BackupArchive.read(ByteArrayInputStream(big), dir, 3, maxBytes = 1_000) }
        assertThat(e.message).contains("too large")
        assertThat(dir.exists()).isFalse()
    }

    @Test
    fun `data too large to restore isn't written`() {
        val db = tmp.newFile("big.db").apply { writeText("x".repeat(2_000)) }
        val e = assertThrows(BackupException::class.java) {
            BackupArchive.write(ByteArrayOutputStream(), BackupManifest(databaseVersion = 1, appVersion = "1.0"), mapOf("nagare.db" to db), maxBytes = 1_000)
        }
        assertThat(e.message).contains("too large")
    }
}
