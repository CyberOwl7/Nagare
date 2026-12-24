package io.github.cyberowl7.nagare.core.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A preferences file with automatic copies, made after each change. When the file is damaged or lost, the store starts
 * from the newest copy that can be read, and only without one from nothing. (By itself, a DataStore fails every read of
 * a damaged file, which kept Nagare from opening.)
 */
class BackedUpPreferences private constructor(
    private val store: DataStore<Preferences>,
    private val backups: FileBackups,
) : DataStore<Preferences> by store {
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        store.updateData(transform).also { copy() }

    /** Copies the file as it is, unless the newest copy is the same; reading it first shows that it's good. */
    suspend fun keep() {
        store.data.first()
        copy()
    }

    /** Done before the change returns, also when its caller is cancelled: a logout must be gone from the copy too. */
    private suspend fun copy() = withContext(NonCancellable + Dispatchers.IO) { runCatching { backups.keep() } }

    companion object {
        /**
         * [emptyIsDamage]: the file is never empty on purpose, so an empty one lost its content (an empty file reads as
         * no preferences, not as damaged). [recovered] is told when the copy was made, or null when there was none.
         */
        fun create(
            backups: FileBackups,
            emptyIsDamage: Boolean,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            recovered: (copyMadeAt: Long?) -> Unit,
        ): BackedUpPreferences {
            val store = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler {
                    val (copy, preferences) = backups.copies().firstNotNullOfOrNull { copy -> readCopy(copy)?.let { copy to it } } ?: (null to emptyPreferences())
                    recovered(copy?.lastModified())
                    preferences
                },
                scope = scope,
            ) {
                // On first use, off the main thread.
                backups.file.also { if (!it.exists() || emptyIsDamage && it.length() == 0L) putBack(backups, recovered) }
            }
            return BackedUpPreferences(store, backups)
        }

        /** Puts the newest copy in place of a file that's gone; an empty copy means there was nothing in it. */
        private fun putBack(backups: FileBackups, recovered: (Long?) -> Unit) {
            val copies = backups.copies().ifEmpty { return }
            if (copies.first().length() == 0L) return
            val copy = copies.firstOrNull { readCopy(it) != null } ?: return
            val madeAt = copy.lastModified()
            runCatching { backups.file.writeWhole(copy.readBytes()) }.onSuccess { recovered(madeAt) }
        }

        private fun readCopy(copy: File): Preferences? = read(copy) { it.data.first() }

        /** What [use] makes of [copy], or null when it's damaged too. Read by a store of its own, from a file of its own. */
        internal fun <T : Any> read(copy: File, use: suspend (DataStore<Preferences>) -> T): T? {
            val job = SupervisorJob()
            val tmp = File.createTempFile("reading", ".preferences_pb", copy.parentFile)
            return try {
                copy.copyTo(tmp, overwrite = true)
                runBlocking { use(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { tmp }) }
            } catch (_: Exception) {
                null
            } finally {
                job.cancel()
                tmp.delete()
            }
        }
    }
}
