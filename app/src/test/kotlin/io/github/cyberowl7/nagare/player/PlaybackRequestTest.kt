package io.github.cyberowl7.nagare.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaybackRequestTest {
    @Test
    fun `a title splits into the show and which episode`() {
        assertThat(PlaybackRequest.split("Show · Episode 3")).isEqualTo("Show" to "Episode 3")
        assertThat(PlaybackRequest.split("A · Episode of Life · Episode 12")).isEqualTo("A · Episode of Life" to "Episode 12")
        assertThat(PlaybackRequest.split("Glass Harbor · Movie")).isEqualTo("Glass Harbor" to "Movie")
        // One without either, as downloads from before they had titles.
        assertThat(PlaybackRequest.split("New episode")).isEqualTo("New episode" to null)
        assertThat(PlaybackRequest.split("Fate · Zero")).isEqualTo("Fate · Zero" to null)
    }

    @Test
    fun `the next episode's title names the same show`() {
        assertThat(PlaybackRequest.retitle(PlaybackRequest.title("Fate · Zero", 3, isMovie = false), 4, isMovie = false)).isEqualTo("Fate · Zero · Episode 4")
    }

    @Test
    fun `episodes of a batch are one download, direct links only when they're the same`() {
        val batch = PlaybackRequest(1, 3, "", infoHash = "a", fileIdx = 2)
        assertThat(batch.sameDownload(batch.copy(episode = 4, fileIdx = 3))).isTrue()
        assertThat(batch.sameDownload(batch.copy(infoHash = "b"))).isFalse()
        val link = PlaybackRequest(1, 3, "", url = "https://a/3")
        assertThat(link.sameDownload(link.copy())).isTrue()
        assertThat(link.sameDownload(link.copy(url = "https://a/4"))).isFalse()
        assertThat(link.sameDownload(batch)).isFalse()
    }
}
