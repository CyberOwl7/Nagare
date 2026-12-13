package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WatchStatsTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun p(id: Int, ep: Int, pos: Long, dur: Long, watched: Boolean, daysAgo: Int) =
        EpisodeProgress(id, ep, pos, dur, watched, now - daysAgo * day)

    @Test
    fun `counts time, episodes, pace and genres`() {
        val progress = listOf(
            p(1, 1, 1_440_000, 1_440_000, watched = true, daysAgo = 1),
            p(1, 2, 1_400_000, 1_440_000, watched = true, daysAgo = 2),
            p(1, 3, 600_000, 1_440_000, watched = false, daysAgo = 0),
            p(2, 1, 0, 0, watched = true, daysAgo = 60), // marked watched, never played
            p(3, 1, 1_440_000, 1_440_000, watched = true, daysAgo = 3),
        )
        val genres = mapOf(1 to listOf("Action", "Comedy"), 2 to listOf("Drama"), 3 to listOf("Comedy", "Romance"))
        val s = WatchStats.of(progress, genres, now)
        assertThat(s.watchedMs).isEqualTo(1_440_000L * 3 + 600_000)
        assertThat(s.episodes).isEqualTo(4)
        assertThat(s.shows).isEqualTo(3)
        assertThat(s.perWeek).isEqualTo(3.0 / WatchStats.RECENT_WEEKS)
        assertThat(s.topGenres).containsExactly("Comedy", "Action", "Drama").inOrder()
    }

    @Test
    fun `nothing played is empty`() {
        assertThat(WatchStats.of(emptyList(), emptyMap(), now).isEmpty).isTrue()
    }
}
