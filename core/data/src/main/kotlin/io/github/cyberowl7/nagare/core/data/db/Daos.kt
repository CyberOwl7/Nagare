package io.github.cyberowl7.nagare.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.cyberowl7.nagare.core.model.Anime
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimeDao {
    @Query("SELECT * FROM anime WHERE id = :id")
    suspend fun get(id: Int): AnimeEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM anime WHERE id = :id)")
    suspend fun exists(id: Int): Boolean

    @Query("SELECT * FROM anime WHERE id = :id")
    fun observe(id: Int): Flow<AnimeEntity?>

    @Query("SELECT * FROM anime WHERE id IN (:ids)")
    suspend fun getChunk(ids: List<Int>): List<AnimeEntity>

    /** The cached shows among [ids], any number of them: SQLite allows only 999 bound parameters on Android 8 to 11. */
    suspend fun getAll(ids: Collection<Int>): List<AnimeEntity> = ids.distinct().chunked(500).flatMap { getChunk(it) }

    /** Every cached show (the library and whatever was opened), for searching without the network. */
    @Query("SELECT * FROM anime")
    suspend fun all(): List<AnimeEntity>

    @Upsert
    suspend fun upsert(entities: List<AnimeEntity>)

    /**
     * Caches [items], skipping rows that would only get a new updatedAt (every write re-runs each query joined to
     * the anime table). One transaction: the mapping and artwork that [updateMapping] writes
     * meanwhile (the show page asks for details and episode metadata at once) aren't overwritten with what was read.
     */
    @Transaction
    suspend fun cache(items: List<Anime>, now: Long) {
        val existing = getAll(items.map { it.id }).associateBy { it.id }
        val changed = items.map { AnimeEntity.from(it, existing[it.id], now) }
            .filter { new -> existing[new.id]?.copy(updatedAt = now) != new }
        if (changed.isNotEmpty()) upsert(changed)
    }

    /** Keeps the known MAL id and artwork when an answer has none. */
    @Query(
        "UPDATE anime SET kitsuId = :kitsuId, imdbId = :imdbId, tvdbId = :tvdbId, malId = COALESCE(:malId, malId), " +
            "logoUrl = COALESCE(:logoUrl, logoUrl), fanartUrl = COALESCE(:fanartUrl, fanartUrl), mappingFetchedAt = :fetchedAt WHERE id = :id",
    )
    suspend fun updateMapping(id: Int, kitsuId: Int?, imdbId: String?, tvdbId: Int?, malId: Int?, logoUrl: String?, fanartUrl: String?, fetchedAt: Long)
}

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes WHERE anilistId = :anilistId ORDER BY number")
    suspend fun forAnime(anilistId: Int): List<EpisodeEntity>

    /** Cached thumbnails of episodes [numbers] of the shows [ids] (a superset; [thumbnails] picks one per show). */
    @Query("SELECT anilistId, number, thumbnailUrl FROM episodes WHERE anilistId IN (:ids) AND number IN (:numbers) AND thumbnailUrl IS NOT NULL")
    suspend fun thumbnailChunk(ids: List<Int>, numbers: List<Int>): List<EpisodeThumbnailRow>

    /**
     * [episodes]' thumbnails (anime id to episode number), by anime id, in one query per 400 shows (SQLite before
     * 3.32 allows 999 variables, and each chunk passes up to 800).
     */
    suspend fun thumbnails(episodes: Map<Int, Int>): Map<Int, String> =
        episodes.entries.chunked(400).flatMap { chunk -> thumbnailChunk(chunk.map { it.key }, chunk.map { it.value }.distinct()) }
            .filter { episodes[it.anilistId] == it.number }
            .associate { it.anilistId to it.thumbnailUrl }

    @Query("DELETE FROM episodes WHERE anilistId = :anilistId")
    suspend fun deleteForAnime(anilistId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(episodes: List<EpisodeEntity>)

    @Transaction
    suspend fun replace(anilistId: Int, episodes: List<EpisodeEntity>) {
        deleteForAnime(anilistId)
        insert(episodes)
    }
}

