package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FeedLayoutTest {
    @Test
    fun `round-trips order, hidden rows and genres`() {
        val layout = FeedLayout()
            .toggle(FeedSection.FOR_YOU.name)
            .move(FeedSection.TOP_RATED.name, -10)
            .addGenre("Mecha")
        val parsed = FeedLayout.parse(layout.serialize())
        assertThat(parsed).isEqualTo(layout)
        assertThat(parsed.rows.first().section).isEqualTo(FeedSection.TOP_RATED)
        assertThat(parsed.isVisible(FeedSection.FOR_YOU)).isFalse()
        // Pinned genres go before the genre chips.
        assertThat(parsed.rows.map { it.key }.takeLast(2)).containsExactly("genre:Mecha", "GENRES").inOrder()
    }

    @Test
    fun `unknown tokens are dropped and new sections are appended`() {
        val parsed = FeedLayout.parse("TRENDING,BOGUS,-HERO,genre:")
        assertThat(parsed.rows.take(2).map { it.key }).containsExactly("TRENDING", "HERO").inOrder()
        assertThat(parsed.rows.map { it.section }).containsAtLeastElementsIn(FeedSection.entries)
        assertThat(parsed.rows.size).isEqualTo(FeedSection.entries.size)
    }

    @Test
    fun `genres are added once and can be removed`() {
        val layout = FeedLayout().addGenre("Drama").addGenre("drama").addGenre(" ")
        assertThat(layout.rows.count { it.genre != null }).isEqualTo(1)
        assertThat(layout.removeGenre("Drama")).isEqualTo(FeedLayout())
    }
}
