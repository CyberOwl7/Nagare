package io.github.cyberowl7.nagare.ui.downloads

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import org.junit.Test

/** Episodes of one batch torrent share its folder: each shows its own size, and the torrent counts once. */
class KeptDownloadsTest {
    private fun ep(hash: String, episode: Int, size: Long) = DownloadedEpisode(hash, 1, episode, "Show · Episode $episode", size, episode.toLong())

    private val gb = 1L shl 30

    @Test
    fun `a batch torrent counts once, and each episode shows its own size`() {
        val entries = listOf(ep("batch", 1, gb), ep("batch", 2, gb), ep("batch", 3, gb), ep("single", 9, 2 * gb))
        val disk = mapOf("batch" to 12 * gb, "single" to 2 * gb)
        val (kept, total) = keptDownloads(entries) { disk[it] ?: 0 }
        assertThat(total).isEqualTo(14 * gb)
        assertThat(kept.filter { it.entry.infoHash == "batch" }.map { it.bytes }).containsExactly(gb, gb, gb)
        assertThat(kept.first { it.entry.infoHash == "batch" }.torrentBytes).isEqualTo(12 * gb)
        assertThat(kept.first { it.entry.infoHash == "batch" }.othersInTorrent).isEqualTo(2)
        assertThat(kept.first { it.entry.episode == 9 }.othersInTorrent).isEqualTo(0)
    }

    @Test
    fun `a single episode shows what's on disk, and what's gone isn't listed`() {
        val entries = listOf(ep("one", 1, 0), ep("gone", 2, gb))
        val (kept, total) = keptDownloads(entries) { if (it == "one") 700L else 0L }
        assertThat(kept.map { it.entry.episode }).containsExactly(1)
        assertThat(kept.single().bytes).isEqualTo(700L)
        assertThat(total).isEqualTo(700L)
    }

    @Test
    fun `an episode's recorded size never exceeds its torrent's`() {
        val entries = listOf(ep("batch", 1, 5 * gb), ep("batch", 2, 0))
        val (kept, _) = keptDownloads(entries) { gb }
        assertThat(kept.map { it.bytes }).containsExactly(gb, gb)
    }
}
