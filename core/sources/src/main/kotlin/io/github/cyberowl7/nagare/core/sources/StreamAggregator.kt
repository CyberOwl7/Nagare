package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamQueryPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout

data class AddonFailure(val addonName: String, val message: String)

data class StreamResults(val streams: List<Stream>, val failures: List<AddonFailure>, val queriedAddons: Int)

/** Asks every enabled stream addon for an episode in parallel; slow or broken addons don't block the others. */
class StreamAggregator(
    private val client: StremioAddonClient,
    private val perAddonTimeoutMs: Long = 20_000,
) {
    suspend fun fetch(
        addons: List<Addon>,
        mapping: IdMapping,
        episode: Episode?,
        episodeNumber: Int,
        isMovie: Boolean,
    ): StreamResults = coroutineScope {
        val usable = addons.filter { it.enabled && it.providesStreams }
        val results = usable.map { addon ->
            async {
                val queries = StreamQueryPlanner.plan(addon, mapping, episode, episodeNumber, isMovie)
                if (queries.isEmpty()) return@async Result.success(emptyList<Stream>())
                try {
                    Result.success(
                        withTimeout(perAddonTimeoutMs) {
                            // Try ids in order of preference; stop at the first one that yields streams.
                            var found = emptyList<Stream>()
                            for (q in queries) {
                                found = client.fetchStreams(addon, q)
                                if (found.isNotEmpty()) break
                            }
                            found
                        },
                    )
                } catch (e: TimeoutCancellationException) {
                    Result.failure(e)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        val failures = mutableListOf<AddonFailure>()
        val streams = mutableListOf<Stream>()
        results.forEachIndexed { i, r ->
            r.onSuccess { streams += it }.onFailure { e ->
                val msg = if (e is TimeoutCancellationException) "Timed out" else e.message ?: e.javaClass.simpleName
                failures += AddonFailure(usable[i].name, msg)
            }
        }
        StreamResults(streams, failures, usable.size)
    }
}
