package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UsualOpeningTest {
    private val minute = 60_000L

    @Test
    fun `fits a regular episode, not a short or a film`() {
        assertThat(UsualOpening.fits(24 * minute, isMovie = false)).isTrue()
        assertThat(UsualOpening.fits(48 * minute, isMovie = false)).isTrue()
        assertThat(UsualOpening.fits(5 * minute, isMovie = false)).isFalse()
        assertThat(UsualOpening.fits(100 * minute, isMovie = true)).isFalse()
    }

    @Test
    fun `offered in the first minutes only`() {
        assertThat(UsualOpening.offeredAt(0, emptyList(), null)).isTrue()
        assertThat(UsualOpening.offeredAt(4 * minute, emptyList(), null)).isTrue()
        assertThat(UsualOpening.offeredAt(7 * minute, emptyList(), null)).isFalse()
    }

    @Test
    fun `a marked opening takes its place, another marked part doesn't`() {
        assertThat(UsualOpening.offeredAt(0, listOf(SkipSegment(SkipType.OPENING, minute, 2 * minute)), null)).isFalse()
        assertThat(UsualOpening.offeredAt(0, listOf(SkipSegment(SkipType.ENDING, 21 * minute, 22 * minute)), null)).isTrue()
    }

    @Test
    fun `gone once used, back when seeking to before it`() {
        val from = 2 * minute
        assertThat(UsualOpening.offeredAt(from + UsualOpening.SKIP_MS, emptyList(), from)).isFalse()
        assertThat(UsualOpening.offeredAt(from + 1_000, emptyList(), from)).isFalse()
        assertThat(UsualOpening.offeredAt(minute, emptyList(), from)).isTrue()
    }
}
