package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.sources.StreamAggregator
import io.github.cyberowl7.nagare.core.sources.StreamResults
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StreamRepository @Inject constructor(
    private val catalog: CatalogRepository,
    private val metadata: MetadataRepository,
    private val addons: AddonRepository,
    private val aggregator: StreamAggregator,
    private val settings: SettingsRepository,
) {
    private val recent = ConcurrentHashMap<Pair<Int, Int>, Pair<Long, StreamResults>>()

    /**
     * Streams for [episode] from all enabled addons, best first. Results are reused for a few minutes (the show
     * page, auto-pick and the player's source list ask for the same episode), unless [fresh] is set.
     */
    suspend fun streams(anilistId: Int, episode: Int, fresh: Boolean = false): StreamResults {
        val key = anilistId to episode
        val now = System.currentTimeMillis()
        if (!fresh) recent[key]?.takeIf { now - it.first < CACHE_MS }?.let { return it.second }
        return load(anilistId, episode).also { r -> if (r.streams.isNotEmpty()) recent[key] = now to r }
    }

    /** What [streams] returned recently for [episode], without asking the addons. */
    fun cached(anilistId: Int, episode: Int): StreamResults? =
        recent[anilistId to episode]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.second

    private suspend fun load(anilistId: Int, episode: Int): StreamResults {
        val anime = catalog.cached(anilistId) ?: catalog.refresh(anilistId)
        val enabled = addons.enabledAddons()
        if (enabled.isEmpty()) return StreamResults(emptyList(), emptyList(), 0)
        val meta = metadata.metadata(anilistId)
        if (meta.mapping.kitsuId == null && meta.mapping.imdbId == null) {
            throw IOException("Couldn't match this anime to the ids stream addons use")
        }
        val ep = meta.episodes.firstOrNull { it.number == episode }
        val results = aggregator.fetch(enabled, meta.mapping, ep, episode, anime.isMovie)
        return results.copy(streams = StreamRanker.rank(results.streams, settings.current().stream))
    }

    private companion object {
        const val CACHE_MS = 10 * 60_000L
    }
}
