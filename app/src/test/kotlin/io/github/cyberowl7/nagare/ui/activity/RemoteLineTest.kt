package io.github.cyberowl7.nagare.ui.activity

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import org.junit.Test

class RemoteLineTest {
    private fun line(status: String, progress: String?) = remoteLine(RemoteActivity(1, Anime(1, AnimeTitle("Show")), status, progress, 0))

    @Test
    fun `AniList's words read as a sentence`() {
        assertThat(line("watched episode", "4")).isEqualTo("Watched episode 4")
        assertThat(line("watched episode", "4 - 5")).isEqualTo("Watched episodes 4–5")
        assertThat(line("plans to watch", null)).isEqualTo("Plans to watch")
    }
}
