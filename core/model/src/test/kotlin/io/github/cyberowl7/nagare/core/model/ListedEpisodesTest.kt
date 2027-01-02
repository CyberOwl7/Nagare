package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ListedEpisodesTest {
    private val show = Anime(1, AnimeTitle("Show"), episodes = 12)

    @Test
    fun `lists the episodes that are out, with the names that are known`() {
        val airing = show.copy(nextAiringEpisode = 4)
        val listed = airing.listed(listOf(Episode(2, title = "Two"), Episode(5, title = "Not out yet")))
        assertThat(listed.map { it.number to it.title }).containsExactly(1 to null, 2 to "Two", 3 to null).inOrder()
    }

    @Test
    fun `without a count from AniList, the metadata's own decides`() {
        assertThat(show.copy(episodes = null).listed(listOf(Episode(1), Episode(3))).map { it.number }).containsExactly(1, 2, 3).inOrder()
        assertThat(show.copy(episodes = null).listed(emptyList())).isEmpty()
    }
}
