package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import java.io.File

/** Copies and checks of whole database files, for [BackupManager] and [DatabaseBackups]. */
internal object DatabaseFiles {
    /** What SQLite keeps next to a database; without them, a database left in the middle of something misses changes. */
    private val SIDE_FILES = listOf("-wal", "-shm", "-journal")

    fun sideFiles(file: File): List<File> = SIDE_FILES.map { File(file.path + it) }

    /**
     * Copies [source] while Room's writers wait, so the copy is one consistent state, then folds its write-ahead log in
     * and checks it: [target] is a single, verified file. Throws [BackupException] when it's damaged.
     */
    fun snapshot(db: NagareDatabase, source: File, target: File) {
        val wal = File(source.path + "-wal")
        val targetWal = File(target.path + "-wal")
        targetWal.delete()
        db.runInTransaction(
            Runnable {
                source.copyTo(target, overwrite = true)
                if (wal.isFile && wal.length() > 0) wal.copyTo(targetWal, overwrite = true)
            },
        )
        check(target)
    }

    fun versionOf(file: File): Int = open(file, SQLiteDatabase.OPEN_READONLY).use { it.version }

    /** How many shows the library in [file] has. */
    fun showsIn(file: File): Int = try {
        open(file, SQLiteDatabase.OPEN_READONLY).use { c -> c.rawQuery("SELECT COUNT(*) FROM library", null).use { if (it.moveToFirst()) it.getInt(0) else 0 } }
    } finally {
        sideFiles(file).forEach { it.delete() }
    }

    /**
     * Makes [file], whole and checked, ready to take the database's place: opens it as the next start would, updates it
     * from an older Nagare's, and settles it for the next sync. Throws [BackupException] when Nagare couldn't run with it,
     * as it would close at every start, with no way to undo the restore.
     *
     * Its shows were in sync with the tracker as it was then, and maybe with another account. Left marked so, the next
     * sync would remove every show that isn't on the list now, the very ones a backup is restored for. So it's all
     * merged as after a first login: nothing goes, and the side with more progress wins.
     *
     * [file] is gone when this fails.
     */
    suspend fun prepareRestore(context: Context, file: File) {
        // Room opens a database by its name, in the folder for them.
        val opened = context.getDatabasePath("restore-check.db")
        try {
            opened.parentFile?.mkdirs()
            sideFiles(opened).forEach { it.delete() }
            file.moveOver(opened)
            fitForUse(context, opened)
            check(opened) // and folds in what that changed
            opened.moveOver(file)
        } finally {
            (sideFiles(opened) + opened).forEach { it.delete() }
        }
    }

    private suspend fun fitForUse(context: Context, file: File) {
        val own = Room.inMemoryDatabaseBuilder(context, NagareDatabase::class.java).build()
        val restored = Room.databaseBuilder(context, NagareDatabase::class.java, file.name).build()
        try {
            val expected = columns(own.openHelper.writableDatabase)
            val db = restored.openHelper.writableDatabase
            val found = columns(db)
            expected.forEach { (table, columns) -> if (found[table] != columns) throw BackupException("This backup's database doesn't fit ($table)") }
            // Nagare has none, and they'd run with what it writes.
            val extras = db.query("SELECT COUNT(*) FROM sqlite_master WHERE type IN ('trigger', 'view')").use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (extras > 0) throw BackupException("This backup's database has something in it that Nagare didn't make")
            restored.libraryDao().forgetRemote()
            restored.syncDao().forgetRemote()
        } catch (e: IllegalStateException) { // Room's word for a database that isn't its own
            throw BackupException("This backup's database doesn't fit this version of Nagare", e)
        } catch (e: SQLException) {
            throw BackupException("This backup's database can't be opened", e)
        } finally {
            restored.close()
            own.close()
        }
    }

    /** Every table's columns, each with all that sets it apart (type, whether it can be null, key) but its default. */
    private fun columns(db: SupportSQLiteDatabase): Map<String, Set<List<Any>>> {
        val tables = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        return tables.associateWith { table ->
            db.query("SELECT name, type, \"notnull\", pk FROM pragma_table_info(?)", arrayOf(table)).use { c ->
                buildSet { while (c.moveToNext()) add(listOf<Any>(c.getString(0), c.getString(1).uppercase(), c.getInt(2), c.getInt(3))) }
            }
        }
    }

    /** Opens [file] by itself (replaying its log), checks all of it and leaves it as one file. */
    fun check(file: File, expectedVersion: Int? = null) {
        try {
            open(file).use { c ->
                c.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
                val result = c.rawQuery("PRAGMA integrity_check", null).use { if (it.moveToFirst()) it.getString(0) else null }
                if (result != "ok") throw BackupException("This backup's database is damaged")
                val v = c.version
                if (v < 1 || v > NagareDatabase.VERSION || (expectedVersion != null && v != expectedVersion)) {
                    throw BackupException("This backup's database has an unexpected version ($v)")
                }
            }
        } catch (e: SQLiteDatabaseCorruptException) {
            throw BackupException("This backup's database is damaged", e)
        }
        sideFiles(file).forEach { it.delete() }
    }

    /**
     * Makes an old copy safe to sync from. A change that was waiting in it for AniList has probably been sent since, and
     * others after it: sent again, it would undo those. So shows with one are merged as after a first login (the side
     * with more progress wins, or the later change), and a removal waiting is dropped (at worst the show comes back from
     * AniList). What was changed off AniList after either stays marked so. The copy may be from before version 4.
     */
    fun settleOutbox(file: File) {
        open(file).use { c ->
            c.execSQL("UPDATE library SET everSynced = 0 WHERE anilistId IN (SELECT anilistId FROM pending_sync WHERE operation = 'SAVE')")
            if (c.version >= 4) {
                c.execSQL("UPDATE pending_sync SET waiting_everSynced = 0 WHERE waiting_everSynced IS NOT NULL")
                c.execSQL("UPDATE pending_sync SET operation = 'LOCAL', thenLocal = 0, remoteId = NULL WHERE operation = 'DELETE' AND thenLocal = 1")
            }
            c.execSQL("DELETE FROM pending_sync WHERE operation = 'DELETE'")
        }
        sideFiles(file).forEach { it.delete() }
    }

    /** Android's own answer to a damaged database is to delete the file; here it only fails. */
    private fun open(file: File, flags: Int = SQLiteDatabase.OPEN_READWRITE): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, flags, DatabaseErrorHandler { })
}
