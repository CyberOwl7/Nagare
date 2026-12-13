package io.github.cyberowl7.nagare.ui.activity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HistoryStatsFormatTest {
    @Test
    fun `watch time reads in minutes, hours or days`() {
        assertThat(formatWatchTime(45 * 60_000L)).isEqualTo("45 min")
        assertThat(formatWatchTime(12 * 3_600_000L + 59 * 60_000L)).isEqualTo("12 h")
        assertThat(formatWatchTime(76 * 3_600_000L)).isEqualTo("3 d 4 h")
    }

    @Test
    fun `pace drops a zero tenth`() {
        assertThat(formatPerWeek(2.0)).isEqualTo("2")
        assertThat(formatPerWeek(1.5)).isEqualTo("1.5")
        assertThat(formatPerWeek(0.25)).isEqualTo("0.3")
    }
}
