package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AiredEpisode
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.model.ActivityBuilder
import io.github.cyberowl7.nagare.core.model.ActivityFeed
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.ProgressRules
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** The Activity tab: unfinished shows, upcoming episodes and the watch timeline, from the local library. */
@Singleton
class ActivityRepository @Inject constructor(
    private val libraryDao: LibraryDao,
    private val progressDao: ProgressDao,
    private val animeDao: AnimeDao,
    private val catalog: CatalogRepository,
    private val aniList: AniListClient,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val feed: Flow<ActivityFeed> = combine(libraryDao.observeAll(), progressDao.observeRecent().distinctUntilChanged(::sameForFeed)) { rows, history -> rows to history }
        .mapLatest { (rows, history) ->
            val library = rows.map { it.entry.toModel() to it.anime?.toModel() }
            val known = rows.map { it.entry.anilistId }.toSet()
            val historyOnly = history.map { it.anilistId }.filter { it !in known }.distinct()
            val anime = historyOnly.chunked(500).flatMap { animeDao.getAll(it) }.associate { it.id to it.toModel() }
            ActivityBuilder.build(library, history.map { it.toModel() }, anime, System.currentTimeMillis(), ZoneId.systemDefault())
        }

    /** Fetches fresh airing times and episode counts for every show the feed could show. */
    suspend fun refresh() {
        val rows = libraryDao.observeAll().first()
        val ids = rows.filter { ListStatus.parse(it.entry.status) != ListStatus.DROPPED }.map { it.entry.anilistId } +
            progressDao.observeLatestPerAnime(50).first().map { it.anilistId }
        catalog.refreshAll(ids.toSet())
    }

    /**
     * Episodes of library shows (watching, planned, paused) that aired in the last [days] days, oldest first; the
     * schedule loads these only when scrolled back to them.
     */
    suspend fun pastAirings(days: Int, nowSec: Long = System.currentTimeMillis() / 1000): List<AiredEpisode> {
        if (days <= 0) return emptyList()
        val ids = libraryDao.observeAll().first()
            .filter { ListStatus.parse(it.entry.status) in SCHEDULED }
            .map { it.entry.anilistId }
        return aniList.airedBetween(ids, nowSec - days * 86_400L, nowSec)
    }

    internal companion object {
        val SCHEDULED = setOf(ListStatus.CURRENT, ListStatus.REPEATING, ListStatus.PLANNING, ListStatus.PAUSED)

        /** How finely the feed follows playback: progress is saved every 5 s, and rebuilding the feed each time is waste. */
        const val FEED_STEP_MS = 60_000L

        /**
         * Whether two history snapshots show the same feed, to the minute; what decides whether an episode is in
         * progress or finished (a position at all, the duration) is compared exactly.
         */
        fun sameForFeed(a: List<EpisodeProgressEntity>, b: List<EpisodeProgressEntity>): Boolean =
            a.size == b.size && a.indices.all { i ->
                val x = a[i]
                val y = b[i]
                x.anilistId == y.anilistId && x.episode == y.episode && x.watched == y.watched &&
                    x.durationMs == y.durationMs && (x.positionMs > 0) == (y.positionMs > 0) &&
                    ProgressRules.isFinished(x.positionMs, x.durationMs) == ProgressRules.isFinished(y.positionMs, y.durationMs) &&
                    x.positionMs / FEED_STEP_MS == y.positionMs / FEED_STEP_MS && x.updatedAt / FEED_STEP_MS == y.updatedAt / FEED_STEP_MS
            }
    }
}
