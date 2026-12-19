package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AiredEpisode
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.ActivityBuilder
import io.github.cyberowl7.nagare.core.model.ActivityFeed
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.ProgressRules
import io.github.cyberowl7.nagare.core.model.WatchStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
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
    private val settings: SettingsRepository,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    /**
     * Shared by every screen that shows it (the floating Continue bar, Activity, Schedule): each collector would
     * otherwise run the library join and the 1,000-row history query again on every progress save during playback.
     * The replay is dropped once nobody listens, so a returning screen never starts from an old feed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val feed: Flow<ActivityFeed> = settings.settings.map { it.completionThreshold }.distinctUntilChanged().flatMapLatest { threshold ->
        val history = progressDao.observeRecent().distinctUntilChanged { a, b -> sameForFeed(a, b, threshold) }
        combine(libraryDao.observeAll(), history) { rows, recent -> rows to recent }
            .mapLatest { (rows, recent) ->
                val library = rows.map { it.entry.toModel() to it.anime?.toModel() }
                val known = rows.map { it.entry.anilistId }.toSet()
                val historyOnly = recent.map { it.anilistId }.filter { it !in known }.distinct()
                val anime = animeDao.getAll(historyOnly).associate { it.id to it.toModel() }
                ActivityBuilder.build(
                    library, recent.map { it.toModel() }, anime, System.currentTimeMillis(), ZoneId.systemDefault(),
                    completionThreshold = threshold,
                )
            }
    }.shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0), replay = 1)

    /** History's numbers ([WatchStats]) from every episode played or marked in Nagare, kept up to date. */
    val stats: Flow<WatchStats> = flow {
        // A progress save during playback changes one row: the shows' genres are read again only when the shows change
        // (or some weren't cached yet).
        var genresFor: Set<Int>? = null
        var genres: Map<Int, List<String>> = emptyMap()
        progressDao.observeAll().collect { rows ->
            val ids = rows.mapTo(HashSet()) { it.anilistId }
            if (ids != genresFor || genres.size < ids.size) {
                genres = animeDao.getAll(ids).associate { it.id to it.toModel().genres }
                genresFor = ids
            }
            emit(WatchStats.of(rows.map { it.toModel() }, genres, System.currentTimeMillis()))
        }
    }.distinctUntilChanged()

    /**
     * Fetches fresh airing times and episode counts for every show the feed could show; shows refreshed a few minutes
     * ago are skipped unless [force]d (a pull to refresh).
     */
    suspend fun refresh(force: Boolean = false) {
        val ids = libraryDao.getAll().filter { ListStatus.parse(it.status) != ListStatus.DROPPED }.map { it.anilistId } +
            progressDao.observeLatestPerAnime(50).first().map { it.anilistId }
        catalog.refreshAll(ids.toSet(), force)
    }

    /**
     * Episodes of library shows (watching, planned, paused) that aired in the last [days] days, oldest first; the
     * schedule loads these only when scrolled back to them.
     */
    suspend fun pastAirings(days: Int, nowSec: Long = System.currentTimeMillis() / 1000): List<AiredEpisode> {
        if (days <= 0) return emptyList()
        return airedBetween(nowSec - days * 86_400L, nowSec)
    }

    /** Episodes of library shows that aired since [fromSec] (the start of today, for the schedule), oldest first. */
    suspend fun airedSince(fromSec: Long, nowSec: Long = System.currentTimeMillis() / 1000): List<AiredEpisode> =
        if (fromSec >= nowSec) emptyList() else airedBetween(fromSec, nowSec)

    /** Every show's airings (not only the library's) between [fromSec] and [toSec], oldest first: the schedule's "all shows". */
    suspend fun allAirings(fromSec: Long, toSec: Long): List<AiredEpisode> = aniList.airingsBetween(fromSec, toSec)

    /** Every show's airings of the last [days] days, oldest first; a long list keeps the most recent ones. */
    suspend fun allPastAirings(days: Int, nowSec: Long = System.currentTimeMillis() / 1000): List<AiredEpisode> =
        if (days <= 0) emptyList() else aniList.airingsBetween(nowSec - days * 86_400L, nowSec, maxPages = 6, newestFirst = true)

    private suspend fun airedBetween(fromSec: Long, toSec: Long): List<AiredEpisode> {
        val ids = libraryDao.getAll()
            .filter { ListStatus.parse(it.status) in SCHEDULED }
            .map { it.anilistId }
        return aniList.airedBetween(ids, fromSec, toSec)
    }

    internal companion object {
        val SCHEDULED = setOf(ListStatus.CURRENT, ListStatus.REPEATING, ListStatus.PLANNING, ListStatus.PAUSED)

        /** How finely the feed follows playback: progress is saved every 5 s, and rebuilding the feed each time is waste. */
        const val FEED_STEP_MS = 60_000L

        /**
         * Whether two history snapshots show the same feed, to the minute; what decides whether an episode is in
         * progress or finished (a position at all, the duration, the user's completion [threshold]) is compared exactly.
         */
        fun sameForFeed(
            a: List<EpisodeProgressEntity>,
            b: List<EpisodeProgressEntity>,
            threshold: Float = ProgressRules.DEFAULT_COMPLETION_THRESHOLD,
        ): Boolean =
            a.size == b.size && a.indices.all { i ->
                val x = a[i]
                val y = b[i]
                x.anilistId == y.anilistId && x.episode == y.episode && x.watched == y.watched &&
                    x.durationMs == y.durationMs && (x.positionMs > 0) == (y.positionMs > 0) &&
                    ProgressRules.isFinished(x.positionMs, x.durationMs, threshold) == ProgressRules.isFinished(y.positionMs, y.durationMs, threshold) &&
                    x.positionMs / FEED_STEP_MS == y.positionMs / FEED_STEP_MS && x.updatedAt / FEED_STEP_MS == y.updatedAt / FEED_STEP_MS
            }
    }
}
