package io.github.cyberowl7.nagare.ui.details

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RatingPromptsTest {
    @Test
    fun `the newest dismissal is kept and the oldest goes past the cap`() {
        val full = (1..RatingPrompts.MAX).toList()
        val after = RatingPrompts.keep(full, 9_999)
        assertThat(after).hasSize(RatingPrompts.MAX)
        assertThat(after.last()).isEqualTo(9_999)
        assertThat(after).doesNotContain(1)
        assertThat(after).contains(2)
    }

    @Test
    fun `dismissing a show again moves it to the newest end without repeating it`() {
        assertThat(RatingPrompts.keep(listOf(1, 2, 3), 1)).containsExactly(2, 3, 1).inOrder()
    }
}
