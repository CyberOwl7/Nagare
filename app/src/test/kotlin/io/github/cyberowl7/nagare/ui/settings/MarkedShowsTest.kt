package io.github.cyberowl7.nagare.ui.settings

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.ShowFlags
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Test

class MarkedShowsTest {
    private val names = mapOf(1 to "Zebra", 2 to "apple")
    private fun named(id: Int) = names[id]?.let { Anime(id, AnimeTitle(it)) to it }

    @Test
    fun `hidden and ignored shows are listed once each, by title`() {
        val shows = ShowFlags(hidden = setOf(1, 2), ignored = setOf(1, 3), remind = setOf(4)).marked(::named)
        assertThat(shows.map { it.title }).containsExactly("apple", "Show 3", "Zebra").inOrder()
        assertThat(shows.last().where).isEqualTo("Hidden from Discover · Ignored in Activity")
        assertThat(markedHint(shows)).isEqualTo("2 hidden, 2 ignored")
        assertThat(markedHint(emptyList())).isEqualTo("None")
    }
}
