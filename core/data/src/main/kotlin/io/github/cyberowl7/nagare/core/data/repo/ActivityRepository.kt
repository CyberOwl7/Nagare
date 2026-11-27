package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.ProgressDao
import io.github.cyberowl7.nagare.core.model.ActivityBuilder
import io.github.cyberowl7.nagare.core.model.ActivityFeed
import io.github.cyberowl7.nagare.core.model.ListStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val feed: Flow<ActivityFeed> = combine(libraryDao.observeAll(), progressDao.observeRecent()) { rows, history -> rows to history }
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
}
