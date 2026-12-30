package io.github.cyberowl7.nagare.core.data.repo

import androidx.room.withTransaction
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.ProgressRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A row in the library screen. */
data class LibraryItem(val entry: LibraryEntry, val anime: Anime?)

/** Receives list changes that should reach the tracker. Implemented by the sync scheduler. */
fun interface SyncRequester {
    fun requestSync()
}

/**
 * The local library and watch history. Every list change is written locally first and queued for the
 * tracker, so it works offline and syncs later.
 */
@Singleton
class LibraryRepository @Inject constructor(
    private val db: NagareDatabase,
    private val libraryDao: LibraryDao,
    private val progressDao: ProgressDao,
    private val animeDao: AnimeDao,
    private val syncDao: SyncDao,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
    private val history: HistoryRepository,
    private val syncRequester: SyncRequester,
) {
    val library: Flow<List<LibraryItem>> = libraryDao.observeAll().map { rows ->
        rows.map { LibraryItem(it.entry.toModel(), it.anime?.toModel()) }
    }.flowOn(Dispatchers.Default) // Discover reads it on the main thread, and a list can hold a thousand shows

    /** Each listed show's status, by AniList id; lighter than [library] when only membership or status matters. */
    val statuses: Flow<Map<Int, ListStatus>> = libraryDao.observeStatuses().map { rows ->
        rows.associate { it.anilistId to (ListStatus.parse(it.status) ?: ListStatus.CURRENT) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default) // Any write to the list runs the query again, a new progress too.

    fun entry(anilistId: Int): Flow<LibraryEntry?> = libraryDao.observe(anilistId).map { it?.toModel() }

    fun episodeProgress(anilistId: Int): Flow<Map<Int, EpisodeProgress>> =
        progressDao.observeForAnime(anilistId).map { list -> list.associate { it.episode to it.toModel() } }

    suspend fun progressFor(anilistId: Int, episode: Int): EpisodeProgress? = progressDao.get(anilistId, episode)?.toModel()

    suspend fun lastStreamKey(anilistId: Int, episode: Int): String? = progressDao.get(anilistId, episode)?.streamKey

    /**
     * Makes [streamKey] the stream offered first for the episode (auto-pick prefers it), e.g. the one downloaded in
     * the background, without touching its position or watched mark.
     */
    suspend fun rememberStream(anilistId: Int, episode: Int, streamKey: String) = playbackMutex.withLock {
        val existing = progressDao.get(anilistId, episode)
        progressDao.upsert(
            existing?.copy(streamKey = streamKey)
                ?: EpisodeProgressEntity(anilistId, episode, positionMs = 0, durationMs = 0, watched = false, updatedAt = 0, streamKey = streamKey),
        )
    }

    /** One save at a time: each reads the row it writes, and the player saves often. */
    private val playbackMutex = Mutex()

    /**
     * Records playback position; finishing an episode advances the list entry. Returns true if just finished.
     * [at] is when the position was taken: a save that arrives after a newer one is dropped. [completionShare] is how
     * much of it counts as finishing ([ProgressRules.completionShare]); null for the user's threshold.
     */
    suspend fun savePlayback(
        anime: Anime,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
        streamKey: String?,
        at: Long = System.currentTimeMillis(),
        completionShare: Float? = null,
    ): Boolean = playbackMutex.withLock {
        val threshold = completionShare ?: settings.current().completionThreshold
        val existing = progressDao.get(anime.id, episode)
        // Later than now: saved while the phone's clock was wrong. It would block every save until then.
        if (existing != null && existing.updatedAt > at && existing.updatedAt <= System.currentTimeMillis()) return@withLock false
        val finishedNow = ProgressRules.isFinished(positionMs, durationMs, threshold)
        val watched = finishedNow || existing?.watched == true
        // Only when missing: called every few seconds while playing, and each upsert of the anime row makes the library
        // and Activity queries run again.
        if (!animeDao.exists(anime.id)) catalog.cache(listOf(anime))
        progressDao.upsert(
            EpisodeProgressEntity(
                anilistId = anime.id,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                watched = watched,
                updatedAt = at,
                streamKey = streamKey ?: existing?.streamKey,
                completionShare = completionShare,
            ),
        )
        // Crossing the threshold in this sitting (also on a rewatch): History counts it once. An episode that isn't
        // watched yet never did, even from past it (it was left before its ending).
        val wasPast = existing?.watched == true && ProgressRules.isFinished(existing.positionMs, existing.durationMs, threshold)
        if (finishedNow && !wasPast) {
            history.record(anime, WatchEventType.COUNTED, episode, "at ${(threshold * 100).toInt()} %")
        }
        // Also for an episode watched before: a rewatch (REPEATING) moves on from its own progress. Nothing changes
        // when the list is already past this episode.
        if (finishedNow) onEpisodeFinished(anime, episode)
        finishedNow && existing?.watched != true
    }

    /**
     * Applies marks made by hand in the episode list ([marks]: episode to watched) as one change: one save of the list
     * entry and one sync, however many episodes. [sync] false keeps it off AniList. Runs to its end even when the
     * caller is cancelled (the page closed right after Save), so the episodes and the list never disagree.
     */
    suspend fun mark(anime: Anime, marks: Map<Int, Boolean>, sync: Boolean = true) = withContext(NonCancellable) {
        if (marks.isEmpty()) return@withContext
        catalog.cache(listOf(anime))
        playbackMutex.withLock {
            val now = System.currentTimeMillis()
            val rows = progressDao.observeForAnime(anime.id).first().associateBy { it.episode }
            progressDao.upsertAll(
                marks.mapNotNull { (episode, watched) ->
                    val row = rows[episode]
                    when {
                        !watched -> row?.copy(watched = false, positionMs = 0, updatedAt = now)
                        row != null -> row.copy(watched = true, updatedAt = now)
                        else -> EpisodeProgressEntity(anime.id, episode, positionMs = 0, durationMs = 0, watched = true, updatedAt = now, streamKey = null)
                    }
                },
            )
            val (watched, unwatched) = marks.keys.sorted().filter { (rows[it]?.watched == true) != marks[it] }.partition { marks[it] == true }
            history.recordAll(anime, WatchEventType.MARKED_WATCHED, watched, synced = sync)
            history.recordAll(anime, WatchEventType.MARKED_UNWATCHED, unwatched, synced = sync)
            val current = libraryDao.get(anime.id)?.toModel()
            val updated = ProgressRules.afterMarks(current, anime.id, marks, anime.length, now) ?: return@withLock
            save(updated, sync)
            recordIfCompleted(anime, current, updated, sync)
        }
    }

    private suspend fun onEpisodeFinished(anime: Anime, episode: Int) {
        val current = libraryDao.get(anime.id)?.toModel()
        val updated = ProgressRules.afterEpisodeFinished(current, anime.id, episode, anime.length, System.currentTimeMillis())
            ?: return
        save(updated)
        recordIfCompleted(anime, current, updated)
    }

    private suspend fun recordIfCompleted(anime: Anime, before: LibraryEntry?, after: LibraryEntry, sync: Boolean = true) {
        if (after.status != ListStatus.COMPLETED || before?.status == ListStatus.COMPLETED) return
        history.record(anime, WatchEventType.SEASON_FINISHED, after.progress, anime.length?.let { if (it == 1) "1 episode" else "$it episodes" }, synced = sync)
    }

    /** How many episodes the show has, when that's known. */
    private val Anime.length: Int? get() = episodes ?: if (isMovie) 1 else null

    /** Sets the list status ([sync] false: only in Nagare's library, not sent to AniList). */
    suspend fun setStatus(anime: Anime, status: ListStatus, sync: Boolean = true) {
        catalog.cache(listOf(anime))
        val current = libraryDao.get(anime.id)?.toModel()
        val progress = when {
            status == ListStatus.COMPLETED && anime.episodes != null -> anime.episodes
            // A rewatch starts over: left at the end, no finished episode would move it on.
            status == ListStatus.REPEATING && current?.status == ListStatus.COMPLETED -> 0
            else -> current?.progress ?: 0
        }
        save(LibraryEntry(anime.id, status, progress ?: 0, current?.score, System.currentTimeMillis()), sync)
        if (current?.status != status) {
            history.record(anime, if (current == null) WatchEventType.ADDED else WatchEventType.STATUS, detail = status.name, synced = sync)
        }
    }

    suspend fun setProgress(anime: Anime, progress: Int, sync: Boolean = true) {
        catalog.cache(listOf(anime))
        val current = libraryDao.get(anime.id)?.toModel()
        save(ProgressRules.withProgress(current, anime.id, progress, anime.episodes, System.currentTimeMillis()), sync)
    }

    /**
     * Sets the user's own score for a show in the library, out of 10 (AniList's POINT_10_DECIMAL); null clears it. A
     * cleared score is kept as 0 until synced, so AniList clears it too (scoreRaw 0); AniList then reports none. An
     * entry AniList doesn't have from here yet clears to none: a 0 pushed at a later login would wipe a score set on
     * the website.
     */
    suspend fun setScore(anime: Anime, score: Double?, sync: Boolean = true) {
        val entity = libraryDao.get(anime.id) ?: return
        val current = entity.toModel()
        val value = score?.coerceIn(MIN_SCORE, 10.0) ?: when {
            current.rating == null -> return
            sync && entity.remoteId != null -> 0.0
            else -> null
        }
        if (value == current.score) return
        save(current.copy(score = value, updatedAt = System.currentTimeMillis()), sync)
    }

    suspend fun remove(anilistId: Int, sync: Boolean = true) {
        val now = System.currentTimeMillis()
        val toSend = db.withTransaction {
            val existing = libraryDao.get(anilistId) ?: return@withTransaction null
            libraryDao.delete(anilistId)
            if (!sync) {
                syncDao.keepLocal(anilistId, existing, now) // the next sync mustn't bring it back
                return@withTransaction false
            }
            // Removed and added again with neither sent yet: the tracker's entry is known only from that removal.
            val remoteId = existing.remoteId ?: syncDao.get(anilistId)?.remoteId
            if (remoteId != null) {
                syncDao.upsert(PendingSyncEntity(anilistId, PendingSyncEntity.DELETE, now, remoteId))
            } else {
                syncDao.delete(anilistId) // never reached the tracker: nothing to undo there
            }
            remoteId != null
        } ?: return
        catalog.cached(anilistId)?.let { history.record(it, WatchEventType.REMOVED, synced = sync) }
        if (toSend) syncRequester.requestSync()
    }

    /** Deletes local playback history (not the list). */
    suspend fun clearHistory() = progressDao.deleteAll()

    /**
     * Saves [entry] and queues it for the tracker. With [sync] false it's kept off the tracker instead, and the
     * tracker's entry from replacing it, until a change that syncs carries the entry as it is then; a change that was
     * still waiting to be sent is sent all the same. One transaction, so a sync never sees one without the other.
     */
    private suspend fun save(entry: LibraryEntry, sync: Boolean = true) {
        val id = entry.anilistId
        val now = System.currentTimeMillis()
        db.withTransaction {
            if (sync) {
                syncDao.upsert(PendingSyncEntity(id, PendingSyncEntity.SAVE, now, remoteId = syncDao.get(id)?.remoteId))
            } else {
                syncDao.keepLocal(id, libraryDao.get(id), now)
            }
            libraryDao.saveKeepingSync(LibraryEntryEntity.from(entry, null, false))
        }
        if (sync) syncRequester.requestSync()
    }

    private companion object {
        /** The lowest score that counts as one; 0 means cleared. */
        const val MIN_SCORE = 0.1
    }
}
