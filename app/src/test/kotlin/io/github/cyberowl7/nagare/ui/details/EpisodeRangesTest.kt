package io.github.cyberowl7.nagare.ui.details

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Episode
import org.junit.Test

class EpisodeRangesTest {
    private fun ranges(count: Int) = episodeRanges((1..count).map { Episode(number = it) }).map { r -> r.first().number..r.last().number }

    @Test
    fun `a long show's episodes come in fifties, a shorter one's in one list`() {
        assertThat(ranges(0)).isEmpty()
        assertThat(ranges(24)).containsExactly(1..24)
        assertThat(ranges(60)).containsExactly(1..60)
        assertThat(ranges(61)).containsExactly(1..50, 51..61).inOrder()
        assertThat(ranges(150)).containsExactly(1..50, 51..100, 101..150).inOrder()
    }
}
