package io.github.cyberowl7.nagare.ui.components

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Test

class MetaLineTest {
    private val show = Anime(id = 1, title = AnimeTitle(romaji = "Show"), format = AnimeFormat.TV, seasonYear = 2024, averageScore = 86)

    @Test
    fun `scores are out of ten`() {
        assertThat(metaLine(show)).isEqualTo("2024 · TV · ★ 8.6")
        assertThat(show.copy(averageScore = 100).starScore).isEqualTo("★ 10.0")
        assertThat(show.copy(averageScore = 7).starScore).isEqualTo("★ 0.7")
        assertThat(metaLine(show.copy(averageScore = null))).isEqualTo("2024 · TV")
    }
}
