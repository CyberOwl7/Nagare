package io.github.cyberowl7.nagare.ui.details

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EpisodesOutTest {
    @Test
    fun `says how many are out only while more are coming`() {
        assertThat(episodesOut(8, total = 24)).isEqualTo("8 of 24 episodes out")
        assertThat(episodesOut(12, total = 12)).isEqualTo("12 episodes")
        assertThat(episodesOut(1, total = 1)).isEqualTo("1 episode")
        // No end announced, or more out than announced.
        assertThat(episodesOut(1090, total = null)).isEqualTo("1090 episodes")
        assertThat(episodesOut(13, total = 12)).isEqualTo("13 episodes")
    }
}
