package io.github.cyberowl7.nagare.core.model

/** Numbers for the top of History, from what was played in Nagare. */
data class WatchStats(
    /** Time spent watching: the whole length of each watched episode, the part played of the others. */
    val watchedMs: Long,
    /** Episodes counted as watched. */
    val episodes: Int,
    /** Shows with at least one watched episode. */
    val shows: Int,
    /** Episodes watched per week, over the last [RECENT_WEEKS] weeks. */
    val perWeek: Double,
    /** The genres of the most watched episodes, most first (at most [TOP_GENRES]). */
    val topGenres: List<String>,
) {
    val isEmpty: Boolean get() = episodes == 0 && watchedMs == 0L

    companion object {
        const val RECENT_WEEKS = 4
        const val TOP_GENRES = 3
        private const val WEEK_MS = 7 * 86_400_000L

        /**
         * From every episode's [progress] and each show's [genres]. An episode marked watched without being played has
         * no length, so it counts as an episode but adds no time.
         */
        fun of(progress: List<EpisodeProgress>, genres: Map<Int, List<String>>, nowMs: Long): WatchStats {
            val watched = progress.filter { it.watched }
            val time = progress.sumOf { p ->
                when {
                    p.durationMs <= 0 -> 0L
                    p.watched -> p.durationMs
                    else -> p.positionMs.coerceIn(0, p.durationMs)
                }
            }
            val since = nowMs - RECENT_WEEKS * WEEK_MS
            val recent = watched.count { it.updatedAt in since..nowMs }
            val perShow = watched.groupingBy { it.anilistId }.eachCount()
            val top = perShow.entries
                .flatMap { (id, count) -> genres[id].orEmpty().map { it to count } }
                .groupBy({ it.first }, { it.second })
                .mapValues { it.value.sum() }
                .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(TOP_GENRES).map { it.key }
            return WatchStats(
                watchedMs = time,
                episodes = watched.size,
                shows = perShow.size,
                perWeek = recent.toDouble() / RECENT_WEEKS,
                topGenres = top,
            )
        }
    }
}
