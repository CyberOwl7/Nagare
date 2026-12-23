package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamRanker
import io.github.cyberowl7.nagare.core.sources.StreamAggregator
import io.github.cyberowl7.nagare.core.sources.StreamResults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StreamRepository @Inject constructor(
    private val catalog: CatalogRepository,
    private val metadata: MetadataRepository,
    private val addons: AddonRepository,
    private val aggregator: StreamAggregator,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private data class Key(val anilistId: Int, val episode: Int, val quick: Boolean)

    private val recent = ConcurrentHashMap<Pair<Int, Int>, Pair<Long, StreamResults>>()

    /** Requests in progress, shared: the show page's preload, a tap and the player ask for the same episode. */
    private val inFlight = ConcurrentHashMap<Key, Deferred<StreamResults>>()

    /** Counts the changes to the addons and the ranking: an answer to a question from before one isn't kept. */
    private val basis = AtomicInteger()

    init {
        // What's kept was asked of the addons there were then, and ranked by the settings of then.
        scope.launch {
            combine(settings.settings.map { it.stream }, addons.addons.map { list -> list.filter { it.enabled } }, ::Pair)
                .distinctUntilChanged().drop(1).collect {
                    basis.incrementAndGet()
                    recent.clear()
                    inFlight.clear()
                }
        }
    }

    /**
     * Streams for [episode] from all enabled addons, best first. Results are reused for a few minutes (the show
     * page, auto-pick and the player's source list ask for the same episode), unless [fresh] is set.
     *
     * With [quick], the result may leave out addons that are still loading a few seconds after another one
     * answered ([StreamResults.complete] is false): for starting playback, not for listing every source. It then
     * doesn't wait at all once one addon's streams are [enough].
     */
    suspend fun streams(
        anilistId: Int,
        episode: Int,
        fresh: Boolean = false,
        quick: Boolean = false,
        enough: (List<Stream>) -> Boolean = { false },
    ): StreamResults {
        if (!fresh) cached(anilistId, episode)?.takeIf { quick || it.complete }?.let { return it }
        if (fresh) return load(anilistId, episode, quick, enough)
        val key = Key(anilistId, episode, quick)
        // A full request in progress serves a quick one too.
        val pending = (if (quick) inFlight[key.copy(quick = false)] else null) ?: inFlight.computeIfAbsent(key) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    load(anilistId, episode, quick, enough)
                } finally {
                    inFlight.remove(key, coroutineContext.job)
                }
            }
        }
        return pending.await()
    }

    /**
     * The stream auto-play starts for [episode], with the (quick) results it was picked from: the same release as
     * [bingeGroup] when listed and seeded (e.g. the same batch torrent as the episode before), else the best ranked, preferring
     * the one played last time. The player, its next-episode preload and the show page's preload all pick with
     * this, so a preload fetches exactly what then plays.
     */
    suspend fun autoPick(anilistId: Int, episode: Int, bingeGroup: String? = null): AutoPick {
        // Quick: start with what the fastest addons found instead of waiting for the slowest one.
        // Quicker still when the stream it would pick anyway is among them: nothing a slower addon has can beat it.
        val last = library.lastStreamKey(anilistId, episode)
        val found = streams(anilistId, episode, quick = true) { StreamRanker.hasFavourite(it, last, bingeGroup) }
        return AutoPick(found, StreamRanker.pickBest(found.streams, last, bingeGroup = bingeGroup))
    }

    /** What [streams] returned recently for [episode], without asking the addons. */
    fun cached(anilistId: Int, episode: Int): StreamResults? =
        recent[anilistId to episode]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.second

    private fun remember(anilistId: Int, episode: Int, results: StreamResults) {
        if (results.streams.isEmpty()) return
        // A partial result never replaces a complete one.
        val existing = cached(anilistId, episode)
        if (!results.complete && existing?.complete == true) return
        val now = System.currentTimeMillis()
        // Lists too old to use would stay until the app closes: hundreds of streams for every episode opened.
        recent.values.removeIf { now - it.first >= CACHE_MS }
        recent[anilistId to episode] = now to results
    }

    /** Asks the addons, and keeps the answer in [recent]. */
    private suspend fun load(anilistId: Int, episode: Int, quick: Boolean, enough: (List<Stream>) -> Boolean): StreamResults {
        val asked = basis.get()
        val anime = catalog.cached(anilistId) ?: catalog.refresh(anilistId)
        val enabled = addons.enabledAddons()
        if (enabled.isEmpty()) return StreamResults(emptyList(), emptyList(), 0)
        // Ids don't change, so old metadata finds the streams just as well, as long as it knows the episode (IMDb
        // addons are asked by its season). It's renewed meanwhile.
        val meta = metadata.quickly(anilistId) { m ->
            (m.mapping.kitsuId != null || m.mapping.imdbId != null) && (anime.isMovie || m.episodes.any { it.number == episode })
        }
        if (meta.mapping.kitsuId == null && meta.mapping.imdbId == null) {
            throw IOException("Couldn't match this anime to the ids stream addons use")
        }
        val ep = meta.episodes.firstOrNull { it.number == episode }
        val results = aggregator.fetch(enabled, meta.mapping, ep, episode, anime.isMovie, settleMs = if (quick) QUICK_SETTLE_MS else null, enough = enough)
        return results.copy(streams = StreamRanker.rank(results.streams, settings.current().stream))
            .also { if (basis.get() == asked) remember(anilistId, episode, it) }
    }

    /**
     * Subtitle files online for [episode]: from the addons' "subtitles" resource, plus [withStream]'s own (the stream
     * playing). Asked for by hand in the player, so nothing is cached.
     */
    suspend fun subtitles(anilistId: Int, episode: Int, withStream: List<SubtitleLink> = emptyList()): List<SubtitleLink> {
        val anime = catalog.cached(anilistId) ?: catalog.refresh(anilistId)
        val enabled = addons.enabledAddons()
        val meta = metadata.metadata(anilistId)
        if (enabled.isEmpty() || meta.mapping.kitsuId == null && meta.mapping.imdbId == null) return withStream
        val ep = meta.episodes.firstOrNull { it.number == episode }
        return (withStream + aggregator.subtitles(enabled, meta.mapping, ep, episode, anime.isMovie)).distinctBy { it.url }
    }

    /** [stream] is null when [results] hold nothing to play. */
    data class AutoPick(val results: StreamResults, val stream: Stream?)

    private companion object {
        const val CACHE_MS = 10 * 60_000L

        /** In quick mode, how long to wait for other addons once one returned streams. */
        const val QUICK_SETTLE_MS = 2_500L
    }
}
