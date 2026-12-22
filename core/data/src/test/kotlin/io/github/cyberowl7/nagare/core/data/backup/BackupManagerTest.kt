package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.db.AddonEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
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

    @After fun tearDown() = db.close()

    @Test
    fun `a backup restores the database and settings at the next start, and the restore can be undone`() = runBlocking {
        db.addonDao().upsert(addon("https://a.example"))
        settingsFile().apply { parentFile!!.mkdirs(); writeText("backed up") }
        val backup = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()

        // Changes after the backup.
        db.addonDao().upsert(addon("https://b.example"))
        settingsFile().writeText("changed")

        val manifest = BackupManager(context, db).stageRestore(ByteArrayInputStream(backup))
        assertThat(manifest.databaseVersion).isEqualTo(NagareDatabase.VERSION)
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example")
        assertThat(settingsFile().readText()).isEqualTo("backed up")

        val manager = BackupManager(context, db)
        assertThat(manager.canUndo()).isTrue()
        manager.stageUndo()
        db.close()
        assertThat(BackupManager.applyPending(context)).isTrue()
        db = open()
        assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example", "https://b.example")
        assertThat(settingsFile().readText()).isEqualTo("changed")
        // Nothing staged: a normal start changes nothing.
        assertThat(BackupManager.applyPending(context)).isFalse()
    }

    @Test
    fun `a restore cut off part way goes on at the next start, and nothing is lost`() = runBlocking {
        db.addonDao().upsert(addon("https://a.example"))
        val networks = File(context.filesDir, "datastore/networks.preferences_pb")
        settingsFile().apply { parentFile!!.mkdirs(); writeText("backed up") }
        networks.writeText("backed up")
        val backup = ByteArrayOutputStream().also { BackupManager(context, db).export(it, "test") }.toByteArray()
        db.addonDao().upsert(addon("https://b.example"))
        settingsFile().writeText("changed")
        networks.writeText("changed")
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
            assertThat(settingsFile().readText()).isEqualTo("backed up")
            assertThat(networks.readText()).isEqualTo("backed up")
            db = open()
            assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example")
            // And what it replaced comes back.
            BackupManager(context, db).stageUndo()
            db.close()
            assertThat(BackupManager.applyPending(context)).isTrue()
            db = open()
            assertThat(db.addonDao().getAll().map { it.transportUrl }).containsExactly("https://a.example", "https://b.example")
            db.close()
            assertThat(settingsFile().readText()).isEqualTo("changed")
            assertThat(networks.readText()).isEqualTo("changed")
        }
    }

    @Test
    fun `a damaged backup stages nothing`() = runBlocking {
        val manager = BackupManager(context, db)
        runCatching { manager.stageRestore(ByteArrayInputStream("nope".toByteArray())) }
        assertThat(manager.hasPending()).isFalse()
    }
}
