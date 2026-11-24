package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.AnimeEntity
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimePage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
        val existing = animeDao.getAll(items.map { it.id }).associateBy { it.id }
        val now = System.currentTimeMillis()
        animeDao.upsert(items.map { AnimeEntity.from(it, existing[it.id], now) })
    }
}
