package io.github.cyberowl7.nagare.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every database version ever shipped still migrates to the current one. Backups hold the database at the version
 * they were made with (BackupManager), so a missing migration would make old backups unrestorable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        NagareDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `every exported schema migrates to the current version`() {
        for (version in 1 until NagareDatabase.VERSION) {
            val name = "migrate-from-$version.db"
            helper.createDatabase(name, version).close()
            helper.runMigrationsAndValidate(name, NagareDatabase.VERSION, true).close()
        }
    }
}
