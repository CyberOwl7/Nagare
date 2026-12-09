package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReleaseAlertsTest {
    private val now = 1_800_000_000L
    private val settings = ReleaseAlertSettings(remindBeforeMinutes = 30)

    private fun airing(id: Int, nextEp: Int, nextAt: Long) =
        Anime(id, AnimeTitle(romaji = "A$id"), episodes = 12, nextAiringEpisode = nextEp, nextAiringAtEpochSec = nextAt)

    private fun entry(id: Int, progress: Int, status: ListStatus = ListStatus.CURRENT) = LibraryEntry(id, status, progress, updatedAt = 0)

    @Test
    fun `aired episode comes from the schedule once its time passed`() {
        assertThat(ReleaseAlerts.airedEpisode(airing(1, 5, now + 60), now)).isEqualTo(4)
        assertThat(ReleaseAlerts.airedEpisode(airing(1, 5, now - 60), now)).isEqualTo(5)
        assertThat(ReleaseAlerts.airedEpisode(airing(1, 1, now + 60), now)).isNull()
        assertThat(ReleaseAlerts.airedEpisode(Anime(1, AnimeTitle(), episodes = 12), now)).isNull() // no schedule
        val finished = Anime(1, AnimeTitle(), status = AiringStatus.FINISHED, episodes = 12)
        assertThat(ReleaseAlerts.airedEpisode(finished, now)).isEqualTo(12)
    }

    @Test
    fun `a season finale is announced once AniList drops the next airing`() {
        val finale = Anime(1, AnimeTitle(romaji = "A1"), status = AiringStatus.FINISHED, episodes = 12)
        val plan = ReleaseAlerts.plan(listOf(entry(1, 11) to finale), emptySet(), mapOf(1 to AiredSnapshot(11, 0)), emptySet(), now, settings)
        assertThat(plan.alerts.map { it.key }).containsExactly("aired:1:12")
        assertThat(plan.streamChecks.map { it.episode }).containsExactly(12)
    }

    @Test
    fun `a reminder goes out on the last check before it's due, not only inside its window`() {
        val s = ReleaseAlertSettings(remindBeforeMinutes = 15, checkIntervalMinutes = 30)
        val known = mapOf(1 to AiredSnapshot(4, 0))
        // The next check (in 30 min) would be 10 min before airing: too late for a 15-minute reminder, so now.
        val soon = ReleaseAlerts.plan(listOf(entry(1, 4) to airing(1, 5, now + 40 * 60)), emptySet(), known, emptySet(), now, s)
        assertThat(soon.alerts.map { it.key }).containsExactly("remind:1:5")
        // The next check still comes in time.
        val later = ReleaseAlerts.plan(listOf(entry(1, 4) to airing(1, 5, now + 50 * 60)), emptySet(), known, emptySet(), now, s)
        assertThat(later.alerts).isEmpty()
    }

    @Test
    fun `first sight records the show without alerts`() {
        val plan = ReleaseAlerts.plan(listOf(entry(1, 0) to airing(1, 5, now + 86_400)), emptySet(), emptyMap(), emptySet(), now, settings)
        assertThat(plan.alerts).isEmpty()
        assertThat(plan.streamChecks).isEmpty() // a backlog isn't "new"
        assertThat(plan.snapshots).containsExactly(1, AiredSnapshot(4, 0))
    }

    @Test
    fun `a newly aired episode is announced once and its streams are looked for`() {
        val known = mapOf(1 to AiredSnapshot(4, 0))
        val shows = listOf(entry(1, 4) to airing(1, 5, now - 120))
        val plan = ReleaseAlerts.plan(shows, emptySet(), known, emptySet(), now, settings)
        assertThat(plan.alerts.map { it.key }).containsExactly("aired:1:5")
        assertThat(plan.streamChecks.map { it.episode }).containsExactly(5)
        assertThat(plan.snapshots[1]).isEqualTo(AiredSnapshot(5, now))

        // Next run: nothing new to announce, still looking for a stream until one is posted or it gets too old.
        val again = ReleaseAlerts.plan(shows, emptySet(), plan.snapshots, setOf("aired:1:5"), now + 600, settings)
        assertThat(again.alerts).isEmpty()
        assertThat(again.streamChecks).hasSize(1)
        val ready = ReleaseAlerts.plan(shows, emptySet(), plan.snapshots, setOf("aired:1:5", "ready:1:5"), now + 600, settings)
        assertThat(ready.streamChecks).isEmpty()
        val late = ReleaseAlerts.plan(shows, emptySet(), plan.snapshots, setOf("aired:1:5"), now + 4 * 86_400, settings)
        assertThat(late.streamChecks).isEmpty()
    }

    @Test
    fun `watched, muted, dropped and movies are left out`() {
        val known = mapOf(1 to AiredSnapshot(4, 0), 2 to AiredSnapshot(4, 0), 3 to AiredSnapshot(4, 0))
        val shows = listOf(
            entry(1, 5) to airing(1, 5, now - 60), // already watched episode 5: aired alert yes, stream check no
            entry(2, 0) to airing(2, 5, now - 60), // muted
            entry(3, 0, ListStatus.DROPPED) to airing(3, 5, now - 60),
        )
        val plan = ReleaseAlerts.plan(shows, setOf(2), known, emptySet(), now, settings)
        assertThat(plan.alerts.map { it.key }).containsExactly("aired:1:5")
        assertThat(plan.streamChecks).isEmpty()
    }

    @Test
    fun `reminds before airing within the lead time`() {
        val shows = listOf(entry(1, 4) to airing(1, 5, now + 20 * 60))
        val plan = ReleaseAlerts.plan(shows, emptySet(), mapOf(1 to AiredSnapshot(4, 0)), emptySet(), now, settings)
        assertThat(plan.alerts.single()).isInstanceOf(ReleaseAlert.Reminder::class.java)
        val far = ReleaseAlerts.plan(listOf(entry(1, 4) to airing(1, 5, now + 3600)), emptySet(), emptyMap(), emptySet(), now, settings)
        assertThat(far.alerts).isEmpty()
    }

    @Test
    fun `stream thresholds`() {
        fun torrent(q: Quality, seeders: Int?, group: String? = null, tags: Set<StreamTag> = emptySet()) =
            Stream("a", "A", StreamSource.Torrent("abc"), "", "", quality = q, seeders = seeders, releaseGroup = group, tags = tags)
        val s = ReleaseAlertSettings(minQuality = Quality.P1080, minSeeders = 10)
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P1080, 25), s, emptyList())).isTrue()
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P1080, 3), s, emptyList())).isFalse()
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P720, 300), s, emptyList())).isFalse()
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P1080, 0, tags = setOf(StreamTag.CACHED)), s, emptyList())).isTrue()
        val groups = s.copy(preferredGroupsOnly = true)
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P1080, 50, "SubsPlease"), groups, listOf("subsplease"))).isTrue()
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.P1080, 50, "Other"), groups, listOf("SubsPlease"))).isFalse()
        assertThat(ReleaseAlerts.meetsThreshold(torrent(Quality.UNKNOWN, 50), s.copy(minQuality = Quality.UNKNOWN), emptyList())).isTrue()
    }

    @Test
    fun `background downloads look for streams even with ready notifications off`() {
        val known = mapOf(1 to AiredSnapshot(5, now - 600))
        val shows = listOf(entry(1, 4) to airing(1, 6, now + 86_400))
        val quiet = ReleaseAlertSettings(onAir = false, whenStreamable = false)
        assertThat(quiet.enabled).isFalse()
        assertThat(ReleaseAlerts.plan(shows, emptySet(), known, emptySet(), now, quiet).streamChecks).isEmpty()
        val downloading = quiet.copy(autoDownload = true)
        assertThat(downloading.enabled).isTrue()
        assertThat(ReleaseAlerts.plan(shows, emptySet(), known, emptySet(), now, downloading).streamChecks.map { it.episode }).containsExactly(5)
    }

    @Test
    fun `with every list status unticked only reminded shows alert`() {
        fun finale(id: Int) = Anime(id, AnimeTitle(romaji = "A$id"), status = AiringStatus.FINISHED, episodes = 12)
        val shows = listOf(entry(1, 11) to finale(1), entry(2, 11) to finale(2))
        val known = mapOf(1 to AiredSnapshot(11, 0), 2 to AiredSnapshot(11, 0))
        val (s, quiet) = ReleaseAlerts.forReminders(settings.copy(statuses = emptySet()), listed = setOf(1, 2), reminded = setOf(1))
        val plan = ReleaseAlerts.plan(shows, quiet, known, emptySet(), now, s)
        assertThat(plan.alerts.map { it.key }).containsExactly("aired:1:12")
        assertThat(ReleaseAlerts.forReminders(settings, setOf(1, 2), setOf(1))).isEqualTo(settings to emptySet<Int>())
    }
}
