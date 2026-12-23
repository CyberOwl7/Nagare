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
}
