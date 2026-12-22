package io.github.cyberowl7.nagare.ui.components

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.UiSize
import org.junit.Test

class LayoutRulesTest {
    private val standard = UiDims.of(UiSize.STANDARD)

    @Test
    fun `a phone shows three posters on a line, a tablet more, and never one alone`() {
        assertThat(posterColumns(380.dp, standard.posterWidth)).isEqualTo(3)
        assertThat(posterColumns(768.dp, standard.posterWidth)).isEqualTo(6)
        assertThat(posterColumns(150.dp, standard.posterWidth)).isEqualTo(2)
    }

    @Test
    fun `rows of posters end on a full line`() {
        assertThat(wholeLines(10, 3)).isEqualTo(9)
        assertThat(wholeLines(9, 3)).isEqualTo(9)
        // Too few for one line: all of them.
        assertThat(wholeLines(2, 3)).isEqualTo(2)
        assertThat(wholeLines(0, 3)).isEqualTo(0)
    }

    @Test
    fun `thumbnails make room for large text`() {
        val phone = standard.fitting(412.dp, 1f)
        assertThat(phone).isEqualTo(standard)
        val largeText = standard.fitting(360.dp, 1.5f)
        assertThat(largeText.tight).isTrue()
        assertThat(largeText.episodeThumb).isLessThan(120.dp)
        // Small text doesn't make them any bigger, and before the window is measured nothing changes.
        assertThat(standard.fitting(412.dp, 0.85f)).isEqualTo(standard)
        assertThat(standard.fitting(0.dp, 1.5f)).isEqualTo(standard)
    }
}
