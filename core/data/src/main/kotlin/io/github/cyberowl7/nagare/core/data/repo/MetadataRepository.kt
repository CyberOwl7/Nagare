package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.db.AnimeDao
import io.github.cyberowl7.nagare.core.data.db.AnimeEntity
import io.github.cyberowl7.nagare.core.data.db.EpisodeDao
import io.github.cyberowl7.nagare.core.data.db.EpisodeEntity
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import io.github.cyberowl7.nagare.core.sources.AnimeMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Id mappings (Kitsu/IMDb) and episode metadata, cached and refreshed more often for airing shows. */
@Singleton
class MetadataRepository @Inject constructor(
    private val client: AnimeMappingClient,
    private val animeDao: AnimeDao,
    private val episodeDao: EpisodeDao,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    /** Requests on their way, shared: a show page, the stream search and the player ask for the same show at once. */
    private val inFlight = ConcurrentHashMap<Int, Deferred<AnimeMetadata>>()

    /** When a show was last asked about without getting a whole answer: not again for [RETRY_MS]. */
    private val failedAt = ConcurrentHashMap<Int, Long>()

    /**
     * [anilistId]'s ids and episodes: what's stored while it's recent, else asked for again. [onStored] gets what's
     * stored first when that takes a request, to show meanwhile.
     */
    suspend fun metadata(anilistId: Int, forceRefresh: Boolean = false, onStored: (AnimeMetadata) -> Unit = {}): AnimeMetadata {
        val entity = animeDao.get(anilistId)
        if (entity != null) {
            val fresh = isFresh(entity)
            if (fresh && !forceRefresh) return stored(entity)
            if (entity.mappingFetchedAt > 0 || entity.kitsuId != null || entity.imdbId != null) {
                val old = stored(entity)
                // The service was down a moment ago: waiting for it again would hold up every caller.
                if (!forceRefresh && failedRecently(anilistId)) return old
                onStored(old)
            }
        }
        return fetchShared(anilistId).await()
    }

    /**
     * [metadata] without waiting when what's stored is [good] enough, however old; it's then renewed in the background
     * if it's due.
     */
    suspend fun quickly(anilistId: Int, good: (AnimeMetadata) -> Boolean): AnimeMetadata {
        val entity = animeDao.get(anilistId) ?: return metadata(anilistId)
        val old = stored(entity)
        if (!good(old)) return metadata(anilistId)
        if (!isFresh(entity) && !failedRecently(anilistId)) fetchShared(anilistId).start()
        return old
    }

    private fun isFresh(entity: AnimeEntity): Boolean {
        val maxAge = if (entity.status == AiringStatus.RELEASING.name) 12 * HOUR else 7 * 24 * HOUR
        // Not when it's from later than now, saved while the phone's clock was wrong: it would count as recent until then.
        return System.currentTimeMillis() - entity.mappingFetchedAt in 0 until maxAge
    }

    private fun failedRecently(id: Int) = failedAt[id]?.let { System.currentTimeMillis() - it in 0 until RETRY_MS } == true

    private suspend fun stored(entity: AnimeEntity) = AnimeMetadata(
        entity.mapping(), episodeDao.forAnime(entity.id).map { it.toModel() }, logoUrl = entity.logoUrl, fanartUrl = entity.fanartUrl,
    )

    private fun fetchShared(id: Int): Deferred<AnimeMetadata> = inFlight.computeIfAbsent(id) {
        scope.async(start = CoroutineStart.LAZY) {
            try {
                fetch(id)
            } finally {
                inFlight.remove(id, coroutineContext.job)
            }
        }
    }

    private suspend fun fetch(anilistId: Int): AnimeMetadata {
        val entity = animeDao.get(anilistId)
        return try {
            val meta = client.fetch(anilistId, entity?.malId)
            if (meta.complete) failedAt.remove(anilistId) else failedAt[anilistId] = System.currentTimeMillis()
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
            failedAt[anilistId] = System.currentTimeMillis()
            // Offline: fall back to whatever we have.
            entity?.let { stored(it) } ?: throw e
        }
    }

    /** Thumbnails of several shows' episodes ([episodes]: anime id to episode) from the cached lists, without asking anyone. */
    suspend fun cachedThumbnails(episodes: Map<Int, Int>): Map<Int, String> =
        if (episodes.isEmpty()) emptyMap() else episodeDao.thumbnails(episodes)

    private companion object {
        const val HOUR = 3_600_000L

        /** How long a failed or partial answer is made do with before asking again. */
        const val RETRY_MS = 2 * 60_000L
    }
}
