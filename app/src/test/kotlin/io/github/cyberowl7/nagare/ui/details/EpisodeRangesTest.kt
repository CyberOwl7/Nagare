package io.github.cyberowl7.nagare.ui.details

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import org.junit.Test

class EpisodeRangesTest {
    private fun ranges(count: Int) = episodeRanges((1..count).map { Episode(number = it) }).map { r -> r.first().number..r.last().number }

    @Test
    fun `a long show's episodes come in fifties, a shorter one's in one list`() {
        assertThat(ranges(0)).isEmpty()
        assertThat(ranges(24)).containsExactly(1..24)
        assertThat(ranges(60)).containsExactly(1..60)
        assertThat(ranges(61)).containsExactly(1..50, 51..61).inOrder()
        assertThat(ranges(150)).containsExactly(1..50, 51..100, 101..150).inOrder()
    }

    /** The range the page opens on, for a show with [out] episodes out and [watched] of them watched. */
    private fun opensOn(out: Int, watched: Int, status: AiringStatus, list: ListStatus = ListStatus.CURRENT): IntRange {
        val airing = status == AiringStatus.RELEASING
        val anime = Anime(1, AnimeTitle("Show"), status = status, episodes = out.takeIf { !airing }, nextAiringEpisode = (out + 1).takeIf { airing })
        val state = DetailsState(anime, entry = LibraryEntry(1, list, watched, updatedAt = 0))
        val ranges = episodeRanges((1..out).map { Episode(number = it) })
        return ranges[rangeAt(ranges, state.openAtEpisode)].let { it.first().number..it.last().number }
    }

    @Test
    fun `the page opens at the episodes the user is up to`() {
        assertThat(opensOn(1100, watched = 0, AiringStatus.RELEASING)).isEqualTo(1..50)
        assertThat(opensOn(1100, watched = 49, AiringStatus.RELEASING)).isEqualTo(1..50)
        assertThat(opensOn(1100, watched = 50, AiringStatus.RELEASING)).isEqualTo(51..100)
        // Caught up: the newest ones, with the next one to air under them.
        assertThat(opensOn(1100, watched = 1100, AiringStatus.RELEASING)).isEqualTo(1051..1100)
        // A finished show watched to its end is offered from the start again, and so is a rewatch.
        assertThat(opensOn(150, watched = 150, AiringStatus.FINISHED, ListStatus.COMPLETED)).isEqualTo(1..50)
        assertThat(opensOn(1100, watched = 0, AiringStatus.RELEASING, ListStatus.REPEATING)).isEqualTo(1..50)
    }

    @Test
    fun `an episode past the ones listed is in the last range`() {
        val ranges = episodeRanges((1..120).map { Episode(number = it) })
        assertThat(rangeAt(ranges, 121)).isEqualTo(2)
        assertThat(rangeAt(ranges, null)).isEqualTo(0)
        assertThat(rangeAt(emptyList(), 5)).isEqualTo(0)
    }
}
