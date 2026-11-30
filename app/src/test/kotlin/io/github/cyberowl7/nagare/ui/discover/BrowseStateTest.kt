package io.github.cyberowl7.nagare.ui.discover

import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseStateTest {
    private fun show(id: Int) = Anime(id = id, title = AnimeTitle(romaji = "Show $id"))

    @Test
    fun `hidden shows are left out of See all`() {
        val state = BrowseState(items = listOf(show(1), show(2), show(3))).withoutHidden(setOf(2))
        assertEquals(listOf(1, 3), state.items.map { it.id })
    }

    @Test
    fun `paging counts every fetched show, hidden ones too`() {
        // A whole page of hidden shows still moves paging on.
        val state = BrowseState(items = listOf(show(1), show(2))).withoutHidden(setOf(1, 2))
        assertEquals(0, state.items.size)
        assertEquals(2, state.fetched)
    }
}
