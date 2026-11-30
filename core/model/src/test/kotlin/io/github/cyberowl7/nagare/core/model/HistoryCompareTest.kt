package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HistoryCompareTest {
    private val show = Anime(7, AnimeTitle(romaji = "Show"), episodes = 12)
    private val hour = 3_600_000L
    private val t0 = 1_700_000_000_000L

    private fun counted(id: Long, ep: Int, at: Long, synced: Boolean = true) =
        WatchEvent(id, show.id, ep, WatchEventType.COUNTED, null, at, synced)

    private fun remote(id: Long, progress: String?, atMs: Long, status: String = "watched episode") =
        RemoteActivity(id, show, status, progress, atMs / 1000)

    @Test
    fun `a counted episode is on AniList when an activity covers it within a day`() {
        val events = listOf(counted(1, 5, t0), counted(2, 6, t0 + hour), counted(3, 7, t0 + 2 * hour))
        val remote = listOf(remote(10, "5 - 6", t0 + hour + 60_000))
        val tags = HistoryCompare.localTags(events, remote)
        assertThat(tags[1]).containsExactly(HistoryTag.ON_ANILIST)
        assertThat(tags[2]).containsExactly(HistoryTag.ON_ANILIST)
        assertThat(tags[3]).containsExactly(HistoryTag.NOT_ON_ANILIST)
        // AniList's side: the activity has local events around it.
        assertThat(HistoryCompare.remoteTags(remote, events)[10]).isEmpty()
    }

    @Test
    fun `kept-local changes, rewatches, and AniList activity from elsewhere are tagged`() {
        val events = listOf(counted(1, 3, t0), counted(2, 3, t0 + 48 * hour), counted(3, 4, t0 + 49 * hour, synced = false))
        val remote = listOf(remote(20, "1 - 2", t0 - 72 * hour))
        val tags = HistoryCompare.localTags(events, remote)
        assertThat(tags[2]).contains(HistoryTag.REWATCH)
        assertThat(tags[3]).containsExactly(HistoryTag.LOCAL_ONLY) // not compared: it never went to AniList
        assertThat(HistoryCompare.remoteTags(remote, events)[20]).containsExactly(HistoryTag.NOT_IN_NAGARE)
    }

    @Test
    fun `without AniList nothing is compared`() {
        assertThat(HistoryCompare.localTags(listOf(counted(1, 1, t0)), null)[1]).isEmpty()
        assertThat(remote(1, "5 - 7", t0).episodes).isEqualTo(5..7)
        assertThat(remote(1, "9", t0).episodes).isEqualTo(9..9)
        assertThat(remote(1, null, t0, status = "completed").completes).isTrue()
    }
}
