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
    fun `an episode without a recorded size shows what its torrent holds beyond the others`() {
        val entries = listOf(ep("one", 1, 0), ep("gone", 2, gb), ep("batch", 3, 0), ep("batch", 4, gb))
        val disk = mapOf("one" to 700L, "batch" to 3 * gb)
        val (kept, total) = keptDownloads(entries) { disk[it] ?: 0L }
        assertThat(kept.map { it.entry.episode }).containsExactly(1, 3, 4)
        assertThat(kept.first { it.entry.episode == 1 }.bytes).isEqualTo(700L)
        assertThat(kept.first { it.entry.episode == 3 }.bytes).isEqualTo(2 * gb)
        assertThat(total).isEqualTo(700L + 3 * gb)
    }

    @Test
    fun `a single episode shows its own size, not what else of its torrent is cached`() {
        val (kept, total) = keptDownloads(listOf(ep("batch", 2, gb))) { 4 * gb }
        assertThat(kept.single().bytes).isEqualTo(gb)
        assertThat(total).isEqualTo(4 * gb)
    }

    @Test
    fun `an episode's recorded size never exceeds its torrent's`() {
        val (kept, _) = keptDownloads(listOf(ep("batch", 1, 5 * gb))) { gb }
        assertThat(kept.single().bytes).isEqualTo(gb)
    }

    @Test
    fun `a title splits into the show and its episode`() {
        assertThat(splitTitle("Show · Episode 3")).isEqualTo("Show" to "Episode 3")
        assertThat(splitTitle("A · Episode of Life · Episode 12")).isEqualTo("A · Episode of Life" to "Episode 12")
        assertThat(splitTitle("Glass Harbor")).isEqualTo("Glass Harbor" to null)
    }
}
