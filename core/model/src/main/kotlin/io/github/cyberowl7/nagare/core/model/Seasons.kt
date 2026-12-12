package io.github.cyberowl7.nagare.core.model

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * The seasons of one show, as one series rather than AniList's separate entries: [seasons] in watch order (TV and
 * ONA entries linked by prequel/sequel), and [extras] (movies, OVAs, specials) attached to any of them.
 */
data class SeasonChain(val seasons: List<Anime>, val extras: List<Anime>) {
    /** 1-based season number of [anilistId], or null when it isn't one of the main seasons. */
    fun seasonNumber(anilistId: Int): Int? = seasons.indexOfFirst { it.id == anilistId }.takeIf { it >= 0 }?.plus(1)

    companion object {
        private val SEASON_FORMATS = setOf(AnimeFormat.TV, AnimeFormat.TV_SHORT, AnimeFormat.ONA)
        private val EXTRA_TYPES = setOf(RelationType.SIDE_STORY, RelationType.SUMMARY, RelationType.PARENT, RelationType.SEQUEL, RelationType.PREQUEL)

        fun isSeason(anime: Anime) = anime.format in SEASON_FORMATS

        /**
         * Builds the chain around [start] by following prequels back and sequels forward, through at most [maxHops]
         * lookups each way. [details] fetches (and should cache) one entry's details. Movies or OVAs that sit between
         * two seasons don't break the chain: they become extras and the walk continues through them.
         */
        suspend fun build(start: AnimeDetails, maxHops: Int = 10, details: suspend (Int) -> AnimeDetails?): SeasonChain {
            // Each direction keeps its own visited set: the two walks run at the same time.
            suspend fun walk(type: RelationType): List<AnimeDetails> {
                val visited = mutableSetOf(start.anime.id)
                val out = mutableListOf<AnimeDetails>()
                var current = start
                repeat(maxHops) {
                    // Some entries have several prequels/sequels (a recap, a movie); follow the next season first.
                    val next = current.relations.filter { it.type == type && it.anime.id !in visited }
                        .sortedByDescending { isSeason(it.anime) }.firstOrNull()?.anime ?: return out
                    val d = details(next.id) ?: return out
                    visited += d.anime.id
                    out += d
                    current = d
                }
                return out
            }

            // Prequels and sequels are fetched side by side, so a long chain takes the time of its longer side.
            val (prequels, sequels) = coroutineScope {
                val back = async { walk(RelationType.PREQUEL) }
                walk(RelationType.SEQUEL).let { back.await() to it }
            }
            val before = prequels.reversed()
            // A broken chain that loops round is listed once, on the prequel side (as when the walks ran in turn).
            val after = sequels.filter { s -> prequels.none { it.anime.id == s.anime.id } }
            val ordered = before + start + after
            val seasons = ordered.map { it.anime }.filter(::isSeason)
            val seasonIds = seasons.map { it.id }.toSet()
            val extras = (ordered.map { it.anime }.filterNot(::isSeason) +
                ordered.flatMap { d -> d.relations.filter { it.type in EXTRA_TYPES }.map { it.anime } })
                .filter { it.id !in seasonIds && !isSeason(it) && it.format != AnimeFormat.MUSIC }
                .distinctBy { it.id }
            // A lone movie or OVA is its own "season" so the page still has something to select.
            return if (seasons.isEmpty()) SeasonChain(listOf(start.anime), extras.filter { it.id != start.anime.id })
            else SeasonChain(seasons, extras)
        }
    }
}
