package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ActivityBuilderTest {
    private val zone = ZoneOffset.UTC
    private val day = 86_400_000L
    private val now = LocalDate.of(2026, 11, 24).atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3_600_000L

    private fun show(id: Int, episodes: Int? = 12, nextEp: Int? = null, nextAt: Long? = null) =
        Anime(id, AnimeTitle(romaji = "A$id"), episodes = episodes, nextAiringEpisode = nextEp, nextAiringAtEpochSec = nextAt)

    private fun entry(id: Int, status: ListStatus, progress: Int, at: Long = now - day) = LibraryEntry(id, status, progress, updatedAt = at)

    private fun watched(id: Int, ep: Int, at: Long) = EpisodeProgress(id, ep, 1_400_000, 1_400_000, watched = true, updatedAt = at)

    @Test
    fun `unfinished shows say how far behind they are, most recent first`() {
        val airing = show(1, episodes = 24, nextEp = 9, nextAt = now / 1000 + 3_600) // 8 out
        val finishedAiring = show(2, episodes = 12)
        val caughtUp = show(3, episodes = 24, nextEp = 6, nextAt = now / 1000 + 7_200) // 5 out, 5 watched
        val feed = ActivityBuilder.build(
            library = listOf(
                entry(1, ListStatus.CURRENT, 5, at = now - 3 * day) to airing,
                entry(2, ListStatus.CURRENT, 10, at = now - 2 * day) to finishedAiring,
                entry(3, ListStatus.CURRENT, 5) to caughtUp,
            ),
            history = listOf(EpisodeProgress(1, 6, 600_000, 1_400_000, watched = false, updatedAt = now - 60_000)),
            anime = emptyMap(), nowMs = now, zone = zone,
        )
        assertThat(feed.unfinished.map { it.anime.id }).containsExactly(1, 2).inOrder()
        with(feed.unfinished[0]) {
            assertThat(behind).isEqualTo(3) // episodes 6, 7 and 8
            assertThat(nextEpisode).isEqualTo(6)
            assertThat(progress?.positionMs).isEqualTo(600_000)
        }
        assertThat(feed.unfinished[1].behind).isEqualTo(2)
        assertThat(feed.unfinished[1].progress).isNull()
        // Caught-up shows aren't unfinished, but their next episode is upcoming.
        assertThat(feed.upcoming.map { it.anime.id }).containsExactly(1, 3).inOrder()
    }

    @Test
    fun `completed, dropped and planned shows are not unfinished`() {
        val feed = ActivityBuilder.build(
            library = listOf(
                entry(1, ListStatus.COMPLETED, 12) to show(1),
                entry(2, ListStatus.DROPPED, 3) to show(2),
                entry(3, ListStatus.PLANNING, 0) to show(3),
            ),
            history = listOf(watched(2, 3, now - day)), anime = emptyMap(), nowMs = now, zone = zone,
        )
        assertThat(feed.unfinished).isEmpty()
    }

    @Test
    fun `history without a list entry still counts`() {
        val feed = ActivityBuilder.build(
            library = emptyList(), history = listOf(watched(7, 1, now - day)),
            anime = mapOf(7 to show(7, episodes = 3)), nowMs = now, zone = zone,
        )
        assertThat(feed.unfinished.single().nextEpisode).isEqualTo(2)
        assertThat(feed.unfinished.single().behind).isEqualTo(2)
    }

    @Test
    fun `timeline groups by day, collapses episode runs and shows finished shows`() {
        val today = now - 3_600_000
        val feed = ActivityBuilder.build(
            library = listOf(entry(1, ListStatus.COMPLETED, 12, at = today) to show(1)),
            history = listOf(
                watched(1, 10, today - 300_000), watched(1, 11, today - 200_000), watched(1, 12, today - 100_000),
                watched(2, 4, now - day), watched(2, 7, now - day + 1),
            ),
            anime = mapOf(2 to show(2)), nowMs = now, zone = zone,
        )
        assertThat(feed.timeline.map { it.day }).containsExactly(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 23)).inOrder()
        val todayEvents = feed.timeline[0].events
        assertThat(todayEvents.first()).isInstanceOf(TimelineEvent.Finished::class.java)
        assertThat(todayEvents[1]).isEqualTo(TimelineEvent.Watched(show(1), 10, 12, today - 100_000))
        val yesterday = feed.timeline[1].events.filterIsInstance<TimelineEvent.Watched>().map { it.from to it.to }
        assertThat(yesterday).containsExactly(4 to 4, 7 to 7)
    }

    @Test
    fun `a rewatch shows up in continue watching, from its own progress`() {
        val firstRun = (1..12).map { watched(1, it, now - 30 * day + it) }
        val rewatching = EpisodeProgress(1, 4, 300_000, 1_400_000, watched = true, updatedAt = now - 60_000)
        val feed = ActivityBuilder.build(
            library = listOf(entry(1, ListStatus.REPEATING, 3) to show(1)),
            history = firstRun.filter { it.episode != 4 } + rewatching,
            anime = emptyMap(), nowMs = now, zone = zone,
        )
        with(feed.unfinished.single()) {
            assertThat(nextEpisode).isEqualTo(4)
            assertThat(progress?.positionMs).isEqualTo(300_000)
            assertThat(behind).isEqualTo(9)
        }
    }
}

