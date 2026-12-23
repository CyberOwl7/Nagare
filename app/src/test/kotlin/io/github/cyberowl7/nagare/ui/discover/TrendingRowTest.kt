package io.github.cyberowl7.nagare.ui.discover

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Test

class TrendingRowTest {
    private fun shows(count: Int) = (1..count).map { Anime(id = it, title = AnimeTitle(romaji = "Show $it"), bannerUrl = "https://img.test/$it".takeIf { _ -> it != 2 }) }

    @Test
    fun `the banners are the first shows that have one, and the row below skips them`() {
        val trending = shows(20)
        val hero = heroShows(trending)
        assertThat(hero.map { it.id }).containsExactly(1, 3, 4, 5, 6, 7).inOrder()
        assertThat(withoutHero(trending, hero).map { it.id }).containsExactlyElementsIn(listOf(2) + (8..20)).inOrder()
    }

    @Test
    fun `a row that would be left too short keeps them`() {
        val trending = shows(10)
        assertThat(withoutHero(trending, heroShows(trending))).isEqualTo(trending)
    }
}
