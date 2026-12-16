package io.github.cyberowl7.nagare.launcher

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TodayEntryTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 16)
    private val noon = day.atTime(12, 0).toEpochSecond(zone)

    private fun e(id: Int, hour: Int, episode: Int = 1) = TodayEntry(id, "Show $id", episode, day.atTime(hour, 0).toEpochSecond(zone))

    @Test
    fun `only the day's airings, by time, once each`() {
        val tomorrow = TodayEntry(9, "Later", 1, noon + 86_400)
        val list = listOf(e(2, 18), e(1, 9), e(1, 9), tomorrow)
        assertThat(TodayEntry.forDay(list, day, noon, zone).map { it.animeId }).containsExactly(1, 2).inOrder()
    }

    @Test
    fun `a busy day keeps the coming ones and the latest aired`() {
        val list = (1..9).map { e(it, 6 + it) } // 7:00 to 15:00
        val shown = TodayEntry.forDay(list, day, noon, zone).map { it.animeId }
        // Aired by noon: 1..6 (7:00-12:00); coming: 7, 8, 9.
        assertThat(shown).containsExactly(4, 5, 6, 7, 8, 9).inOrder()
    }
}
