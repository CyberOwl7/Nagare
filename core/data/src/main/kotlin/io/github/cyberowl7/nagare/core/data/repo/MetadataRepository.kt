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
            return AnimeMetadata(entity.mapping(), episodeDao.forAnime(anilistId).map { it.toModel() }, logoUrl = entity.logoUrl, fanartUrl = entity.fanartUrl)
        }
        return try {
            val meta = client.fetch(anilistId, entity?.malId)
            // Keep ids already known that this answer lacks (ani.zip down while Kitsu answered, or a partial entry).
            val known = entity?.mapping()
            val m = if (known == null) meta.mapping else meta.mapping.copy(
                kitsuId = meta.mapping.kitsuId ?: known.kitsuId,
                malId = meta.mapping.malId ?: known.malId,
                imdbId = meta.mapping.imdbId ?: known.imdbId,
                tvdbId = meta.mapping.tvdbId ?: known.tvdbId,
            )
            if (entity != null) {
                // Only a complete answer counts as fresh; otherwise the next request asks again.
                val fetchedAt = if (meta.complete) System.currentTimeMillis() else entity.mappingFetchedAt
                animeDao.updateMapping(anilistId, m.kitsuId, m.imdbId, m.tvdbId, m.malId, fetchedAt)
                animeDao.updateArt(anilistId, meta.logoUrl, meta.fanartUrl)
            }
            val episodes = if (meta.episodes.isNotEmpty()) {
                episodeDao.replace(anilistId, meta.episodes.map { EpisodeEntity.from(anilistId, it) })
                meta.episodes
            } else {
                episodeDao.forAnime(anilistId).map { it.toModel() }
            }
            AnimeMetadata(m, episodes, meta.complete, meta.logoUrl ?: entity?.logoUrl, meta.fanartUrl ?: entity?.fanartUrl)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Offline: fall back to whatever we have.
            entity?.let { AnimeMetadata(it.mapping(), episodeDao.forAnime(anilistId).map { e -> e.toModel() }, logoUrl = it.logoUrl, fanartUrl = it.fanartUrl) } ?: throw e
        }
    }

    /** Episode metadata already cached for [anilistId], without any network request. */
    /** [episode]'s thumbnail from the cached episode list, without asking anyone. */
    suspend fun cachedThumbnail(anilistId: Int, episode: Int): String? = episodeDao.thumbnail(anilistId, episode)

    private companion object {
        const val HOUR = 3_600_000L
    }
}
