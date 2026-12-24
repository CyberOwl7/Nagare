package io.github.cyberowl7.nagare.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import io.github.cyberowl7.nagare.core.data.backup.DatabaseFiles
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Every database version ever shipped still migrates to the current one. Backups hold the database at the version
 * they were made with (BackupManager), so a missing migration would make old backups unrestorable.
 *
 * Uses the driver-based helper: the SupportSQLiteOpenHelper one fails on Windows, where Room hands its driver a
 * backslashed absolute path that doesn't match the database name it was configured with.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val file: File = instrumentation.targetContext.getDatabasePath("migration-test.db")

    @get:Rule val helper = MigrationTestHelper(
        instrumentation,
        file,
        AndroidSQLiteDriver(),
        NagareDatabase::class,
        autoMigrationSpecs = listOf(NagareDatabase.RefetchArt()),
    )

    @Test
    fun `every exported schema migrates to the current version`() {
        file.parentFile?.mkdirs()
        for (version in 1 until NagareDatabase.VERSION) {
            file.parentFile?.listFiles { f -> f.name.startsWith(file.name) }?.forEach { it.delete() }
            helper.createDatabase(version).close()
            helper.runMigrationsAndValidate(NagareDatabase.VERSION).close()
        }
    }

    @Test
    fun `a backup of every version passes the checks before a restore`() = runBlocking<Unit> {
        file.parentFile?.mkdirs()
        for (version in 1..NagareDatabase.VERSION) {
            file.parentFile?.listFiles { f -> f.name.startsWith(file.name) }?.forEach { it.delete() }
            helper.createDatabase(version).close()
            DatabaseFiles.check(file, version)
            DatabaseFiles.prepareRestore(instrumentation.targetContext, file)
            DatabaseFiles.check(file, NagareDatabase.VERSION)
        }
    }
}
