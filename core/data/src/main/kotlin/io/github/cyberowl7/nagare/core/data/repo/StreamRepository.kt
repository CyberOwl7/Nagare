package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.sources.StreamAggregator
import io.github.cyberowl7.nagare.core.sources.StreamResults
import java.io.IOException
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
    /** Streams for [episode] from all enabled addons, best first. */
    suspend fun streams(anilistId: Int, episode: Int): StreamResults {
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
}
