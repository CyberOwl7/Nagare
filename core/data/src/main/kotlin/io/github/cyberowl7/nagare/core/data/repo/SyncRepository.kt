package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.anilist.AniListException
import io.github.cyberowl7.nagare.core.anilist.AniListRateLimitException
import io.github.cyberowl7.nagare.core.anilist.AnimeList
import io.github.cyberowl7.nagare.core.anilist.RemoteListEntry
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.backup.SafetyCopy
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.model.ListImport
import io.github.cyberowl7.nagare.core.model.SyncMerge
import androidx.room.withTransaction
import io.github.cyberowl7.nagare.core.model.attempt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncOutcome {
    data object NotLoggedIn : SyncOutcome

    /** [kept]: shows gone from AniList's list that stayed here, as there were suspiciously many of them. */
    data class Done(val pushed: Int, val pulled: Int, val kept: Int = 0) : SyncOutcome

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
    private val db: NagareDatabase,
    private val accounts: AccountStore,
    private val libraryDao: LibraryDao,
    private val syncDao: SyncDao,
    private val catalog: CatalogRepository,
    private val safetyCopy: SafetyCopy,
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
            if (account != null && !account.needsReauth && accounts.token() == null) {
                // Logged in, but the token expired (they last a year) or can't be decrypted any more: say so,
                // instead of quietly not syncing while the account still shows as logged in.
                accounts.markNeedsReauth()
                throw AniListAuthException("The AniList login expired")
            }
            if (account == null || account.needsReauth) {
                val followed = accounts.followedUser() ?: return@withLock SyncOutcome.NotLoggedIn
                return@withLock SyncOutcome.Imported(importLocked(followed, ListImport.Mode.MERGE, loggedIn = false))
            }
            try {
                val rejected = mutableSetOf<Int>()
                // Entries made before logging in wait for the pull: AniList may have them further along.
                var pushed = push(rejected, holdNeverSynced = true)
                val pulled = pull(account.userId)
                pushed += push(rejected, holdNeverSynced = false)
                SyncOutcome.Done(pushed, pulled.changed, pulled.kept)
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
    suspend fun importFrom(userName: String, mode: ListImport.Mode): ImportResult = recorded(isImport = true) {
        mutex.withLock {
            val account = accounts.account.first()
            importLocked(userName, mode, loggedIn = account != null && !account.needsReauth)
        }
    }

    /**
     * Downloads the logged-in account's AniList list. [ListImport.Mode.MERGE] is a normal sync; with
     * [ListImport.Mode.REPLACE] the library becomes an exact copy of AniList and unsynced local edits are dropped
     * (a [SafetyCopy] is made first).
     */
    suspend fun downloadFromAniList(mode: ListImport.Mode): ImportResult {
        if (mode == ListImport.Mode.MERGE) {
            // Checked first: logged out, sync() would import a followed public list instead.
            val account = accounts.account.first()
            if (account == null || account.needsReauth) throw AniListAuthException("Log in to AniList first")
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
                prepareReplace(remote)
                catalog.cache(remote.entries.map { it.anime })
                // One transaction: one commit, and observers see the finished library rather than each step.
                val plan = db.withTransaction {
                    val local = libraryDao.getAll().map { it.toModel() }.filter { it.anilistId !in remote.unread }
                    ListImport.plan(local, remote.entries.map { it.entry }, ListImport.Mode.REPLACE).also { plan ->
                        syncDao.clear()
                        plan.deletes.forEach { libraryDao.delete(it) }
                        // Every entry is now exactly AniList's, with its remote id.
                        remote.entries.forEach { libraryDao.upsert(LibraryEntryEntity.from(it.entry, it.remoteId, everSynced = true)) }
                    }
                }
                ImportResult(account.name, remote.entries.size, plan.added, plan.updated, plan.deletes.size)
            }
        }
    }

    /** Before the library becomes a copy of [list]: what's missing from an answer with holes in it would be removed. */
    private suspend fun prepareReplace(list: AnimeList) {
        if (!list.whole) throw IOException("AniList sent only part of the list, so nothing was replaced. Try again later.")
        attempt { safetyCopy.make() }.onFailure {
            throw IOException("Couldn't keep a copy of your library first, so nothing was replaced (${it.message})", it)
        }
    }

    private suspend fun importLocked(userName: String, mode: ListImport.Mode, loggedIn: Boolean): ImportResult {
        val (user, list) = aniList.animeListOf(userName)
        if (mode == ListImport.Mode.REPLACE) prepareReplace(list)
        catalog.cache(list.entries.map { it.anime })
        val now = System.currentTimeMillis()
        // One transaction: one commit, and observers see the finished library rather than each row.
        val plan = db.withTransaction {
            val local = libraryDao.getAll().filter { it.anilistId !in list.unread }.associateBy { it.anilistId }
            val plan = ListImport.plan(local.values.map { it.toModel() }, list.entries.map { it.entry }, mode)
            for (entry in plan.upserts) {
                libraryDao.saveKeepingSync(LibraryEntryEntity.from(entry, null, false))
                if (loggedIn) {
                    // As in LibraryRepository.save: a removal still waiting is what knows AniList's entry.
                    val remoteId = syncDao.get(entry.anilistId)?.remoteId
                    syncDao.upsert(PendingSyncEntity(entry.anilistId, PendingSyncEntity.SAVE, now, remoteId = remoteId))
                }
            }
            for (id in plan.deletes) {
                val existing = local[id] ?: continue
                libraryDao.delete(id)
                val remoteId = existing.remoteId ?: syncDao.get(id)?.remoteId
                if (loggedIn && remoteId != null) {
                    syncDao.upsert(PendingSyncEntity(id, PendingSyncEntity.DELETE, now, remoteId))
                } else {
                    syncDao.delete(id)
                }
            }
            plan
        }
        if (loggedIn && plan.changed > 0) syncRequester.requestSync()
        return ImportResult(user.name, list.entries.size, plan.added, plan.updated, plan.deletes.size)
    }

    /**
     * Before a login that isn't known to be the last one's account (there's none on record): what's marked as synced was
     * with whoever that was, on another phone maybe. It's merged with this account's list like after a first login.
     */
    suspend fun forgetLastAccount() = mutex.withLock {
        db.withTransaction {
            libraryDao.forgetRemote()
            syncDao.forgetRemote()
        }
    }

    /**
     * Logs out once any sync in progress is done, so it can't mark entries synced (for the old account) after
     * they were reset. The library stays; entries become never-synced, and a later login merges them.
     */
    suspend fun logout() = mutex.withLock {
        accounts.clear()
        syncDao.clear()
        libraryDao.forgetRemote()
    }

    /**
     * Runs [block], recording success or the error message for the settings screen. The notice about shows a sync kept
     * also makes the next sync keep them ([pull]), so importing someone's list ([isImport]) leaves it.
     */
    private suspend fun <T> recorded(isImport: Boolean = false, block: suspend () -> T): T {
        return attempt { block() }
            .onSuccess {
                if (it != SyncOutcome.NotLoggedIn) {
                    accounts.recordSuccess((it as? SyncOutcome.Done)?.keptNotice(), keepNotice = isImport || it is SyncOutcome.Imported)
                }
            }
            .getOrElse { e ->
                accounts.recordFailure(describe(e))
                throw e
            }
    }

    /**
     * Pushes the outbox, oldest first. [rejected] collects the entries AniList refused in this sync, so they're not
     * sent twice; with [holdNeverSynced], saves of entries that were never synced wait (see [SyncMerge]).
     */
    private suspend fun push(rejected: MutableSet<Int>, holdNeverSynced: Boolean): Int {
        var count = 0
        for (queued in syncDao.outbox()) {
            if (queued.anilistId in rejected) continue
            // Both as they are now, and from one moment: either may have changed while the ones before were sent.
            val (op, inLibrary) = db.withTransaction { syncDao.get(queued.anilistId) to libraryDao.get(queued.anilistId) }
            if (op == null) continue
            try {
                when (op.operation) {
                    PendingSyncEntity.SAVE -> {
                        // Changed off AniList since: what was waiting is sent, not the entry as it is now.
                        val local = op.waiting ?: inLibrary
                        if (local != null && holdNeverSynced && !local.everSynced && inLibrary?.everSynced != true) continue
                        if (local != null) {
                            val remote = aniList.save(local.toModel())
                            // Only the sync columns: local edits made while the request was in flight stay.
                            db.withTransaction {
                                val gone = libraryDao.markSynced(op.anilistId, remote.remoteId) == 0
                                // Removed while the save was in flight: remove it from AniList too, unless only here.
                                if (gone && syncDao.get(op.anilistId)?.keepsLocal != true) {
                                    val now = System.currentTimeMillis()
                                    syncDao.upsert(PendingSyncEntity(op.anilistId, PendingSyncEntity.DELETE, now, remote.remoteId))
                                }
                            }
                        }
                    }
                    PendingSyncEntity.DELETE -> op.remoteId?.let { aniList.delete(it) }
                    else -> continue // no longer to be sent
                }
                syncDao.complete(op.anilistId, op.createdAt)
                count++
            } catch (e: AniListAuthException) {
                throw e
            } catch (e: AniListRateLimitException) {
                throw e
            } catch (e: AniListException) {
                val status = e.status
                if (status == null || status >= 500) {
                    // AniList itself is having trouble: everything waits for the next try. Not a refusal, so not counted.
                    syncDao.noteError(op.anilistId, e.message)
                    throw e
                }
                // AniList refused this one change, and would every time: it mustn't hold up the rest of the outbox.
                rejected += op.anilistId
                val alreadyGone = op.operation == PendingSyncEntity.DELETE && status == 404
                if (alreadyGone || op.operation == PendingSyncEntity.DELETE && op.attempts + 1 >= MAX_ATTEMPTS) {
                    syncDao.complete(op.anilistId, op.createdAt)
                } else if (op.attempts + 1 >= MAX_ATTEMPTS) {
                    syncDao.giveUp(op, e.message)
                } else {
                    syncDao.markFailed(op.anilistId, e.message)
                }
            } catch (e: IOException) {
                syncDao.noteError(op.anilistId, e.message)
                throw e
            }
        }
        return count
    }

    private data class Pulled(val changed: Int, val kept: Int)

    private suspend fun pull(userId: Int): Pulled {
        val remote = aniList.animeList(userId)
        catalog.cache(remote.entries.map { it.anime })
        // Once shows were kept, they stay until the user decides, also when only a few of them are left.
        val keeping = accounts.syncStatus.first().notice != null
        // One transaction: a local edit can't land between the snapshot and the writes (and be overwritten), and the
        // library's observers re-query once instead of once per entry.
        return db.withTransaction { merge(remote, keeping) }
    }

    private suspend fun merge(remote: AnimeList, keeping: Boolean): Pulled {
        val remoteById = remote.entries.associateBy { it.entry.anilistId }
        val locals = libraryDao.getAll().associateBy { it.anilistId }
        val pending = syncDao.pending().associateBy { it.anilistId }
        var changed = 0
        val removed = mutableSetOf<Int>()
        for (id in remoteById.keys + locals.keys + pending.keys - remote.unread) {
            val local = locals[id]
            val r = remoteById[id]
            val op = pending[id]
            if (op?.keepsLocal == true) {
                keepLocal(op, local, r)
                continue
            }
            // A change AniList refused for good isn't a pending edit: the tracker's entry wins over it (clearing it).
            val edited = op != null && op.operation != PendingSyncEntity.REJECTED
            when (SyncMerge.merge(local?.toModel(), r?.entry, edited, local?.everSynced ?: false)) {
                is SyncMerge.Result.UseRemote -> {
                    libraryDao.upsert(LibraryEntryEntity.from(r!!.entry, r.remoteId, everSynced = true))
                    // An entry made before logging in that AniList had further along: its save is moot now.
                    op?.let { syncDao.complete(id, it.createdAt) }
                    changed++
                }
                // Not over a refused change either: it would be sent again on every sync.
                is SyncMerge.Result.KeepLocalAndPush -> if (op == null) {
                    syncDao.upsert(PendingSyncEntity(id, PendingSyncEntity.SAVE, System.currentTimeMillis()))
                }
                SyncMerge.Result.DeleteLocal -> removed += id
                SyncMerge.Result.Unchanged -> if (local != null && r != null && (!local.everSynced || local.remoteId != r.remoteId)) {
                    libraryDao.upsert(local.copy(remoteId = r.remoteId, everSynced = true))
                }
            }
        }
        // Missing from an answer with holes in it isn't removed.
        if (!remote.whole) return Pulled(changed, kept = if (keeping) removed.size else 0)
        if (keeping || SyncMerge.looksLikeLoss(removed.size, locals.values.count { it.everSynced }, trackerEmpty = remote.entries.isEmpty())) {
            return Pulled(changed, kept = removed.size)
        }
        for (id in removed) {
            libraryDao.delete(id)
            pending[id]?.let { syncDao.complete(id, it.createdAt) }
        }
        return Pulled(changed + removed.size, kept = 0)
    }

    /** A show with a change kept off AniList ([op]): both sides stay as they are, until they match again. */
    private suspend fun keepLocal(op: PendingSyncEntity, local: LibraryEntryEntity?, remote: RemoteListEntry?) {
        if (op.thenLocal) {
            // An earlier change is still to be sent. Only one made before logging in can be moot by now: merged with
            // AniList's entry like any other from then, which may be further along.
            val waiting = op.waiting?.takeIf { !it.everSynced && local?.everSynced != true }
            if (waiting == null || remote == null) return
            if (SyncMerge.merge(waiting.toModel(), remote.entry, true, false) is SyncMerge.Result.KeepLocalAndPush) return
            syncDao.complete(op.anilistId, op.createdAt) // now it's only marked as kept local
            return keepLocal(op.settled(), local, remote)
        }
        // Removed here only, and by now gone from AniList too.
        if (local == null && remote == null) return syncDao.complete(op.anilistId, op.createdAt)
        if (local == null || remote == null) return
        if (SyncMerge.sameContent(local.toModel(), remote.entry)) {
            libraryDao.upsert(local.copy(remoteId = remote.remoteId, everSynced = true))
            syncDao.complete(op.anilistId, op.createdAt)
        } else if (local.remoteId != remote.remoteId) {
            // So that removing it later, on AniList too, finds the entry there.
            libraryDao.upsert(local.copy(remoteId = remote.remoteId))
        }
    }
}

