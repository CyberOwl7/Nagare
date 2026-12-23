package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamQueryPlanner
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

data class AddonFailure(val addonName: String, val message: String)

data class StreamResults(
    val streams: List<Stream>,
    val failures: List<AddonFailure>,
    val queriedAddons: Int,
    /** False when slow addons were left out to start playback sooner ([StreamAggregator.fetch]'s `settleMs`). */
    val complete: Boolean = true,
)

/** Asks every enabled stream addon for an episode in parallel; slow or broken addons don't block the others. */
class StreamAggregator(
    private val client: StremioAddonClient,
    private val perAddonTimeoutMs: Long = 20_000,
) {
    /**
     * Streams for one episode from [addons]. With [settleMs], stops waiting for the remaining addons that long after
     * the first one returned streams: auto-play shouldn't wait 20 s for one slow addon when another already answered.
     * Not even that long once one addon's streams are [enough] (the one to play is among them).
     * Those addons are then listed in the failures as "Still loading" and the result isn't [StreamResults.complete].
     */
    suspend fun fetch(
        addons: List<Addon>,
        mapping: IdMapping,
        episode: Episode?,
        episodeNumber: Int,
        isMovie: Boolean,
        settleMs: Long? = null,
        enough: (List<Stream>) -> Boolean = { false },
    ): StreamResults = coroutineScope {
        val usable = addons.filter { it.enabled && it.providesStreams }
        val done = Channel<Pair<Int, Result<List<Stream>>>>(Channel.UNLIMITED)
        val jobs = usable.mapIndexed { i, addon ->
            launch {
                done.send(i to fetchOne(addon, mapping, episode, episodeNumber, isMovie))
            }
        }
        val results = arrayOfNulls<Result<List<Stream>>>(usable.size)
        var received = 0
        var settleDeadline = Long.MAX_VALUE
        while (received < usable.size) {
            val left = settleDeadline - System.currentTimeMillis()
            // Answers already in the channel count even once the settle time is up (a zero timeout never reads it).
            val next = done.tryReceive().getOrNull()
                ?: if (settleDeadline == Long.MAX_VALUE) done.receive() else withTimeoutOrNull(left.coerceAtLeast(0)) { done.receive() }
            if (next == null) break // settled: the rest are too slow
            val (i, r) = next
            results[i] = r
            received++
            if (settleMs != null && r.getOrNull()?.let(enough) == true) break
            if (settleMs != null && settleDeadline == Long.MAX_VALUE && r.getOrNull()?.isNotEmpty() == true) {
                settleDeadline = System.currentTimeMillis() + settleMs
            }
        }
        jobs.forEach { it.cancel() }
        val failures = mutableListOf<AddonFailure>()
        val streams = mutableListOf<Stream>()
        results.forEachIndexed { i, r ->
            when {
                r == null -> failures += AddonFailure(usable[i].name, "Still loading")
                else -> r.onSuccess { streams += it }.onFailure { e ->
                    val msg = if (e is TimeoutCancellationException) "Timed out" else e.message ?: e.javaClass.simpleName
                    failures += AddonFailure(usable[i].name, msg)
                }
            }
        }
        StreamResults(streams, failures, usable.size, complete = received == usable.size)
    }

    /**
     * Subtitle files for one episode from every enabled addon, in parallel: subtitle addons (OpenSubtitles) and stream
     * addons alike, since only the install knew which list the resource; the others answer 404 or nothing. Each addon
     * is asked for its ids in order of preference until one has subtitles. Duplicates (by URL) are dropped.
     */
    suspend fun subtitles(
        addons: List<Addon>,
        mapping: IdMapping,
        episode: Episode?,
        episodeNumber: Int,
        isMovie: Boolean,
    ): List<SubtitleLink> = coroutineScope {
        addons.filter { it.enabled }.map { addon ->
            async {
                withTimeoutOrNull(perAddonTimeoutMs) {
                    // Every id the show has: a subtitles addon's prefixes weren't stored (they're its streams' ones).
                    val queries = StreamQueryPlanner.plan(addon.copy(streamTypes = emptyList(), streamIdPrefixes = emptyList()), mapping, episode, episodeNumber, isMovie)
                    for (q in queries) {
                        val found = try {
                            client.fetchSubtitles(addon, q)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            continue
                        }
                        if (found.isNotEmpty()) return@withTimeoutOrNull found
                    }
                    emptyList()
                }.orEmpty()
            }
        }.awaitAll().flatten().distinctBy { it.url }
    }

    private suspend fun fetchOne(
        addon: Addon,
        mapping: IdMapping,
        episode: Episode?,
        episodeNumber: Int,
        isMovie: Boolean,
    ): Result<List<Stream>> {
        val queries = StreamQueryPlanner.plan(addon, mapping, episode, episodeNumber, isMovie)
        if (queries.isEmpty()) return Result.success(emptyList())
        return try {
            Result.success(
                withTimeout(perAddonTimeoutMs) {
                    // Try ids in order of preference; stop at the first one that yields streams. A failed id (an addon
                    // that errors on ids it doesn't know) still lets the others be tried.
                    var failure: Exception? = null
                    for (q in queries) {
                        val found = try {
                            client.fetchStreams(addon, q)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                            continue
                        }
                        if (found.isNotEmpty()) return@withTimeout found
                    }
                    failure?.let { throw it }
                    emptyList()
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
}