data class EpisodeThumbnailRow(val anilistId: Int, val number: Int, val thumbnailUrl: String)

data class LibraryStatusRow(val anilistId: Int, val status: String)

data class LibraryRow(
    @androidx.room.Embedded val entry: LibraryEntryEntity,
    @androidx.room.Relation(parentColumn = "anilistId", entityColumn = "id") val anime: AnimeEntity?,
)

@Dao
interface LibraryDao {
    /** After logging out: every entry is never-synced again, so a later login merges instead of deleting. */
    @Query("UPDATE library SET remoteId = NULL, everSynced = 0")
    suspend fun forgetRemote()

    /** Records that [anilistId] is on the tracker as [remoteId], leaving its list fields alone; the rows changed. */
    @Query("UPDATE library SET remoteId = :remoteId, everSynced = 1 WHERE anilistId = :anilistId")
    suspend fun markSynced(anilistId: Int, remoteId: Long?): Int

    /**
     * Saves [entry]'s list fields and keeps the sync columns the row has now. One transaction: a sync's pull may be
     * setting them at the same moment, and a read before its commit would write them back as they were.
     */
    @Transaction
    suspend fun saveKeepingSync(entry: LibraryEntryEntity) {
        val existing = get(entry.anilistId)
        upsert(entry.copy(remoteId = existing?.remoteId, everSynced = existing?.everSynced ?: false))
    }

