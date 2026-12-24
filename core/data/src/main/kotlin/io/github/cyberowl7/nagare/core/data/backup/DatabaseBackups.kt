package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** A copy of the database ([file]) from [madeAt], with [shows] in its library. */
data class DatabaseCopy(val file: File, val madeAt: Long, val shows: Int, val beforeReplace: Boolean)

/** Makes a copy of the library to go back to, before most of it may be replaced. Throws when it can't. */
fun interface SafetyCopy {
    suspend fun make()
}

/**
 * Automatic copies of the database, each checked whole, and the way back to them. By itself, Android deletes a damaged
 * database, and Room starts an empty one.
 *
 * Damage found while the database opens is repaired on the spot ([openHelperFactory]). Found later, with the database
 * in use, it's noted and repaired at the next start ([repairAtStart]): files can't be swapped under open connections.
 */
class DatabaseBackups internal constructor(context: Context, private val dir: File, private val log: RecoveryLog) {
    private val live = context.getDatabasePath(BackupManager.DB_NAME)
    private val copies = FileBackups(live, dir)

    /** The copies made before a list replaced the library. On their own: the others make way for newer ones in time. */
    private val beforeReplace = FileBackups(File("${live.path}-before-replace"), dir)

    /** There while the database is known to be damaged. */
    private val marker = File(dir, "database-damaged")

    private val _restartNeeded = MutableStateFlow(false)

    /** The database was found damaged while in use: a restart goes back to the newest copy. */
    val restartNeeded: StateFlow<Boolean> = _restartNeeded.asStateFlow()

    /** When the newest copy was made. */
    fun newestCopyAt(): Long? = copies.copies().firstOrNull()?.lastModified()

    /** Every copy there is, newest first, with what's in it: for the user to go back to one. */
    @Synchronized
    fun all(): List<DatabaseCopy> =
        (copies.copies().map { it to false } + beforeReplace.copies().map { it to true }).mapNotNull { (file, replaced) ->
            runCatching { DatabaseCopy(file, file.lastModified(), DatabaseFiles.showsIn(file), beforeReplace = replaced) }.getOrNull()
        }.sortedByDescending { it.madeAt }

    /** Copies the database before a list replaces the library. Throws when that fails: then nothing may be replaced. */
    @Synchronized
    fun keepBeforeReplace(db: NagareDatabase) = copy(db, beforeReplace)

    /** Copies the database, unless it hasn't changed since the newest copy, or that one is younger than [minAgeMs]. */
    @Synchronized
    fun keep(db: NagareDatabase, minAgeMs: Long = MIN_AGE_MS) {
        if (marker.exists()) return // the copies there are stay
        val newest = newestCopyAt()
        val now = System.currentTimeMillis()
        // A copy from the future: the clock was set back.
        if (newest != null && newest <= now) {
            val changedAt = maxOf(live.lastModified(), File(live.path + "-wal").lastModified())
            if (changedAt < newest || now - newest < minAgeMs) return
        }
        // Twice before it's believed: the copy itself may have gone wrong.
        repeat(2) {
            try {
                return copy(db, copies)
            } catch (e: BackupException) {
                Log.w(TAG, "The database's copy is damaged", e)
            }
        }
        // Without a copy to go back to, a database that still opens is worth more than none.
        if (newest != null) markDamaged()
    }

    private fun copy(db: NagareDatabase, to: FileBackups) = to.keep { target ->
        try {
            DatabaseFiles.snapshot(db, live, target)
        } finally {
            DatabaseFiles.sideFiles(target).forEach { it.delete() }
        }
    }

    /** Deletes the copies and makes a new one, so that what was just cleared can't come back. */
    @Synchronized
    fun startOver(db: NagareDatabase) {
        if (marker.exists()) return // they're about to be needed
        forget()
        keep(db)
    }

    /** A restore replaced the database. What was there is kept for an undo, so that needs no copy; older ones stay. */
    fun forgetNewest() = copies.forgetNewest()

