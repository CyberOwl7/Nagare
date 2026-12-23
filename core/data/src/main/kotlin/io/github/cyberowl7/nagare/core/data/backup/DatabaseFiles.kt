package io.github.cyberowl7.nagare.core.data.backup

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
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