    @Transaction
    @Query("SELECT * FROM library ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LibraryRow>>

    /** Just each show's list, without its anime row: doesn't re-run when only the anime table changes. */
    @Query("SELECT anilistId, status FROM library")
    fun observeStatuses(): Flow<List<LibraryStatusRow>>

    @Query("SELECT * FROM library WHERE anilistId = :id")
    fun observe(id: Int): Flow<LibraryEntryEntity?>

    @Query("SELECT * FROM library WHERE anilistId = :id")
    suspend fun get(id: Int): LibraryEntryEntity?

    @Query("SELECT * FROM library")
    suspend fun getAll(): List<LibraryEntryEntity>

    @Upsert
    suspend fun upsert(entry: LibraryEntryEntity)

    @Query("DELETE FROM library WHERE anilistId = :id")
    suspend fun delete(id: Int)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM episode_progress WHERE anilistId = :anilistId ORDER BY episode")
    fun observeForAnime(anilistId: Int): Flow<List<EpisodeProgressEntity>>

    @Query("SELECT * FROM episode_progress WHERE anilistId = :anilistId AND episode = :episode")
    suspend fun get(anilistId: Int, episode: Int): EpisodeProgressEntity?

    /** The most recent playback per anime, newest first. */
    @Query(
        "SELECT p.* FROM episode_progress p JOIN (SELECT anilistId, MAX(updatedAt) AS m FROM episode_progress " +
            "GROUP BY anilistId) latest ON p.anilistId = latest.anilistId AND p.updatedAt = latest.m " +
            "ORDER BY p.updatedAt DESC LIMIT :limit",
    )
    fun observeLatestPerAnime(limit: Int = 30): Flow<List<EpisodeProgressEntity>>

    /** Recent watch history, newest first (the Activity tab's timeline). */
    @Query("SELECT * FROM episode_progress ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 1000): Flow<List<EpisodeProgressEntity>>

    /** Every episode's progress, for History's numbers. */
    @Query("SELECT * FROM episode_progress")
    fun observeAll(): Flow<List<EpisodeProgressEntity>>

    @Upsert
    suspend fun upsert(progress: EpisodeProgressEntity)

    @Upsert
    suspend fun upsertAll(progress: List<EpisodeProgressEntity>)

    @Query("DELETE FROM episode_progress WHERE anilistId = :anilistId")
    suspend fun deleteForAnime(anilistId: Int)

    @Query("DELETE FROM episode_progress")
    suspend fun deleteAll()
}

@Dao
interface SyncDao {
    /** Every show with something that sets it apart from the tracker, also what's never pushed. */
    @Query("SELECT * FROM pending_sync ORDER BY createdAt")
    suspend fun pending(): List<PendingSyncEntity>

    /** The changes to push, oldest first. */
    @Query("SELECT * FROM pending_sync WHERE ${PendingSyncEntity.TO_PUSH} ORDER BY createdAt")
    suspend fun outbox(): List<PendingSyncEntity>

    @Query("SELECT COUNT(*) FROM pending_sync WHERE ${PendingSyncEntity.TO_PUSH}")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(op: PendingSyncEntity)

    @Query("SELECT * FROM pending_sync WHERE anilistId = :anilistId")
    suspend fun get(anilistId: Int): PendingSyncEntity?

    /**
     * Marks a show as changed off the tracker. A change still waiting to be sent stays, as [before]: the library entry
     * until now.
     */
    @Transaction
    suspend fun keepLocal(anilistId: Int, before: LibraryEntryEntity?, now: Long) {
        val op = get(anilistId)
        when {
            op?.keepsLocal == true -> Unit
            op?.operation == PendingSyncEntity.SAVE && before != null -> upsert(op.copy(thenLocal = true, waiting = before))
            op?.operation == PendingSyncEntity.DELETE -> upsert(op.copy(thenLocal = true))
            else -> upsert(PendingSyncEntity(anilistId, PendingSyncEntity.LOCAL, now))
        }
    }

    /** The change made at [createdAt] is done with, unless a later one replaced it. A show changed off the tracker since stays marked. */
    @Transaction
    suspend fun complete(anilistId: Int, createdAt: Long) {
        val op = get(anilistId)?.takeIf { it.createdAt == createdAt } ?: return
        if (op.thenLocal) upsert(op.settled()) else delete(anilistId)
    }

    /** The tracker refused [op] for good: it's sent again only once the entry is edited again (the edit replaces the row). */
    @Transaction
    suspend fun giveUp(op: PendingSyncEntity, error: String?) {
        val now = get(op.anilistId)?.takeIf { it.createdAt == op.createdAt } ?: return
        upsert(if (now.thenLocal) now.settled() else now.copy(operation = PendingSyncEntity.REJECTED, attempts = now.attempts + 1, lastError = error))
    }

    @Query("UPDATE pending_sync SET attempts = attempts + 1, lastError = :error WHERE anilistId = :anilistId")
    suspend fun markFailed(anilistId: Int, error: String?)

    /** Records [error] for a change that failed for now (AniList or the connection down); not counted as a refusal. */
    @Query("UPDATE pending_sync SET lastError = :error WHERE anilistId = :anilistId")
    suspend fun noteError(anilistId: Int, error: String?)

    @Query("DELETE FROM pending_sync WHERE anilistId = :anilistId")
    suspend fun delete(anilistId: Int)

    @Query("DELETE FROM pending_sync")
    suspend fun clear()

    /** Queues the entry to be saved on the tracker. A removal still waiting is what knows the tracker's entry. */
    @Transaction
    suspend fun queueSave(anilistId: Int, now: Long) =
        upsert(PendingSyncEntity(anilistId, PendingSyncEntity.SAVE, now, remoteId = get(anilistId)?.remoteId))

    /**
     * Queues the removal of the tracker's entry: [remoteId], or the one a removal still waiting knows (removed and added
     * again with neither sent yet). False when it never reached the tracker, so that there's nothing to undo there.
     */
    @Transaction
    suspend fun queueDelete(anilistId: Int, remoteId: Long?, now: Long): Boolean {
        val known = remoteId ?: get(anilistId)?.remoteId
        if (known != null) upsert(PendingSyncEntity(anilistId, PendingSyncEntity.DELETE, now, known)) else delete(anilistId)
        return known != null
    }

    /**
     * After [LibraryDao.forgetRemote]: makes this fit for another account's list, or for a later state of the same one.
     * A change waiting is merged like the entries, a removal waiting is dropped (at worst the show comes back from the
     * tracker), as is what another account refused; what was changed off the tracker stays marked so.
     */
    @Transaction
    suspend fun forgetRemote() {
        forgetWaitingRemote()
        settleRemovedOffTracker()
        dropUnsent()
        forgetRemoteIds()
    }

    @Query("UPDATE pending_sync SET waiting_everSynced = 0, waiting_remoteId = NULL WHERE waiting_everSynced IS NOT NULL")
    suspend fun forgetWaitingRemote()

    @Query("UPDATE pending_sync SET operation = '${PendingSyncEntity.LOCAL}', thenLocal = 0 WHERE operation = '${PendingSyncEntity.DELETE}' AND thenLocal = 1")
    suspend fun settleRemovedOffTracker()

    @Query("DELETE FROM pending_sync WHERE operation IN ('${PendingSyncEntity.DELETE}', '${PendingSyncEntity.REJECTED}')")
    suspend fun dropUnsent()

    @Query("UPDATE pending_sync SET remoteId = NULL")
    suspend fun forgetRemoteIds()
}

@Dao
interface AddonDao {
    @Query("SELECT * FROM addons ORDER BY position")
    fun observeAll(): Flow<List<AddonEntity>>

    @Query("SELECT * FROM addons ORDER BY position")
    suspend fun getAll(): List<AddonEntity>

    @Query("SELECT * FROM addons WHERE transportUrl = :transportUrl")
    suspend fun get(transportUrl: String): AddonEntity?

    @Upsert
    suspend fun upsert(addon: AddonEntity)

    /** Installs [addon] at the end, or updates the one there is, which keeps its place and its switch. */
    @Transaction
    suspend fun install(addon: AddonEntity) {
        if (!update(addon)) upsert(addon.copy(enabled = true, position = nextPosition()))
    }

    /** Updates what an addon says of itself, unless it was removed (false); its place and its switch stay as they are now. */
    @Transaction
    suspend fun update(addon: AddonEntity): Boolean {
        val now = get(addon.transportUrl) ?: return false
        upsert(addon.copy(enabled = now.enabled, position = now.position))
        return true
    }

    @Query("UPDATE addons SET enabled = :enabled WHERE transportUrl = :transportUrl")
    suspend fun setEnabled(transportUrl: String, enabled: Boolean)

    @Query("UPDATE addons SET position = :position WHERE transportUrl = :transportUrl")
    suspend fun setPosition(transportUrl: String, position: Int)

    /** Moves an addon [delta] places down (up when negative); past either end, nothing happens. */
    @Transaction
    suspend fun move(transportUrl: String, delta: Int) {
        val urls = getAll().map { it.transportUrl }.toMutableList()
        val from = urls.indexOf(transportUrl)
        val to = from + delta
        if (from < 0 || to !in urls.indices) return
        urls.add(to, urls.removeAt(from))
        urls.forEachIndexed { i, url -> setPosition(url, i) }
    }

    @Query("DELETE FROM addons WHERE transportUrl = :transportUrl")
    suspend fun delete(transportUrl: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM addons")
    suspend fun nextPosition(): Int
}

data class WatchEventRow(
    @androidx.room.Embedded val event: WatchEventEntity,
    @androidx.room.Relation(parentColumn = "anilistId", entityColumn = "id") val anime: AnimeEntity?,
)

@Dao
interface WatchEventDao {
    @androidx.room.Insert
    suspend fun insertAll(events: List<WatchEventEntity>)

    @Transaction
    @Query("SELECT * FROM watch_events ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WatchEventRow>>

    /** The latest event of [type] for an episode, to record an episode's start once per playback. */
    @Query("SELECT * FROM watch_events WHERE anilistId = :anilistId AND episode = :episode AND type = :type ORDER BY at DESC LIMIT 1")
    suspend fun latest(anilistId: Int, episode: Int, type: String): WatchEventEntity?

    @Query("DELETE FROM watch_events")
    suspend fun deleteAll()
}
