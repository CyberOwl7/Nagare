package io.github.cyberowl7.nagare.ui.library

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Test

class EpisodesLineTest {
    private fun anime(episodes: Int?, format: AnimeFormat = AnimeFormat.TV) =
        Anime(id = 1, title = AnimeTitle(romaji = "Show"), format = format, episodes = episodes)

    @Test
    fun `says how far along a show is`() {
        assertThat(episodesLine(anime(24), watched = 5)).isEqualTo("5 / 24 episodes")
        assertThat(episodesLine(anime(24), watched = 0)).isEqualTo("24 episodes")
        assertThat(episodesLine(anime(1), watched = 0)).isEqualTo("1 episode")
        // Still airing with no end announced.
        assertThat(episodesLine(anime(null), watched = 1090)).isEqualTo("1090 watched")
        assertThat(episodesLine(anime(null), watched = 0)).isEqualTo("TV")
        assertThat(episodesLine(anime(1, AnimeFormat.MOVIE), watched = 1)).isEqualTo("Movie")
    }
}
