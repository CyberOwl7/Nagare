package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeEntity
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import io.github.cyberowl7.nagare.core.sources.AnimeMetadata
import javax.inject.Inject
import javax.inject.Singleton

/** Id mappings (Kitsu/IMDb) and episode metadata, cached and refreshed more often for airing shows. */
@Singleton
class MetadataRepository @Inject constructor(
    private val client: AnimeMappingClient,
    private val animeDao: AnimeDao,
    private val episodeDao: EpisodeDao,
) {
    suspend fun metadata(anilistId: Int, forceRefresh: Boolean = false): AnimeMetadata {
        val entity = animeDao.get(anilistId)
        val maxAge = if (entity?.status == AiringStatus.RELEASING.name) 12 * HOUR else 7 * 24 * HOUR
        val fresh = entity != null && System.currentTimeMillis() - entity.mappingFetchedAt < maxAge
        if (fresh && !forceRefresh) {
            return AnimeMetadata(entity.mapping(), episodeDao.forAnime(anilistId).map { it.toModel() })
        }
        return try {
            val meta = client.fetch(anilistId, entity?.malId)
            if (entity != null) {
                val m = meta.mapping
                animeDao.updateMapping(anilistId, m.kitsuId, m.imdbId, m.tvdbId, m.malId, System.currentTimeMillis())
            }
            if (meta.episodes.isNotEmpty()) episodeDao.replace(anilistId, meta.episodes.map { EpisodeEntity.from(anilistId, it) })
            meta
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Offline: fall back to whatever we have.
            entity?.let { AnimeMetadata(it.mapping(), episodeDao.forAnime(anilistId).map { e -> e.toModel() }) } ?: throw e
        }
    }

    /** Episode metadata already cached for [anilistId], without any network request. */
    suspend fun cachedEpisodes(anilistId: Int): List<io.github.cyberowl7.nagare.core.model.Episode> =
        episodeDao.forAnime(anilistId).map { it.toModel() }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
