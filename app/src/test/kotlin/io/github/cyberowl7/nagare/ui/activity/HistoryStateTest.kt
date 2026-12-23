package io.github.cyberowl7.nagare.ui.activity

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.repo.HistoryItem
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import io.github.cyberowl7.nagare.core.model.WatchEvent
import io.github.cyberowl7.nagare.core.model.WatchEventType
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class HistoryStateTest {
    private fun noon(day: LocalDate) = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()

    @Test fun `days from both sides are listed once, newest first`() {
        val today = LocalDate.of(2026, 12, 23)
        val local = listOf(today, today.minusDays(2)).mapIndexed { i, d ->
            HistoryItem(WatchEvent(id = i.toLong(), anilistId = 1, episode = 1, type = WatchEventType.COUNTED, detail = null, at = noon(d) * 1000, synced = true), null)
        }
        val show = Anime(id = 1, title = AnimeTitle(romaji = "Frieren"))
        val remote = listOf(today, today.minusDays(1)).mapIndexed { i, d ->
            RemoteActivity(id = i.toLong(), anime = show, status = "watched episode", progress = "1", createdAt = noon(d))
        }
        val state = HistoryState(local = local, remote = remote, linked = true)
        assertThat(state.days).containsExactly(today, today.minusDays(1), today.minusDays(2)).inOrder()
        assertThat(state.localDays[today]).containsExactly(local[0])
        assertThat(state.remoteDays[today.minusDays(1)]).containsExactly(remote[1])
        assertThat(state.remoteDays[today.minusDays(2)]).isNull()
    }
}
