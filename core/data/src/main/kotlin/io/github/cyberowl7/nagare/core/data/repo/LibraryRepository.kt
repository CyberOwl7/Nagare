package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.LibraryEntryEntity
import io.github.cyberowl7.nagare.core.data.db.PendingSyncEntity
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.ProgressRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    }

    /** Each listed show's status, by AniList id; lighter than [library] when only membership or status matters. */
    val statuses: Flow<Map<Int, ListStatus>> = libraryDao.observeStatuses().map { rows ->
        rows.associate { it.anilistId to (ListStatus.parse(it.status) ?: ListStatus.CURRENT) }
    }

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
     * [at] is when the position was taken: a save that arrives after a newer one is dropped.
     */
    suspend fun savePlayback(
        anime: Anime,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
        streamKey: String?,
        at: Long = System.currentTimeMillis(),
    ): Boolean = playbackMutex.withLock {
        val threshold = settings.current().completionThreshold
        val existing = progressDao.get(anime.id, episode)
        if (existing != null && existing.updatedAt > at) return@withLock false
        val finishedNow = ProgressRules.isFinished(positionMs, durationMs, threshold)
        val watched = finishedNow || existing?.watched == true
        // Only when missing: called every few seconds while playing, and each upsert of the anime row makes the library
        // and Activity queries run again.
        if (catalog.cached(anime.id) == null) catalog.cache(listOf(anime))
        progressDao.upsert(
            EpisodeProgressEntity(
                anilistId = anime.id,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                watched = watched,
                updatedAt = at,
                streamKey = streamKey ?: existing?.streamKey,
            ),
        )
        // Crossing the threshold in this sitting (also on a rewatch): History counts it once.
        val wasPast = existing != null && ProgressRules.isFinished(existing.positionMs, existing.durationMs, threshold)
        if (finishedNow && !wasPast) {
            history.record(anime, WatchEventType.COUNTED, episode, "at ${(threshold * 100).toInt()} %")
        }
        // Also for an episode watched before: a rewatch (REPEATING) moves on from its own progress. Nothing changes
        // when the list is already past this episode.
        if (finishedNow) onEpisodeFinished(anime, episode)
        finishedNow && existing?.watched != true
    }

    /** Marks [episode] watched by hand (from the episode list); [sync] false keeps it off AniList. */
    suspend fun markWatched(anime: Anime, episode: Int, sync: Boolean = true) {
        catalog.cache(listOf(anime))
        val existing = playbackMutex.withLock {
            val row = progressDao.get(anime.id, episode)
            progressDao.upsert(
                EpisodeProgressEntity(
                    anilistId = anime.id,
                    episode = episode,
                    positionMs = row?.positionMs ?: 0,
                    durationMs = row?.durationMs ?: 0,
                    watched = true,
                    updatedAt = System.currentTimeMillis(),
                    streamKey = row?.streamKey,
                ),
            )
            row
        }
        if (existing?.watched != true) history.record(anime, WatchEventType.MARKED_WATCHED, episode, synced = sync)
        onEpisodeFinished(anime, episode, sync)
    }

    suspend fun markUnwatched(anime: Anime, episode: Int, sync: Boolean = true) {
        val existing = playbackMutex.withLock {
            val row = progressDao.get(anime.id, episode) ?: return
            progressDao.upsert(row.copy(watched = false, positionMs = 0, updatedAt = System.currentTimeMillis()))
            row
        }
        if (existing.watched) history.record(anime, WatchEventType.MARKED_UNWATCHED, episode, synced = sync)
    }

    private suspend fun onEpisodeFinished(anime: Anime, episode: Int, sync: Boolean = true) {
        val current = libraryDao.get(anime.id)?.toModel()
        val total = anime.episodes ?: if (anime.isMovie) 1 else null
        val updated = ProgressRules.afterEpisodeFinished(current, anime.id, episode, total, System.currentTimeMillis())
            ?: return
        save(updated, sync)
        if (updated.status == ListStatus.COMPLETED && current?.status != ListStatus.COMPLETED) {
            history.record(anime, WatchEventType.SEASON_FINISHED, episode, if (total != null) "$total episodes" else null, synced = sync)
        }
    }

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
        val total = anime.episodes
        val clamped = if (total != null) progress.coerceIn(0, total) else progress.coerceAtLeast(0)
        val status = when {
            total != null && clamped >= total -> ListStatus.COMPLETED
            // Moved back from the end (an episode unmarked): watching again, not completed.
            current == null || current.status == ListStatus.PLANNING || current.status == ListStatus.COMPLETED -> ListStatus.CURRENT
            else -> current.status
        }
        save(LibraryEntry(anime.id, status, clamped, current?.score, System.currentTimeMillis()), sync)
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
        val existing = libraryDao.get(anilistId) ?: return
        libraryDao.delete(anilistId)
        catalog.cached(anilistId)?.let { history.record(it, WatchEventType.REMOVED, synced = sync) }
        if (!sync) {
            keepLocal(anilistId) // the next sync mustn't bring it back
            return
        }
        if (existing.remoteId != null) {
            syncDao.upsert(PendingSyncEntity(anilistId, PendingSyncEntity.DELETE, System.currentTimeMillis(), existing.remoteId))
            syncRequester.requestSync()
        } else {
            syncDao.delete(anilistId) // never reached the tracker: nothing to undo there
        }
    }

    /** Deletes local playback history (not the list). */
    suspend fun clearHistory() = progressDao.deleteAll()

    private suspend fun save(entry: LibraryEntry, sync: Boolean = true) {
        libraryDao.saveKeepingSync(LibraryEntryEntity.from(entry, null, false))
        if (!sync) {
            keepLocal(entry.anilistId)
            return
        }
        syncDao.upsert(PendingSyncEntity(entry.anilistId, PendingSyncEntity.SAVE, System.currentTimeMillis()))
        syncRequester.requestSync()
    }

    /**
     * Keeps this show's change off AniList, and AniList's entry from replacing it. A later change that syncs carries
     * the entry as it is then, and so does one that was still waiting to be sent: there's one row a show.
     */
    private suspend fun keepLocal(anilistId: Int) =
        syncDao.upsert(PendingSyncEntity(anilistId, PendingSyncEntity.LOCAL, System.currentTimeMillis()))

    private companion object {
        /** The lowest score that counts as one; 0 means cleared. */
        const val MIN_SCORE = 0.1
    }
}
