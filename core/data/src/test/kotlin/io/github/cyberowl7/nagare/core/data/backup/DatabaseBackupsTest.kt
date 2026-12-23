package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.db.AddonEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseBackupsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = context.getDatabasePath(BackupManager.DB_NAME)
    private val dir = File(context.noBackupFilesDir, "auto-backup")
    private var backups = AutoBackups(context)
    private var db = open()

    private fun open(): NagareDatabase = Room.databaseBuilder(context, NagareDatabase::class.java, BackupManager.DB_NAME)
        .openHelperFactory(backups.database.openHelperFactory())
        .allowMainThreadQueries()
        .build()

    /** Closes Nagare, lets [meanwhile] happen to its files, and starts it again. */
    private fun restart(meanwhile: () -> Unit = {}) {
        db.close()
        meanwhile()
        AutoBackups.repairAtStart(context)
        backups = AutoBackups(context)
        db = open()
    }

    private fun addon(name: String) = AddonEntity("https://$name.example", "id", name, "1.0", null, null, "", "", true, 0)
    private suspend fun add(name: String) = db.addonDao().upsert(addon(name))
    private suspend fun addons() = db.addonDao().getAll().map { it.name }
    private fun copy() = backups.database.keep(db, minAgeMs = 0)
    private suspend fun recovered() = backups.log.pending.first()

    /** Overwrites [count] bytes from [from] with nonsense. */
    private fun damage(target: File, from: Long = 0, count: Int = 4096) = RandomAccessFile(target, "rw").use {
        it.seek(from)
        it.write(ByteArray(count) { i -> (i * 31 + 7).toByte() })
    }

    /** Copies a database with 200 addons, then opens it with its last page, part of those, damaged. */
    private suspend fun openWithDamagedAddons() {
        repeat(200) { add("addon-$it") }
        copy()
        db.close()
        damage(file, from = file.length() - 4096)
        db = open()
    }

    @After fun tearDown() = db.close()

    @Test
    fun `a damaged database goes back to the newest copy when it opens`() = runBlocking<Unit> {
        add("a")
        copy()
        val madeAt = backups.database.newestCopyAt()
        add("b") // after the copy
        restart { damage(file) }
        assertThat(addons()).containsExactly("a")
        assertThat(recovered()).containsExactly(Recovery("library, history and addons", madeAt))
        assertThat(File(dir, "damaged/${file.name}").isFile).isTrue() // not deleted

        // Repaired: it works, and the next start has nothing to do.
        add("c")
        backups.log.dismiss()
        restart()
        assertThat(addons()).containsExactly("a", "c")
        assertThat(recovered()).isEmpty()
    }

    @Test
    fun `with the newest copy damaged too, the older one is used`() = runBlocking<Unit> {
        add("a")
        copy()
        add("b")
        copy()
        restart {
            damage(file)
            damage(File(dir, "${file.name}.newest"))
        }
        assertThat(addons()).containsExactly("a")
    }

    @Test
    fun `a lost or emptied database comes back`() = runBlocking<Unit> {
        add("a")
        copy()
        restart { file.parentFile!!.listFiles()!!.filter { it.name.startsWith(file.name) }.forEach { it.delete() } }
        assertThat(addons()).containsExactly("a")
        restart { file.writeBytes(ByteArray(0)) }
        assertThat(addons()).containsExactly("a")
    }

    @Test
    fun `without a copy, a damaged database starts over`() = runBlocking<Unit> {
        add("a")
        restart { damage(file) }
        assertThat(addons()).isEmpty()
        assertThat(recovered().single().copyMadeAt).isNull()
        add("b")
        assertThat(addons()).containsExactly("b")
    }

    @Test
    fun `a new install has nothing to recover`() = runBlocking<Unit> {
        restart()
        assertThat(addons()).isEmpty()
        assertThat(recovered()).isEmpty()
    }

    @Test
    fun `damage found when copying keeps the good copy, and the next start goes back to it`() = runBlocking<Unit> {
        openWithDamagedAddons()
        assertThat(db.libraryDao().getAll()).isEmpty() // opens, and the rest can be read
        assertThat(backups.database.restartNeeded.value).isFalse()
        file.setLastModified(System.currentTimeMillis() + 5_000) // changed since the copy
        copy()
        assertThat(backups.database.restartNeeded.value).isTrue()
        restart()
        assertThat(addons()).hasSize(200)
        assertThat(recovered()).hasSize(1)
        assertThat(backups.database.restartNeeded.value).isFalse()
    }

    @Test
    fun `damage that a query runs into is noted, and the next start goes back to the copy`() = runBlocking<Unit> {
        openWithDamagedAddons()
        assertThat(runCatching { addons() }.exceptionOrNull()).isInstanceOf(SQLiteDatabaseCorruptException::class.java)
        assertThat(backups.database.restartNeeded.value).isTrue()
        assertThat(file.length()).isGreaterThan(0) // Android would have deleted it
        restart()
        assertThat(addons()).hasSize(200)
        assertThat(recovered()).hasSize(1)
    }

    @Test
    fun `an unchanged database isn't copied again, nor one copied a moment ago`() = runBlocking<Unit> {
        add("a")
        copy()
        val newest = File(dir, "${file.name}.newest")
        db.close()
        for (f in file.parentFile!!.listFiles()!!) f.setLastModified(newest.lastModified() - 10_000)
        newest.setLastModified(newest.lastModified() - 5_000)
        val madeAt = newest.lastModified()
        copy()
        assertThat(backups.database.newestCopyAt()).isEqualTo(madeAt)
        db = open()
        add("b")
        backups.database.keep(db) // changed, but the copy is seconds old
        assertThat(backups.database.newestCopyAt()).isEqualTo(madeAt)
        copy()
        assertThat(backups.database.newestCopyAt()).isGreaterThan(madeAt)
    }

    @Test
    fun `what was cleared is gone from the copies`() = runBlocking<Unit> {
        add("a")
        copy()
        db.addonDao().delete("https://a.example")
        backups.database.startOver(db)
        restart { damage(file) }
        assertThat(addons()).isEmpty()
        assertThat(recovered().single().copyMadeAt).isNotNull()
        // Nor does the damaged database that was set aside keep it.
        assertThat(File(dir, "damaged").exists()).isTrue()
        backups.database.startOver(db)
        assertThat(File(dir, "damaged").exists()).isFalse()
    }

    @Test
    fun `changes waiting for AniList in an old copy don't undo later ones`() = runBlocking<Unit> {
        for (id in 1..5) db.libraryDao().upsert(LibraryEntryEntity(id, "CURRENT", 5, null, 0, remoteId = id + 100L, everSynced = true))
        db.syncDao().upsert(PendingSyncEntity(1, PendingSyncEntity.SAVE, 1))
        db.syncDao().upsert(PendingSyncEntity(3, PendingSyncEntity.LOCAL, 1))
        db.syncDao().upsert(PendingSyncEntity(6, PendingSyncEntity.DELETE, 1, 106))
        // Changed again off AniList, after a change (4) and a removal (5) that were waiting.
        db.syncDao().upsert(PendingSyncEntity(4, PendingSyncEntity.SAVE, 1, thenLocal = true, waiting = db.libraryDao().get(4)))
        db.syncDao().upsert(PendingSyncEntity(5, PendingSyncEntity.DELETE, 1, 105, thenLocal = true))
        copy()
        restart { damage(file) }
        // 1 and what waits of 4 merge by progress, as after a login; the removals, which may be long done or undone, are dropped.
        assertThat(db.libraryDao().getAll().filter { it.everSynced }.map { it.anilistId }).containsExactly(2, 3, 5)
        val pending = db.syncDao().pending().associateBy { it.anilistId }
        assertThat(pending.keys).containsExactly(1, 3, 4, 5)
        assertThat(pending.getValue(4).waiting!!.everSynced).isFalse()
        assertThat(pending.getValue(5)).isEqualTo(PendingSyncEntity(5, PendingSyncEntity.LOCAL, 1))
    }

    @Test
    fun `after a restore, the copies of the data it replaced are gone`() = runBlocking<Unit> {
        add("restored")
        val backup = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()
        add("replaced")
        copy()
        BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
        restart { BackupManager.applyPending(context) }
        assertThat(addons()).containsExactly("restored")
        assertThat(backups.database.newestCopyAt()).isNull()
    }
}
