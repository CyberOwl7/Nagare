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
import io.github.cyberowl7.nagare.core.model.ProgressRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
    private val syncRequester: SyncRequester,
) {
    val library: Flow<List<LibraryItem>> = libraryDao.observeAll().map { rows ->
        rows.map { LibraryItem(it.entry.toModel(), it.anime?.toModel()) }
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
    suspend fun rememberStream(anilistId: Int, episode: Int, streamKey: String) {
        val existing = progressDao.get(anilistId, episode)
        progressDao.upsert(
            existing?.copy(streamKey = streamKey)
                ?: EpisodeProgressEntity(anilistId, episode, positionMs = 0, durationMs = 0, watched = false, updatedAt = 0, streamKey = streamKey),
        )
    }

    /** Records playback position; finishing an episode advances the list entry. Returns true if just finished. */
    suspend fun savePlayback(anime: Anime, episode: Int, positionMs: Long, durationMs: Long, streamKey: String?): Boolean {
        val threshold = settings.current().completionThreshold
        val existing = progressDao.get(anime.id, episode)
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
                updatedAt = System.currentTimeMillis(),
                streamKey = streamKey ?: existing?.streamKey,
            ),
        )
        // Also for an episode watched before: a rewatch (REPEATING) moves on from its own progress. Nothing changes
        // when the list is already past this episode.
        if (finishedNow) onEpisodeFinished(anime, episode)
        return finishedNow && existing?.watched != true
    }

    /** Marks [episode] watched by hand (from the episode list). */
    suspend fun markWatched(anime: Anime, episode: Int) {
        catalog.cache(listOf(anime))
        val existing = progressDao.get(anime.id, episode)
        progressDao.upsert(
            EpisodeProgressEntity(
                anilistId = anime.id,
                episode = episode,
                positionMs = existing?.positionMs ?: 0,
                durationMs = existing?.durationMs ?: 0,
                watched = true,
                updatedAt = System.currentTimeMillis(),
                streamKey = existing?.streamKey,
            ),
        )
        onEpisodeFinished(anime, episode)
    }

    suspend fun markUnwatched(anime: Anime, episode: Int) {
        val existing = progressDao.get(anime.id, episode) ?: return
        progressDao.upsert(existing.copy(watched = false, positionMs = 0, updatedAt = System.currentTimeMillis()))
    }

    private suspend fun onEpisodeFinished(anime: Anime, episode: Int) {
        val current = libraryDao.get(anime.id)?.toModel()
        val total = anime.episodes ?: if (anime.isMovie) 1 else null
        val updated = ProgressRules.afterEpisodeFinished(current, anime.id, episode, total, System.currentTimeMillis())
            ?: return
        save(updated)
    }

    suspend fun setStatus(anime: Anime, status: ListStatus) {
        catalog.cache(listOf(anime))
        val current = libraryDao.get(anime.id)?.toModel()
        val progress = when {
            status == ListStatus.COMPLETED && anime.episodes != null -> anime.episodes
            else -> current?.progress ?: 0
        }
        save(LibraryEntry(anime.id, status, progress ?: 0, current?.score, System.currentTimeMillis()))
    }

    suspend fun setProgress(anime: Anime, progress: Int) {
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
        save(LibraryEntry(anime.id, status, clamped, current?.score, System.currentTimeMillis()))
    }

    suspend fun setScore(anime: Anime, score: Double?) {
        val current = libraryDao.get(anime.id)?.toModel() ?: return
        save(current.copy(score = score, updatedAt = System.currentTimeMillis()))
    }

    suspend fun remove(anilistId: Int) {
        val existing = libraryDao.get(anilistId) ?: return
        libraryDao.delete(anilistId)
        if (existing.remoteId != null) {
            syncDao.upsert(PendingSyncEntity(anilistId, PendingSyncEntity.DELETE, System.currentTimeMillis(), existing.remoteId))
            syncRequester.requestSync()
        } else {
            syncDao.delete(anilistId) // never reached the tracker: nothing to undo there
        }
    }

    /** Deletes local playback history (not the list). */
    suspend fun clearHistory() = progressDao.deleteAll()

    private suspend fun save(entry: LibraryEntry) {
        val existing = libraryDao.get(entry.anilistId)
        libraryDao.upsert(LibraryEntryEntity.from(entry, existing?.remoteId, existing?.everSynced ?: false))
        syncDao.upsert(PendingSyncEntity(entry.anilistId, PendingSyncEntity.SAVE, System.currentTimeMillis()))
        syncRequester.requestSync()
    }
}
