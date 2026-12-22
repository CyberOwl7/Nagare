package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Full backups of what Nagare keeps: the database (library, progress, history, addons, the AniList sync queue, cached
 * show data) and the settings and network profiles, with per-show marks. The AniList login stays on the phone: its
 * token is encrypted with a key that never leaves it.
 *
 * A restore is checked whole, then staged, and replaces the data the next time Nagare starts ([applyPending]), before
 * anything opens it; what it replaced is kept, so the restore can be undone ([stageUndo]).
 */
@Singleton
class BackupManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: NagareDatabase,
) {
    /** Writes a full backup to [out]. */
    suspend fun export(out: OutputStream, appVersion: String) = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "backup-export")
        work.deleteRecursively()
        work.mkdirs()
        try {
            val files = linkedMapOf<String, File>()
            val dbCopy = File(work, DB_NAME)
            snapshotDatabase(dbCopy)
            files[DB_NAME] = dbCopy
            for (store in STORES) {
                // DataStore replaces its file whole on each write, so a copy is always one complete version.
                val f = storeFile(context, store)
                if (f.isFile) files[f.name] = f.copyTo(File(work, f.name), overwrite = true)
            }
            val manifest = BackupManifest(
                appVersion = appVersion,
                createdAt = System.currentTimeMillis(),
                databaseVersion = databaseVersionOf(dbCopy),
            )
            BackupArchive.write(out, manifest, files)
            manifest
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Checks the backup in [input] and stages it for the next start. Throws [BackupException] (with the reason in
     * words) for a file that isn't a backup, is damaged, or comes from a newer Nagare.
     */
    suspend fun stageRestore(input: InputStream): BackupManifest = withContext(Dispatchers.IO) {
        val tmp = File(context.filesDir, STAGING_TMP)
        try {
            val manifest = BackupArchive.read(input, tmp, NagareDatabase.VERSION)
            val dbFile = File(tmp, DB_NAME)
            if (!dbFile.isFile) throw BackupException("This backup has no library database")
            checkDatabase(dbFile, manifest.databaseVersion)
            commitStaging(tmp)
            manifest
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Whether the data replaced by the last restore is still kept, so [stageUndo] can bring it back. */
    fun canUndo(): Boolean = File(context.filesDir, PREVIOUS).let { File(it, DB_NAME).isFile }

    /** Stages the data the last restore replaced, to come back at the next start. */
    suspend fun stageUndo() = withContext(Dispatchers.IO) {
        val previous = File(context.filesDir, PREVIOUS)
        val tmp = File(context.filesDir, STAGING_TMP)
        tmp.deleteRecursively()
        previous.copyRecursively(tmp, overwrite = true)
        commitStaging(tmp)
    }

    /** Cancels a restore staged but not applied yet. */
    fun cancelPending() {
        File(context.filesDir, STAGED).deleteRecursively()
    }

    fun hasPending(): Boolean = File(context.filesDir, STAGED).isDirectory

    private fun commitStaging(tmp: File) {
        val staged = File(context.filesDir, STAGED)
        staged.deleteRecursively()
        // The staged folder appears whole or not at all: a half-written one is never applied.
        if (!tmp.renameTo(staged)) throw java.io.IOException("Couldn't stage the restore")
    }

    /**
     * Copies the database while Room's writers wait, so the copy is one consistent state, then folds its write-ahead
     * log in and checks it: the backup holds a single, verified file.
     */
    private fun snapshotDatabase(target: File) {
        val source = context.getDatabasePath(DB_NAME)
        val wal = File(source.path + "-wal")
        val targetWal = File(target.path + "-wal")
        targetWal.delete()
        db.runInTransaction(
            Runnable {
                source.copyTo(target, overwrite = true)
                if (wal.isFile && wal.length() > 0) wal.copyTo(targetWal, overwrite = true)
            },
        )
        checkDatabase(target, expectedVersion = null)
    }

    private fun databaseVersionOf(file: File): Int =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }

    /** Opens [file] by itself (replaying a copied log), checks it and leaves it as one file. */
    private fun checkDatabase(file: File, expectedVersion: Int?) {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { c ->
            c.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            val result = c.rawQuery("PRAGMA integrity_check", null).use { if (it.moveToFirst()) it.getString(0) else null }
            if (result != "ok") throw BackupException("This backup's database is damaged")
            val v = c.version
            if (v < 1 || v > NagareDatabase.VERSION || (expectedVersion != null && v != expectedVersion)) {
                throw BackupException("This backup's database has an unexpected version ($v)")
            }
        }
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        File(file.path + "-journal").delete()
    }

    companion object {
        private const val TAG = "NagareBackup"
        const val DB_NAME = "nagare.db"
        /** The DataStore files a backup holds. The AniList account isn't one (see the class). */
        private val STORES = listOf("settings", "networks")
        private const val STAGING_TMP = "restore-staging"
        private const val STAGED = "restore-pending"
        private const val PREVIOUS = "restore-previous"
        /** The current data on its way out ([applyPending]), and all of it once it's out. */
        private const val ASIDE = "restore-aside"
        private const val REPLACED = "restore-replaced"

        private fun storeFile(context: Context, store: String) = File(context.filesDir, "datastore/$store.preferences_pb")

        /** Where a staged file goes. */
        private fun targetOf(context: Context, name: String): File? = when {
            name == DB_NAME || name.startsWith("$DB_NAME-") -> File(context.getDatabasePath(DB_NAME).parentFile, name)
            name.endsWith(".preferences_pb") && name.removeSuffix(".preferences_pb") in STORES -> storeFile(context, name.removeSuffix(".preferences_pb"))
            else -> null
        }

        /** Everything a restore replaces: the database with its log, and the stores (whether the backup has them or not). */
        private fun replacedFiles(context: Context): List<File> {
            val dbFile = context.getDatabasePath(DB_NAME)
            return listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm"), File(dbFile.path + "-journal")) +
                STORES.map { storeFile(context, it) }
        }

        /**
         * Applies a staged restore: call before anything opens the database or the settings (the application's
         * attachBaseContext). The current data moves aside (kept for an undo); if anything fails, it comes back.
         * Killed part way, the next start goes on where it stopped: all the current data is in [ASIDE] before that
         * becomes [REPLACED], and only then does anything of the backup go in its place.
         * Returns true when a restore was applied.
         */
        fun applyPending(context: Context): Boolean {
            val staged = File(context.filesDir, STAGED)
            if (!staged.isDirectory) return false
            val previous = File(context.filesDir, PREVIOUS)
            val aside = File(context.filesDir, ASIDE)
            val replaced = File(context.filesDir, REPLACED)
            fun waiting() = staged.listFiles().orEmpty().mapNotNull { f -> targetOf(context, f.name)?.let { f to it } }
            return try {
                if (!replaced.isDirectory && waiting().isNotEmpty()) {
                    aside.mkdirs()
                    for (f in replacedFiles(context)) {
                        if (f.exists()) f.moveTo(File(aside, f.name))
                    }
                    aside.moveTo(replaced)
                }
                for ((f, target) in waiting()) {
                    target.parentFile?.mkdirs()
                    f.moveTo(target)
                }
                // Everything is in place. What it replaced becomes the undo, unless a run before this one did that.
                if (replaced.isDirectory) {
                    previous.deleteRecursively()
                    replaced.moveTo(previous)
                }
                staged.deleteRecursively()
                Log.i(TAG, "Restored a backup")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Restore failed, keeping the data as it was", e)
                // With all of it moved aside, what's in its place is the backup's.
                if (replaced.isDirectory) replacedFiles(context).forEach { it.delete() }
                for (kept in listOf(aside, replaced)) {
                    if (!kept.isDirectory) continue
                    kept.listFiles().orEmpty().forEach { f -> targetOf(context, f.name)?.let(f::renameTo) }
                    // Whatever wouldn't go back stays for an undo, rather than being deleted.
                    if (!kept.delete()) {
                        previous.deleteRecursively()
                        kept.renameTo(previous)
                    }
                }
                staged.deleteRecursively()
                false
            }
        }

        private fun File.moveTo(target: File) {
            if (!renameTo(target)) throw java.io.IOException("Couldn't move $name to ${target.name}")
        }
    }
}
