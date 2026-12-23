package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProgressRulesTest {
    private fun entry(status: ListStatus, progress: Int) = LibraryEntry(1, status, progress, updatedAt = 0)

    @Test
    fun `finished threshold and resume position`() {
        assertThat(ProgressRules.isFinished(850, 1000)).isTrue()
        assertThat(ProgressRules.isFinished(849, 1000)).isFalse()
        assertThat(ProgressRules.isFinished(10, 0)).isFalse()
        assertThat(ProgressRules.resumePosition(5_000, 1_400_000)).isEqualTo(0)
        assertThat(ProgressRules.resumePosition(600_000, 1_400_000)).isEqualTo(600_000)
        assertThat(ProgressRules.resumePosition(1_390_000, 1_400_000)).isEqualTo(0)
    }

    @Test
    fun `first episode creates a watching entry`() {
        val e = ProgressRules.afterEpisodeFinished(null, 1, 1, 12, now = 5)
        assertThat(e).isEqualTo(LibraryEntry(1, ListStatus.CURRENT, 1, updatedAt = 5))
    }

    @Test
    fun `last episode completes, planning becomes watching, rewatch keeps progress`() {
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.CURRENT, 11), 1, 12, 12, 9)?.status)
            .isEqualTo(ListStatus.COMPLETED)
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.PLANNING, 0), 1, 1, 12, 9)?.status)
            .isEqualTo(ListStatus.CURRENT)
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.CURRENT, 5), 1, 3, 12, 9)).isNull()
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.COMPLETED, 12), 1, 12, 12, 9)).isNull()
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.REPEATING, 2), 1, 3, 12, 9)?.status)
            .isEqualTo(ListStatus.REPEATING)
        assertThat(ProgressRules.afterEpisodeFinished(entry(ListStatus.DROPPED, 2), 1, 3, null, 9)?.status)
            .isEqualTo(ListStatus.CURRENT)
    }

    @Test
    fun `marks made together end where marking one by one would`() {
        val starts = listOf(null) + listOf(ListStatus.CURRENT, ListStatus.PLANNING, ListStatus.REPEATING, ListStatus.PAUSED).map { entry(it, 3) } +
            entry(ListStatus.COMPLETED, 12)
        for (start in starts) for (total in listOf(12, null)) for (marks in listOf(1..12, 2..3, 5..5, 11..13)) {
            var oneByOne = start
            for (ep in marks) oneByOne = ProgressRules.afterEpisodeFinished(oneByOne, 1, ep, total, 9) ?: oneByOne
            val together = ProgressRules.afterMarks(start, 1, marks.associateWith { true }, total, 9)
            assertThat(together ?: start).isEqualTo(oneByOne)
            assertThat(together == null).isEqualTo(oneByOne == start)
        }
    }

    @Test
    fun `unmarking moves the progress back to before the first one it covers`() {
        val done = entry(ListStatus.COMPLETED, 12).copy(score = 8.0)
        assertThat(ProgressRules.afterMarks(done, 1, mapOf(12 to false, 10 to false), 12, 9))
            .isEqualTo(LibraryEntry(1, ListStatus.CURRENT, 9, 8.0, 9))
        // Past the progress: only the episode's own mark goes.
        assertThat(ProgressRules.afterMarks(entry(ListStatus.CURRENT, 3), 1, mapOf(5 to false), 12, 9)).isNull()
        assertThat(ProgressRules.afterMarks(null, 1, mapOf(5 to false), 12, 9)).isNull()
        // Both ways at once: the watched ones count first.
        assertThat(ProgressRules.afterMarks(entry(ListStatus.CURRENT, 3), 1, mapOf(6 to true, 2 to false), 12, 9)?.progress).isEqualTo(1)
        assertThat(ProgressRules.afterMarks(entry(ListStatus.CURRENT, 3), 1, emptyMap(), 12, 9)).isNull()
    }

    @Test
    fun `next episode respects available count`() {
        assertThat(ProgressRules.nextEpisode(3, 12)).isEqualTo(4)
        assertThat(ProgressRules.nextEpisode(12, 12)).isNull()
        assertThat(ProgressRules.nextEpisode(0, null)).isEqualTo(1)
    }

    @Test
    fun `available episodes for airing shows and movies`() {
        val airing = Anime(1, AnimeTitle("x"), episodes = 24, nextAiringEpisode = 8)
        assertThat(airing.availableEpisodes).isEqualTo(7)
        assertThat(Anime(2, AnimeTitle("m"), format = AnimeFormat.MOVIE).availableEpisodes).isEqualTo(1)
    }

    @Test
    fun `a rewatched episode is partway by the user's completion threshold`() {
        val rewatch = entry(ListStatus.REPEATING, 2)
        val row = EpisodeProgress(1, 3, positionMs = 900, durationMs = 1000, watched = true, updatedAt = 1)
        assertThat(ProgressRules.inProgress(rewatch, listOf(row), watchedUpTo = 2)).isNull()
        assertThat(ProgressRules.inProgress(rewatch, listOf(row), watchedUpTo = 2, threshold = 0.95f)).isEqualTo(row)
    }
}
