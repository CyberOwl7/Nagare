package io.github.cyberowl7.nagare.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimeDao {
    @Query("SELECT * FROM anime WHERE id = :id")
    suspend fun get(id: Int): AnimeEntity?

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

    @Query("UPDATE anime SET kitsuId = :kitsuId, imdbId = :imdbId, tvdbId = :tvdbId, malId = COALESCE(:malId, malId), mappingFetchedAt = :fetchedAt WHERE id = :id")
    suspend fun updateMapping(id: Int, kitsuId: Int?, imdbId: String?, tvdbId: Int?, malId: Int?, fetchedAt: Long)

    /** Keeps known artwork when an answer has none. */
    @Query("UPDATE anime SET logoUrl = COALESCE(:logoUrl, logoUrl), fanartUrl = COALESCE(:fanartUrl, fanartUrl) WHERE id = :id")
    suspend fun updateArt(id: Int, logoUrl: String?, fanartUrl: String?)
}

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes WHERE anilistId = :anilistId ORDER BY number")
    suspend fun forAnime(anilistId: Int): List<EpisodeEntity>

    @Query("SELECT thumbnailUrl FROM episodes WHERE anilistId = :anilistId AND number = :number")
    suspend fun thumbnail(anilistId: Int, number: Int): String?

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

    @Upsert
    suspend fun upsert(progress: EpisodeProgressEntity)

    @Query("DELETE FROM episode_progress WHERE anilistId = :anilistId")
    suspend fun deleteForAnime(anilistId: Int)

    @Query("DELETE FROM episode_progress")
    suspend fun deleteAll()
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM pending_sync ORDER BY createdAt")
    suspend fun pending(): List<PendingSyncEntity>

    @Query("SELECT COUNT(*) FROM pending_sync WHERE operation != '${PendingSyncEntity.REJECTED}'")
    fun observeCount(): Flow<Int>

    @Query("SELECT anilistId FROM pending_sync")
    suspend fun pendingIds(): List<Int>

    @Upsert
    suspend fun upsert(op: PendingSyncEntity)

    @Query("DELETE FROM pending_sync WHERE anilistId = :anilistId AND createdAt = :createdAt")
    suspend fun complete(anilistId: Int, createdAt: Long)

    @Query("UPDATE pending_sync SET attempts = attempts + 1, lastError = :error WHERE anilistId = :anilistId")
    suspend fun markFailed(anilistId: Int, error: String?)

    /** Records [error] for a change that failed for now (AniList or the connection down); not counted as a refusal. */
    @Query("UPDATE pending_sync SET lastError = :error WHERE anilistId = :anilistId")
    suspend fun noteError(anilistId: Int, error: String?)

    @Query("DELETE FROM pending_sync WHERE anilistId = :anilistId")
    suspend fun delete(anilistId: Int)

    @Query("DELETE FROM pending_sync")
    suspend fun clear()
}

@Dao
interface AddonDao {
    @Query("SELECT * FROM addons ORDER BY position")
    fun observeAll(): Flow<List<AddonEntity>>

    @Query("SELECT * FROM addons ORDER BY position")
    suspend fun getAll(): List<AddonEntity>

    @Upsert
    suspend fun upsert(addon: AddonEntity)

    @Upsert
    suspend fun upsertAll(addons: List<AddonEntity>)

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
    suspend fun insert(event: WatchEventEntity): Long

    @Transaction
    @Query("SELECT * FROM watch_events ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WatchEventRow>>

    /** The latest event of [type] for an episode, to record an episode's start once per playback. */
    @Query("SELECT * FROM watch_events WHERE anilistId = :anilistId AND episode = :episode AND type = :type ORDER BY at DESC LIMIT 1")
    suspend fun latest(anilistId: Int, episode: Int, type: String): WatchEventEntity?

    @Query("DELETE FROM watch_events")
    suspend fun deleteAll()
}
