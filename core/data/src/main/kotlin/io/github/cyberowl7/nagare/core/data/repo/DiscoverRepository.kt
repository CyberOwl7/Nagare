package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ListStatus
import javax.inject.Inject
import javax.inject.Singleton

/** A show suggested because AniList users recommend it for [because], which is in the library. */
data class Suggestion(val anime: Anime, val because: Anime)

@Singleton
class DiscoverRepository @Inject constructor(private val aniList: AniListClient) {
    /**
     * Suggestions from the shows the user watched most recently (and didn't drop or score low), excluding anything
     * already in the library. A show recommended for several of them ranks higher.
     */
    suspend fun suggestions(library: List<LibraryItem>, limit: Int = 30): List<Suggestion> {
        val seeds = library
            .filter { it.anime != null && it.entry.status in SEED_STATUSES && (it.entry.rating ?: 10.0) >= 6.0 }
            .sortedByDescending { it.entry.updatedAt }
            .take(15)
        if (seeds.isEmpty()) return emptyList()
        val seedById = seeds.associate { it.entry.anilistId to it.anime!! }
        val inLibrary = library.map { it.entry.anilistId }.toSet()
        val scored = mutableMapOf<Int, Triple<Anime, Int, Pair<Anime, Int>>>() // anime, total rating, best seed
        aniList.recommendationsFor(seeds.map { it.entry.anilistId }).forEach { (seedId, recs) ->
            val seed = seedById[seedId] ?: return@forEach
            recs.filter { it.anime.id !in inLibrary && it.rating > 0 }.forEach { rec ->
                val prev = scored[rec.anime.id]
                val best = if (prev == null || rec.rating > prev.third.second) seed to rec.rating else prev.third
                scored[rec.anime.id] = Triple(rec.anime, (prev?.second ?: 0) + rec.rating, best)
            }
        }
        return scored.values.sortedByDescending { it.second }.take(limit).map { Suggestion(it.first, it.third.first) }
    }

    private companion object {
        val SEED_STATUSES = setOf(ListStatus.CURRENT, ListStatus.COMPLETED, ListStatus.REPEATING)
    }
}
