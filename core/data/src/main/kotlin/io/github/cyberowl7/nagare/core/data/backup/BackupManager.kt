package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.NetworkProfileStore
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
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
    /**
     * Saves a full backup to where [output] writes, and reads it back from [input]: "saved" is only true of a backup
     * that's there whole. It's made and tried in the cache first, so a failure up to then leaves a backup that's being
     * replaced as it was. Throws when anything is wrong.
     */
    suspend fun exportTo(appVersion: String, output: () -> OutputStream?, input: () -> InputStream?): BackupManifest = withContext(Dispatchers.IO) {
        val made = File(context.cacheDir, "backup-export.zip")
        val unpacked = File(context.cacheDir, "backup-check")
        try {
            val manifest = made.outputStream().use { export(it, appVersion) }
            made.inputStream().use { BackupArchive.read(it, unpacked, NagareDatabase.VERSION) }
            (output() ?: throw IOException("Can't write to this file")).use { out -> made.inputStream().use { it.copyTo(out) } }
            val saved = try {
                (input() ?: throw IOException("Can't read this file")).use(BackupArchive::sha256)
            } catch (e: IOException) {
                throw BackupException("The backup was written, but couldn't be read back to check it (${e.message}). Save one somewhere else to be sure", e)
            }
            if (saved != BackupArchive.sha256(made)) throw BackupException("The backup didn't arrive whole. Save it again, or somewhere else")
            manifest
        } finally {
            made.delete()
            unpacked.deleteRecursively()
        }
    }

    /** Writes a full backup to [out]. */
    suspend fun export(out: OutputStream, appVersion: String) = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "backup-export")
        work.deleteRecursively()
        work.mkdirs()
        try {
            val files = linkedMapOf<String, File>()
            val dbCopy = File(work, DB_NAME)
            DatabaseFiles.snapshot(db, context.getDatabasePath(DB_NAME), dbCopy)
            files[DB_NAME] = dbCopy
            for (store in STORES) {
                // DataStore replaces its file whole on each write, so a copy is always one complete version.
                val f = storeFile(context, store)
                if (f.isFile) files[f.name] = f.copyTo(File(work, f.name), overwrite = true)
            }
            val manifest = BackupManifest(
                appVersion = appVersion,
                createdAt = System.currentTimeMillis(),
                databaseVersion = DatabaseFiles.versionOf(dbCopy),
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
            DatabaseFiles.check(dbFile, manifest.databaseVersion)
            DatabaseFiles.prepareRestore(context, dbFile)
            checkStores(tmp)
            commitStaging(tmp)
            manifest
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Stages an automatic copy of the database ([DatabaseBackups.all]) for the next start, checked like a backup. It has
     * only the database, so the settings are staged as they are: a restore leaves nothing of what was there before.
     */
    suspend fun stageCopy(copy: DatabaseCopy) = withContext(Dispatchers.IO) {
        val tmp = File(context.filesDir, STAGING_TMP)
        try {
            tmp.deleteRecursively()
            tmp.mkdirs()
            val dbFile = File(tmp, DB_NAME)
            if (copy.file.lastModified() != copy.madeAt) throw BackupException("This copy has made way for a newer one")
            copy.file.copyTo(dbFile)
            DatabaseFiles.check(dbFile)
            DatabaseFiles.prepareRestore(context, dbFile)
            STORES.map { storeFile(context, it) }.filter { it.isFile }.forEach { it.copyTo(File(tmp, it.name)) }
            commitStaging(tmp)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Reads the settings in [dir] the way Nagare does at every start. Unlike a file with damage, one with a value of
     * the wrong kind isn't replaced then: Nagare would close each time.
     */
    private fun checkStores(dir: File) {
        for (store in STORES) {
            val f = File(dir, "$store.preferences_pb")
            if (!f.isFile) continue
            BackedUpPreferences.read(f) {
                if (store == "networks") NetworkProfileStore(it).profiles.first() else with(SettingsRepository(it)) { current() to showFlags.first() }
            } ?: throw BackupException("This backup's settings can't be read ($store)")
        }
    }

    /** Whether the data replaced by the last restore is still kept, so [stageUndo] can bring it back. */
    fun canUndo(): Boolean = File(context.filesDir, PREVIOUS).let { File(it, DB_NAME).isFile }

    /** Stages the data the last restore replaced, to come back at the next start. */
    suspend fun stageUndo() = withContext(Dispatchers.IO) {
        val previous = File(context.filesDir, PREVIOUS)
        val tmp = File(context.filesDir, STAGING_TMP)
        fun copy() {
            tmp.deleteRecursively()
            previous.copyRecursively(tmp, overwrite = true)
        }
        copy()
        attempt {
            val dbFile = File(tmp, DB_NAME)
            DatabaseFiles.check(dbFile)
            DatabaseFiles.prepareRestore(context, dbFile)
        }.onFailure {
            // It ran with this before, so it goes back as it was.
            Log.w(TAG, "Couldn't check what the restore replaced", it)
            copy()
        }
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
        tmp.walk().filter { it.isFile }.forEach { it.syncToDisk() }
        // The staged folder appears whole or not at all: a half-written one is never applied.
        if (!tmp.renameTo(staged)) throw IOException("Couldn't stage the restore")
    }

    companion object {
        private const val TAG = "NagareBackup"
        const val DB_NAME = "nagare.db"
        /** The DataStore files a backup holds. The AniList account isn't one (see the class). */
        internal val STORES = listOf("settings", "networks")
        private const val STAGING_TMP = "restore-staging"
        private const val STAGED = "restore-pending"
        private const val PREVIOUS = "restore-previous"
        /** The current data on its way out ([applyPending]), and all of it once it's out. */
        private const val ASIDE = "restore-aside"
        private const val REPLACED = "restore-replaced"

        internal fun storeFile(context: Context, store: String) = File(context.filesDir, "datastore/$store.preferences_pb")

        /** Where a staged file goes. */
        private fun targetOf(context: Context, name: String): File? = when {
            name == DB_NAME || name.startsWith("$DB_NAME-") -> File(context.getDatabasePath(DB_NAME).parentFile, name)
            name.endsWith(".preferences_pb") && name.removeSuffix(".preferences_pb") in STORES -> storeFile(context, name.removeSuffix(".preferences_pb"))
            else -> null
        }

        /** Everything a restore replaces: the database with its log, and the stores (whether the backup has them or not). */
        private fun replacedFiles(context: Context): List<File> {
            val dbFile = context.getDatabasePath(DB_NAME)
            return listOf(dbFile) + DatabaseFiles.sideFiles(dbFile) + STORES.map { storeFile(context, it) }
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
                        if (f.exists()) f.moveOver(File(aside, f.name))
                    }
                    aside.moveOver(replaced)
                }
                for ((f, target) in waiting()) {
                    target.parentFile?.mkdirs()
                    f.moveOver(target)
                }
                // Everything is in place. What it replaced becomes the undo, unless a run before this one did that.
                if (replaced.isDirectory) {
                    previous.deleteRecursively()
                    replaced.moveOver(previous)
                }
                staged.deleteRecursively()
                // The newest automatic copies are of the data it replaced; new ones are made once Nagare is up.
                AutoBackups.forgetReplaced(context)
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
    }
}
