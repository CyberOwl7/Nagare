package io.github.cyberowl7.nagare.ui.library

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.repo.LibraryItem
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import org.junit.Test

class LibrarySearchTest {
    private fun item(id: Int, status: ListStatus, title: String?) =
        LibraryItem(LibraryEntry(id, status, 0, updatedAt = 0), title?.let { Anime(id = id, title = AnimeTitle(romaji = it)) })

    private val items = listOf(
        item(1, ListStatus.CURRENT, "Frieren"),
        item(2, ListStatus.PLANNING, "Monster"),
        item(3, ListStatus.CURRENT, "Mushishi"),
        item(4, ListStatus.CURRENT, null),
    )

    private fun LibrarySearch.ids(status: ListStatus) = byStatus[status].orEmpty().map { it.first.entry.anilistId }

    @Test fun `without a search each list has its own shows, in the library's order`() {
        val all = LibrarySearch.of(items, "")
        assertThat(all.ids(ListStatus.CURRENT)).containsExactly(1, 3).inOrder()
        assertThat(all.ids(ListStatus.PLANNING)).containsExactly(2)
        assertThat(all.ids(ListStatus.DROPPED)).isEmpty()
    }

    @Test fun `a search keeps only the lists with a match`() {
        val found = LibrarySearch.of(items, "monster")
        assertThat(found.byStatus.keys).containsExactly(ListStatus.PLANNING)
        assertThat(found.ids(ListStatus.PLANNING)).containsExactly(2)
    }
}
