package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.cyberowl7.nagare.core.data.db.AddonEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var db = open()

    private fun open() = Room.databaseBuilder(context, NagareDatabase::class.java, BackupManager.DB_NAME).allowMainThreadQueries().build()

    private fun addon(url: String) = AddonEntity(url, "id", "Addon $url", "1.0", null, null, "", "", true, 0)

    private fun settingsFile() = File(context.filesDir, "datastore/settings.preferences_pb")

    private val key = stringPreferencesKey("test")

    private fun <T> File.asStore(use: suspend (DataStore<Preferences>) -> T): T {
        val job = SupervisorJob()
        return runBlocking { use(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { this@asStore }).also { job.cancelAndJoin() } }
    }

    private fun File.write(value: String) = asStore { store -> store.edit { it[key] = value } }
    private fun File.read(): String? = asStore { it.data.first()[key] }

    @After fun tearDown() = db.close()

    @Test
    fun `a backup restores the database and settings at the next start, and the restore can be undone`() = runBlocking {
        db.addonDao().upsert(addon("https://a.example"))
        settingsFile().write("backed up")
        val backup = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()

        // Changes after the backup.
        db.addonDao().upsert(addon("https://b.example"))
        settingsFile().write("changed")

        val manifest = BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
        assertThat(manifest.databaseVersion).isEqualTo(NagareDatabase.VERSION)
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example")
        assertThat(settingsFile().read()).isEqualTo("backed up")

        val manager = BackupManager(context, db)
        assertThat(manager.canUndo()).isTrue()
        manager.stageUndo()
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example", "https://b.example")
        assertThat(settingsFile().read()).isEqualTo("changed")
        // Nothing staged: a normal start changes nothing.
        assertThat(BackupManager.applyPending(context)).isFalse()
    }

    @Test
    fun `a restore cut off part way goes on at the next start, and nothing is lost`() = runBlocking {
        db.addonDao().upsert(addon("https://a.example"))
        val networks = File(context.filesDir, "datastore/networks.preferences_pb")
        settingsFile().write("backed up")
        networks.write("backed up")
        val backup = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()
        db.addonDao().upsert(addon("https://b.example"))
        settingsFile().write("changed")
        networks.write("changed")
        db.close()

        val dbFile = context.getDatabasePath(BackupManager.DB_NAME)
        fun file(path: String) = File(context.filesDir, path)
        // Where a kill can leave it: part of the data moved aside; all of it, with part of the backup in place; and
        // all done but for the last clean-up.
        val cuts = listOf<() -> Unit>(
            { file("restore-aside").mkdirs(); settingsFile().renameTo(file("restore-aside/settings.preferences_pb")) },
            {
                file("restore-replaced").mkdirs()
                for (f in dbFile.parentFile!!.listFiles()!!.filter { it.name.startsWith(dbFile.name) } + settingsFile() + networks) {
                    f.renameTo(file("restore-replaced/${f.name}"))
                }
                file("restore-pending/${dbFile.name}").renameTo(dbFile)
            },
            { BackupManager.applyPending(context); file("restore-pending").mkdirs() },
        )
        for (cut in cuts) {
            db = open()
            BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
            db.close()
            cut()
            BackupManager.applyPending(context)
            assertThat(settingsFile().read()).isEqualTo("backed up")
            assertThat(networks.read()).isEqualTo("backed up")
            db = open()
            assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example")
            // And what it replaced comes back.
            BackupManager(context, db).stageUndo()
            db.close()
            assertThat(BackupManager.applyPending(context)).isTrue()
            db = open()
            assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example", "https://b.example")
            db.close()
            assertThat(settingsFile().read()).isEqualTo("changed")
            assertThat(networks.read()).isEqualTo("changed")
        }
    }

    @Test
    fun `a damaged backup stages nothing`() = runBlocking {
        val manager = BackupManager(context, db)
        runCatching { manager.stageRestore(ByteArrayInputStream("nope".toByteArray())) }
        assertThat(manager.hasPending()).isFalse()
    }

    private suspend fun backup() = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()

    @Test
    fun `a restored library is merged with AniList, not taken for removed there`() = runBlocking<Unit> {
        db.libraryDao().upsert(LibraryEntryEntity(1, "CURRENT", 5, null, 1, remoteId = 100, everSynced = true))
        val backup = backup()
        db.libraryDao().delete(1) // lost, on AniList too: what the backup is for
        BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        val entry = db.libraryDao().get(1)!!
        assertThat(entry.progress).isEqualTo(5)
        // With this, a sync deletes what AniList doesn't have.
        assertThat(entry.everSynced).isFalse()
    }

    /** [backup] with its database changed by [sql], and checksums that fit. */
    private fun crafted(backup: ByteArray, vararg sql: String): ByteArray {
        val dir = File(context.cacheDir, "crafted")
        val manifest = BackupArchive.read(ByteArrayInputStream(backup), dir, NagareDatabase.VERSION)
        SQLiteDatabase.openDatabase(File(dir, BackupManager.DB_NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { c -> sql.forEach(c::execSQL) }
        val files = manifest.files.keys.associateWith { File(dir, it) }
        return ByteArrayOutputStream().also { BackupArchive.write(it, manifest, files) }.toByteArray()
    }

    @Test
    fun `a backup Nagare couldn't open with stages nothing`() = runBlocking<Unit> {
        val backup = backup()
        val manager = BackupManager(context, db)
        for (sql in listOf(
            "UPDATE room_master_table SET identity_hash = 'another'",
            "DROP TABLE library",
            "ALTER TABLE library RENAME COLUMN progress TO something",
            "CREATE TRIGGER wipe AFTER INSERT ON library BEGIN DELETE FROM library; END",
        )) {
            val error = runCatching { manager.stageRestore(ByteArrayInputStream(crafted(backup, sql))) }.exceptionOrNull()
            assertWithMessage(sql).that(error).isInstanceOf(BackupException::class.java)
            assertWithMessage(sql).that(manager.hasPending()).isFalse()
        }
        manager.stageRestore(ByteArrayInputStream(crafted(backup)))
        assertThat(manager.hasPending()).isTrue()
    }

    @Test
    fun `a backup with settings Nagare couldn't start with stages nothing`() = runBlocking<Unit> {
        val manager = BackupManager(context, db)
        settingsFile().parentFile!!.mkdirs()
        settingsFile().writeText("not settings at all")
        val damaged = backup()
        settingsFile().delete()
        // What Nagare keeps as text, as a number.
        settingsFile().asStore { store -> store.edit { it[intPreferencesKey("max_quality")] = 1 } }
        val wrongKind = backup()
        for (backup in listOf(damaged, wrongKind)) {
            assertThat(runCatching { manager.stageRestore(ByteArrayInputStream(backup)) }.exceptionOrNull()).isInstanceOf(BackupException::class.java)
            assertThat(manager.hasPending()).isFalse()
        }
    }

    @Test
    fun `what a restore replaced goes back whatever is wrong with it`() = runBlocking<Unit> {
        val backup = backup()
        db.addonDao().upsert(addon("https://a.example"))
        db.openHelper.writableDatabase.execSQL("CREATE VIEW odd AS SELECT 1") // no backup with this would be restored
        BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll()).isEmpty()
        BackupManager(context, db).stageUndo()
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example")
    }

    @Test
    fun `an automatic copy can be gone back to, with the settings left alone`() = runBlocking<Unit> {
        val backups = AutoBackups(context).database
        for (id in 1..3) db.libraryDao().upsert(LibraryEntryEntity(id, "CURRENT", 5, null, 1, remoteId = 100L + id, everSynced = true))
        backups.keepBeforeReplace(db)
        for (id in 1..2) db.libraryDao().delete(id)
        settingsFile().write("changed")
        backups.keep(db)
        assertThat(backups.all().map { it.shows to it.beforeReplace }).containsExactly(1 to false, 3 to true).inOrder()

        val manager = BackupManager(context, db)
        manager.stageCopy(backups.all().single { it.beforeReplace })
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.libraryDao().getAll().map { it.anilistId }).containsExactly(1, 2, 3)
        assertThat(db.libraryDao().getAll().none { it.everSynced }).isTrue()
        assertThat(settingsFile().read()).isEqualTo("changed")
        // It's still there, for if this was the wrong one, and so is what it replaced.
        assertThat(backups.all().map { it.shows }).containsExactly(3)
        assertThat(manager.canUndo()).isTrue()
    }

    @Test
    fun `a backup is only saved once it's there whole`() = runBlocking<Unit> {
        db.addonDao().upsert(addon("https://a.example"))
        val manager = BackupManager(context, db)
        val target = File(context.cacheDir, "saved.nagare")
        manager.exportTo("test", { target.outputStream() }, { target.inputStream() })
        assertThat(manager.stageRestore(target.inputStream()).databaseVersion).isEqualTo(NagareDatabase.VERSION)

        // A place that drops the end without a word, and one that can't be read back.
        val short = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) = super.write(b, off, len / 2)
        }
        val cut = runCatching { manager.exportTo("test", { short }, { ByteArrayInputStream(short.toByteArray()) }) }.exceptionOrNull()
        assertThat(cut).hasMessageThat().contains("didn't arrive whole")
        val unread = runCatching { manager.exportTo("test", { ByteArrayOutputStream() }, { null }) }.exceptionOrNull()
        assertThat(unread).hasMessageThat().contains("couldn't be read back")
        assertThat(context.cacheDir.list()!!.filter { it.startsWith("backup-") }).isEmpty()
    }
}
