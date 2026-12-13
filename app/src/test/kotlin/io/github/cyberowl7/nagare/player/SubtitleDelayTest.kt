package io.github.cyberowl7.nagare.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SubtitleDelayTest {
    @Test
    fun `delays show with a sign and tenths of a second`() {
        assertThat(formatSubtitleDelay(0)).isEqualTo("0 s")
        assertThat(formatSubtitleDelay(100)).isEqualTo("+0.1 s")
        assertThat(formatSubtitleDelay(1_200)).isEqualTo("+1.2 s")
        assertThat(formatSubtitleDelay(-300)).isEqualTo("−0.3 s")
        assertThat(formatSubtitleDelay(-12_000)).isEqualTo("−12.0 s")
    }

    @Test
    fun `the delay is kept in microseconds for the renderers`() {
        val d = SubtitleDelay()
        d.ms = -1_500
        assertThat(d.us).isEqualTo(-1_500_000L)
    }
}
