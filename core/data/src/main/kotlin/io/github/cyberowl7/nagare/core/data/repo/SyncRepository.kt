package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.anilist.AniListRateLimitException
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.model.ListImport
import io.github.cyberowl7.nagare.core.model.SyncMerge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncOutcome {
    data object NotLoggedIn : SyncOutcome
    data class Done(val pushed: Int, val pulled: Int) : SyncOutcome

    /** Not logged in, but a followed public list was imported. */
    data class Imported(val result: ImportResult) : SyncOutcome
}

/** What an import or download changed in the library. */
data class ImportResult(val userName: String, val total: Int, val added: Int, val updated: Int, val removed: Int) {
    val changed: Int get() = added + updated + removed
}

/**
 * Two-way sync between the local library and AniList: push queued local changes, pull the AniList list and merge
 * it entry by entry ([SyncMerge]), then push whatever the merge decided the tracker should get.
 *
 * Throws [AniListAuthException] (user must log in again), [AniListRateLimitException] or [IOException]
 * (retry later); the worker maps these to WorkManager results.
 */
@Singleton
class SyncRepository @Inject constructor(
    private val aniList: AniListClient,
    private val accounts: AccountStore,
    private val libraryDao: LibraryDao,
    private val syncDao: SyncDao,
    private val catalog: CatalogRepository,
    private val syncRequester: SyncRequester,
) {
    private val mutex = Mutex()

    val pendingCount: Flow<Int> = syncDao.observeCount()

    /**
     * Pushes local changes and pulls the AniList list. Without a login, imports the followed public list instead,
     * if there is one. The outcome (or the error) is recorded for the settings screen.
     */
    suspend fun sync(): SyncOutcome = recorded {
        mutex.withLock {
            val account = accounts.account.first()
            if (account == null || account.needsReauth || accounts.token() == null) {
                val followed = accounts.followedUser() ?: return@withLock SyncOutcome.NotLoggedIn
                return@withLock SyncOutcome.Imported(importLocked(followed, ListImport.Mode.MERGE, loggedIn = false))
            }
            try {
                var pushed = push()
                val pulled = pull(account.userId)
                pushed += push()
                SyncOutcome.Done(pushed, pulled)
            } catch (e: AniListAuthException) {
                accounts.markNeedsReauth()
                throw e
            }
        }
    }

    /**
     * Imports the public anime list of [userName] into the library. Logged in, the changes are also queued for the
     * account (that's what copying a list means); logged out, entries stay local and merge by progress at login.
     */
    suspend fun importFrom(userName: String, mode: ListImport.Mode): ImportResult = recorded {
        mutex.withLock {
            val account = accounts.account.first()
            importLocked(userName, mode, loggedIn = account != null && !account.needsReauth)
        }
    }

    /**
     * Downloads the logged-in account's AniList list. [ListImport.Mode.MERGE] is a normal sync; with
     * [ListImport.Mode.REPLACE] the library becomes an exact copy of AniList and unsynced local edits are dropped.
     */
    suspend fun downloadFromAniList(mode: ListImport.Mode): ImportResult {
        if (mode == ListImport.Mode.MERGE) {
            val before = libraryDao.getAll().associate { it.anilistId to it.toModel() }
            if (sync() !is SyncOutcome.Done) throw AniListAuthException("Log in to AniList first")
            val after = libraryDao.getAll().associate { it.anilistId to it.toModel() }
            val updated = after.count { (id, e) -> before[id]?.let { it.status != e.status || it.progress != e.progress } == true }
            return ImportResult(accounts.account.first()?.name.orEmpty(), after.size, (after.keys - before.keys).size, updated, (before.keys - after.keys).size)
        }
        return recorded {
            mutex.withLock {
                val account = accounts.account.first()
                if (account == null || account.needsReauth || accounts.token() == null) throw AniListAuthException("Log in to AniList first")
                val remote = try {
                    aniList.animeList(account.userId)
                } catch (e: AniListAuthException) {
                    accounts.markNeedsReauth()
                    throw e
                }
                catalog.cache(remote.map { it.anime })
                val plan = ListImport.plan(libraryDao.getAll().map { it.toModel() }, remote.map { it.entry }, ListImport.Mode.REPLACE)
                syncDao.clear()
                plan.deletes.forEach { libraryDao.delete(it) }
                // Every entry is now exactly AniList's, with its remote id.
                remote.forEach { libraryDao.upsert(LibraryEntryEntity.from(it.entry, it.remoteId, everSynced = true)) }
                ImportResult(account.name, remote.size, plan.added, plan.updated, plan.deletes.size)
            }
        }
    }

    private suspend fun importLocked(userName: String, mode: ListImport.Mode, loggedIn: Boolean): ImportResult {
        val list = aniList.animeListOf(userName)
        catalog.cache(list.entries.map { it.anime })
        val plan = ListImport.plan(libraryDao.getAll().map { it.toModel() }, list.entries.map { it.entry }, mode)
        val now = System.currentTimeMillis()
        for (entry in plan.upserts) {
            val existing = libraryDao.get(entry.anilistId)
            libraryDao.upsert(LibraryEntryEntity.from(entry, existing?.remoteId, existing?.everSynced ?: false))
            if (loggedIn) syncDao.upsert(PendingSyncEntity(entry.anilistId, PendingSyncEntity.SAVE, now))
        }
        for (id in plan.deletes) {
            val existing = libraryDao.get(id) ?: continue
            libraryDao.delete(id)
            if (loggedIn && existing.remoteId != null) {
                syncDao.upsert(PendingSyncEntity(id, PendingSyncEntity.DELETE, now, existing.remoteId))
            } else {
                syncDao.delete(id)
            }
        }
        if (loggedIn && plan.changed > 0) syncRequester.requestSync()
        return ImportResult(list.user.name, list.entries.size, plan.added, plan.updated, plan.deletes.size)
    }

    /** Runs [block], recording success or the error message for the settings screen. */
    private suspend fun <T> recorded(block: suspend () -> T): T {
        try {
            return block().also { if (it != SyncOutcome.NotLoggedIn) accounts.recordSuccess() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            accounts.recordFailure(describe(e))
            throw e
        }
    }

    private suspend fun push(): Int {
        var count = 0
        for (op in syncDao.pending()) {
            try {
                when (op.operation) {
                    PendingSyncEntity.SAVE -> {
                        val local = libraryDao.get(op.anilistId)
                        if (local != null) {
                            val remote = aniList.save(local.toModel())
                            // Keep local edits made while the request was in flight.
                            val latest = libraryDao.get(op.anilistId) ?: local
                            libraryDao.upsert(latest.copy(remoteId = remote.remoteId, everSynced = true))
                        }
                    }
                    PendingSyncEntity.DELETE -> op.remoteId?.let { aniList.delete(it) }
                }
                syncDao.complete(op.anilistId, op.createdAt)
                count++
            } catch (e: AniListAuthException) {
                throw e
            } catch (e: AniListRateLimitException) {
                throw e
            } catch (e: IOException) {
                syncDao.markFailed(op.anilistId, e.message)
                throw e
            }
        }
        return count
    }

    private suspend fun pull(userId: Int): Int {
        val remote = aniList.animeList(userId)
        catalog.cache(remote.map { it.anime })
        val remoteById = remote.associateBy { it.entry.anilistId }
        val locals = libraryDao.getAll().associateBy { it.anilistId }
        val pendingIds = syncDao.pendingIds().toSet()
        var changed = 0
        for (id in remoteById.keys + locals.keys) {
            val local = locals[id]
            val r = remoteById[id]
            when (SyncMerge.merge(local?.toModel(), r?.entry, id in pendingIds, local?.everSynced ?: false)) {
                is SyncMerge.Result.UseRemote -> {
                    libraryDao.upsert(LibraryEntryEntity.from(r!!.entry, r.remoteId, everSynced = true))
                    changed++
                }
                is SyncMerge.Result.KeepLocalAndPush -> if (id !in pendingIds) {
                    syncDao.upsert(PendingSyncEntity(id, PendingSyncEntity.SAVE, System.currentTimeMillis()))
                }
                SyncMerge.Result.DeleteLocal -> {
                    libraryDao.delete(id)
                    changed++
                }
                SyncMerge.Result.Unchanged -> if (local != null && r != null && (!local.everSynced || local.remoteId != r.remoteId)) {
                    libraryDao.upsert(local.copy(remoteId = r.remoteId, everSynced = true))
                }
            }
        }
        return changed
    }
}

/** A short, readable reason for a failed sync or import. */
fun describe(e: Throwable): String = when (e) {
    is AniListAuthException -> "AniList rejected the login. Log in again."
    is AniListRateLimitException -> "AniList is rate-limiting requests; it will retry in a minute"
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Couldn't reach AniList. Check the connection."
    else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