    fun forget() {
        copies.forget()
        beforeReplace.forget()
        File(dir, DAMAGED).deleteRecursively()
    }

    /** Call before anything opens the database: puts a copy in its place when it's gone, or was found damaged. */
    fun repairAtStart() {
        val lost = live.length() == 0L && copies.copies().isNotEmpty()
        if (lost || marker.exists()) repair()
    }

    private fun markDamaged() {
        dir.mkdirs()
        runCatching { marker.createNewFile() }
        _restartNeeded.value = true
    }

    /**
     * Puts the newest good copy in place of the database, which nothing may have open. What was there moves to
     * [DAMAGED], also when there's no copy and an empty database follows.
     */
    @Synchronized
    private fun repair() {
        if (live.length() > 0 && !isDamaged()) {
            marker.delete()
            return
        }
        val next = File(live.path + ".next")
        val copy = (copies.copies() + beforeReplace.copies()).firstOrNull { copy ->
            try {
                DatabaseFiles.sideFiles(next).forEach { it.delete() } // of a copy that failed before
                copy.copyTo(next, overwrite = true)
                DatabaseFiles.check(next)
                DatabaseFiles.settleOutbox(next)
                next.syncToDisk()
                true
            } catch (e: Exception) {
                Log.e(TAG, "Can't use ${copy.name}", e)
                false
            }
        }
        val damaged = File(dir, DAMAGED)
        damaged.deleteRecursively()
        damaged.mkdirs()
        // Its log first: left next to the copy, SQLite would replay it into that. Killed before the copy is in place,
        // the database is gone, and the next start comes back here.
        for (f in DatabaseFiles.sideFiles(live) + live) if (f.exists()) f.moveOver(File(damaged, f.name))
        if (copy != null) next.moveOver(live) else (DatabaseFiles.sideFiles(next) + next).forEach { it.delete() }
        marker.delete()
        Log.w(TAG, if (copy != null) "Went back to ${copy.name}" else "No copy of the database, starting over")
        log.add(Recovery(WHAT, copy?.lastModified()))
    }

    /** Only when that's sure: a full disk, say, also fails the check. */
    private fun isDamaged(): Boolean = try {
        DatabaseFiles.check(live)
        false
    } catch (_: BackupException) {
        true
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't check the database", e)
        false
    }

    /** Opens the database as Room does by default, but goes back to a copy where Android would delete it. */
    fun openHelperFactory() = SupportSQLiteOpenHelper.Factory { c ->
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(c.context)
                .name(c.name)
                .callback(Guard(c.callback))
                .noBackupDirectory(c.useNoBackupDirectory)
                .allowDataLossOnRecovery(c.allowDataLossOnRecovery)
                .build(),
        )
    }

    private inner class Guard(private val room: SupportSQLiteOpenHelper.Callback) : SupportSQLiteOpenHelper.Callback(room.version) {
        /** Whether the database got through opening: other connections may be using it. */
        @Volatile private var opened = false

        override fun onConfigure(db: SupportSQLiteDatabase) {
            opened = false
            room.onConfigure(db)
        }

        override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = room.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = room.onDowngrade(db, oldVersion, newVersion)

        override fun onOpen(db: SupportSQLiteDatabase) {
            room.onOpen(db)
            opened = true
        }

        override fun onCorruption(db: SupportSQLiteDatabase) {
            Log.e(TAG, "SQLite reports a damaged database (${if (opened) "in use" else "opening"})")
            if (opened) {
                markDamaged()
                return
            }
            // Opening is tried once more after this, with what's in its place then.
            if (db.isOpen) runCatching { db.close() }
            repair()
        }
    }

    private companion object {
        const val TAG = "NagareBackup"
        const val WHAT = "library, history and addons"

        /** The last database found damaged, kept in case something can still be saved from it. */
        const val DAMAGED = "damaged"
        const val MIN_AGE_MS = 60 * 60_000L
    }
}
