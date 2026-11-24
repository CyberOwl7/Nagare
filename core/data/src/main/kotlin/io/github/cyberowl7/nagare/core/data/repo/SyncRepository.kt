package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.anilist.AniListRateLimitException
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.model.SyncMerge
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
) {
    private val mutex = Mutex()

    val pendingCount: Flow<Int> = syncDao.observeCount()

    suspend fun sync(): SyncOutcome = mutex.withLock {
        val account = accounts.account.first()
        if (account == null || account.needsReauth || accounts.token() == null) return SyncOutcome.NotLoggedIn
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
