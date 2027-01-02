package io.github.cyberowl7.nagare.ui.details

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import org.junit.Test

class DownloadedMarksTest {
    private fun entry(hash: String, show: Int, episode: Int) = DownloadedEpisode(hash, show, episode, "Show · Episode $episode", 1, 0)

    @Test
    fun `marks this show's episodes whose files are still there`() {
        val list = listOf(entry("a", 1, 1), entry("gone", 1, 2), entry("b", 1, 3), entry("a", 2, 4))
        assertThat(list.onDisk(1) { it != "gone" }).containsExactly(1, 3)
    }
}
