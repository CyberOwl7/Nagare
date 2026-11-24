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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

/** A row in the library screen. */
data class LibraryItem(val entry: LibraryEntry, val anime: Anime?)

/** A "continue watching" card: resume [episode] at [progress], or start it fresh when [progress] is null. */
data class ContinueItem(val anime: Anime, val episode: Int, val progress: EpisodeProgress?)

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
     * Recently played shows first (resume the unfinished episode, or offer the next one), then shows marked as
     * watching on the tracker that haven't been played on this device.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val continueWatching: Flow<List<ContinueItem>> =
        combine(progressDao.observeLatestPerAnime(), libraryDao.observeAll()) { latest, library -> latest to library }
            .mapLatest { (latest, library) ->
                val entries = library.associate { it.entry.anilistId to it.entry.toModel() }
                val animeById = animeDao.getAll((latest.map { it.anilistId } + entries.keys).distinct())
                    .associate { it.id to it.toModel() }
                val items = mutableListOf<ContinueItem>()
                for (p in latest) {
                    val anime = animeById[p.anilistId] ?: continue
                    val entry = entries[p.anilistId]
                    if (entry?.status == ListStatus.DROPPED) continue
                    if (!p.watched) {
                        items += ContinueItem(anime, p.episode, p.toModel())
                    } else {
                        val listProgress = maxOf(p.episode, entry?.progress ?: 0)
                        val next = ProgressRules.nextEpisode(listProgress, anime.availableEpisodes) ?: continue
                        items += ContinueItem(anime, next, progressDao.get(anime.id, next)?.toModel()?.takeIf { !it.watched })
                    }
                }
                val shown = items.map { it.anime.id }.toSet()
                library.filter { it.entry.status == "CURRENT" || it.entry.status == "REPEATING" }
                    .filter { it.entry.anilistId !in shown }
                    .forEach { row ->
                        val anime = animeById[row.entry.anilistId] ?: return@forEach
                        val next = ProgressRules.nextEpisode(row.entry.progress, anime.availableEpisodes) ?: return@forEach
                        items += ContinueItem(anime, next, null)
                    }
                items
            }

    /** Records playback position; finishing an episode advances the list entry. Returns true if just finished. */
    suspend fun savePlayback(anime: Anime, episode: Int, positionMs: Long, durationMs: Long, streamKey: String?): Boolean {
        val threshold = settings.current().completionThreshold
        val existing = progressDao.get(anime.id, episode)
        val finishedNow = ProgressRules.isFinished(positionMs, durationMs, threshold)
        val watched = finishedNow || existing?.watched == true
        catalog.cache(listOf(anime))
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
        if (finishedNow && existing?.watched != true) {
            onEpisodeFinished(anime, episode)
            return true
        }
        return false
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
            current == null || current.status == ListStatus.PLANNING -> ListStatus.CURRENT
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
