package io.github.cyberowl7.nagare.core.data.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything Nagare can't fetch or work out again has automatic copies on the phone, and goes back to the newest good
 * one by itself when it turns out damaged: the database ([database]), the preferences ([preferences]) and the small
 * JSON files ([json]). Something new that's kept in a file belongs here too.
 *
 * The copies are in a folder Android leaves out of its own cloud backups: they'd be there twice, and the login's
 * mustn't leave the phone. For copies the user makes and keeps elsewhere, see [BackupManager].
 */
@Singleton
class AutoBackups @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val dir = File(context.noBackupFilesDir, "auto-backup")

    /** What went back to a copy, to tell the user. */
    val log = RecoveryLog(File(dir, "recovered.json"))

    val database = DatabaseBackups(context, dir, log)

    /** Where the key of the AniList login's encryption is kept a second time (itself encrypted, like the first). */
    val loginKeyCopy: File get() = File(dir, "login-key")

    /** The [preferences] in use. */
    private val stores = CopyOnWriteArrayList<BackedUpPreferences>()

    /** The store [name]; [what] it holds in words. A [secret] one has no older copy, which could outlive a logout. */
    fun preferences(name: String, what: String, secret: Boolean = false): BackedUpPreferences =
        BackedUpPreferences.create(
            FileBackups(BackupManager.storeFile(context, name), dir, keepOlder = !secret),
            // Logging out can leave the login's file empty.
            emptyIsDamage = !secret,
        ) { log.add(Recovery(what, it)) }.also { stores += it }

    /** Makes the copies that a change didn't, or couldn't: of a file from before there were any, say. */
    suspend fun keepPreferences() = stores.forEach { attempt { it.keep() } }

    /** The JSON file [name] in the app's files; [what] it holds in words. */
    fun <T> json(name: String, what: String, serializer: KSerializer<T>): BackedUpJsonFile<T> =
        BackedUpJsonFile(FileBackups(File(context.filesDir, name), dir), serializer) { log.add(Recovery(what, it)) }

    companion object {
        /** Call before anything opens the database (the application's attachBaseContext). */
        fun repairAtStart(context: Context) = AutoBackups(context).database.repairAtStart()

        /** A restore replaced the database and the stores in a backup: the newest copies are of what was there before. */
        internal fun forgetReplaced(context: Context) = with(AutoBackups(context)) {
            database.forgetNewest()
            BackupManager.STORES.forEach { FileBackups(BackupManager.storeFile(context, it), dir).forget() }
        }
    }
}

/** Makes the automatic copies that aren't made with each change: run it after the start and when Nagare leaves the screen. */
@Singleton
class AutoBackupRunner @Inject constructor(
    private val backups: AutoBackups,
    private val db: NagareDatabase,
) {
    suspend fun run() = withContext(Dispatchers.IO) {
        backups.keepPreferences()
        attempt { backups.database.keep(db) }
        Unit
    }

    /** The user cleared something from the database: it goes from the copies too. */
    suspend fun forgetCleared() = withContext(Dispatchers.IO) {
        attempt { backups.database.startOver(db) }
        Unit
    }
}
