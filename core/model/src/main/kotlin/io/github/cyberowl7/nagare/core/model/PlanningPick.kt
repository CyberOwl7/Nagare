package io.github.cyberowl7.nagare.core.model

import kotlin.random.Random

/**
 * "Pick something for me" in the Planning list: a show at random, likelier the better AniList rates it and the more
 * of the user's favourite genres it has.
 */
object PlanningPick {
    /** Without a score, a show counts as middling. */
    private const val DEFAULT_SCORE = 60

    /** How much each favourite genre adds: a show with two of them is twice as likely as one with none. */
    private const val PER_GENRE = 0.5

    fun weight(anime: Anime, favouriteGenres: List<String>): Double {
        val score = (anime.averageScore ?: DEFAULT_SCORE).coerceIn(1, 100) / 100.0
        val matches = anime.genres.count { it in favouriteGenres }
        return score * score * (1.0 + PER_GENRE * matches)
    }

    /** One of [shows], not [avoid] (the one just offered) when there's another; null when there are none. */
    fun pick(shows: List<Anime>, favouriteGenres: List<String>, random: Random = Random.Default, avoid: Int? = null): Anime? {
        val pool = shows.filter { it.id != avoid }.ifEmpty { shows }
        if (pool.isEmpty()) return null
        val weights = pool.map { weight(it, favouriteGenres) }
        var r = random.nextDouble() * weights.sum()
        pool.forEachIndexed { i, anime ->
            r -= weights[i]
            if (r <= 0) return anime
        }
        return pool.last()
    }
}
