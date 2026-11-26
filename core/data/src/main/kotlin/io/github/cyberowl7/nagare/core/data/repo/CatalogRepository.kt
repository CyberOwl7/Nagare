package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.AnimeEntity
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeDetails
import io.github.cyberowl7.nagare.core.model.AnimePage
import io.github.cyberowl7.nagare.core.model.SeasonChain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Browsing and search (always live from AniList) and the details of opened anime (cached for offline use). */
@Singleton
class CatalogRepository @Inject constructor(
    private val aniList: AniListClient,
    private val animeDao: AnimeDao,
) {
    suspend fun trending(page: Int = 1): AnimePage = aniList.trending(page)
    suspend fun currentSeason(page: Int = 1): AnimePage = aniList.currentSeason(page)
    suspend fun popular(page: Int = 1): AnimePage = aniList.popular(page)
    suspend fun search(query: String, page: Int = 1): AnimePage = aniList.search(query, page)
    suspend fun nextSeason(page: Int = 1): AnimePage = aniList.nextSeason(page)
    suspend fun topRated(page: Int = 1): AnimePage = aniList.topRated(page)
    suspend fun byGenre(genre: String, page: Int = 1): AnimePage = aniList.byGenre(genre, page)

    @Volatile private var genreList: List<String>? = null

    suspend fun genres(): List<String> = genreList ?: aniList.genres().also { genreList = it }

    private val details = ConcurrentHashMap<Int, Pair<Long, AnimeDetails>>()

    /** The show page's data, kept in memory for [DETAILS_TTL_MS] so moving between seasons is instant. */
    suspend fun details(id: Int, forceRefresh: Boolean = false): AnimeDetails {
        val now = System.currentTimeMillis()
        details[id]?.takeIf { !forceRefresh && now - it.first < DETAILS_TTL_MS }?.let { return it.second }
        val fresh = aniList.details(id)
        details[id] = now to fresh
        cache(listOf(fresh.anime))
        return fresh
    }

    /** The seasons around [start], following AniList's prequel/sequel links (cached details make repeats cheap). */
    suspend fun seasons(start: AnimeDetails): SeasonChain = SeasonChain.build(start) { id ->
        try {
            details(id)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    /** Refreshes airing schedules and episode counts of [ids] (e.g. the library) in a few batched requests. */
    suspend fun refreshAll(ids: Collection<Int>) {
        if (ids.isNotEmpty()) cache(aniList.byIds(ids.toList()))
    }

    fun observe(id: Int): Flow<Anime?> = animeDao.observe(id).map { it?.toModel() }

    /** Fetches fresh details from AniList and caches them. */
    suspend fun refresh(id: Int): Anime {
        val anime = aniList.anime(id)
        cache(listOf(anime))
        return anime
    }

    suspend fun cached(id: Int): Anime? = animeDao.get(id)?.toModel()

    suspend fun cache(items: List<Anime>) {
        if (items.isEmpty()) return
        // In chunks: SQLite before 3.32 (Android 8 to 11) takes at most 999 variables, and a list can be longer.
        val existing = items.map { it.id }.distinct().chunked(500).flatMap { animeDao.getAll(it) }.associateBy { it.id }
        val now = System.currentTimeMillis()
        animeDao.upsert(items.map { AnimeEntity.from(it, existing[it.id], now) })
    }

    private companion object {
        const val DETAILS_TTL_MS = 30 * 60_000L
    }
}