/** How many syncs AniList may refuse one change before it's dropped from the outbox. */
private const val MAX_ATTEMPTS = 5

/** What a sync did, in a line for a message. */
fun SyncOutcome.message(): String = when (this) {
    is SyncOutcome.Done -> keptNotice() ?: "Synced: $pushed sent, $pulled updated from AniList"
    is SyncOutcome.Imported -> result.message()
    SyncOutcome.NotLoggedIn -> "Log in to AniList first"
}

/** What to know about shows a sync didn't remove; null when there are none. */
fun SyncOutcome.Done.keptNotice(): String? = if (kept == 0) null else
    (if (kept == 1) "1 show in your library isn't" else "$kept shows in your library aren't") + " on your AniList list any more. Many went " +
        "at once, which can be a mistake, so Nagare kept them. To remove them here too, use Download list and Replace. To put " +
        "them back on AniList, log out and in again."

/** What an import or download changed, in a line for a message. */
fun ImportResult.message(): String = when {
    changed == 0 -> "$total shows from $userName; your library already matched"
    else -> listOfNotNull(
        "$added added".takeIf { added > 0 },
        "$updated updated".takeIf { updated > 0 },
        "$removed removed".takeIf { removed > 0 },
    ).joinToString(", ", prefix = "From $userName: ")
}

/** A short, readable reason for a failed sync or import. */
fun describe(e: Throwable): String = when (e) {
    is AniListAuthException -> "AniList rejected the login. Log in again."
    is AniListRateLimitException -> "AniList is rate-limiting requests; it will retry in a minute"
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Couldn't reach AniList. Check the connection."
    else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
