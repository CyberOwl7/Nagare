package io.github.cyberowl7.nagare.ui.activity

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId

/** The schedule's lines, and its list opening on the closest airing with earlier releases out of the way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScheduleScreenTest {
    @get:Rule val compose = createComposeRule()

    private val nowSec = 1_800_000_000L

    private fun airing(id: Int, atSec: Long) = Airing(Anime(id, AnimeTitle(romaji = "Show $id")), 1, atSec, expected = false)

    /** Two weeks of daily airings: more than a screen holds. */
    private val upcoming = (1..14).map { d -> airing(d, nowSec + d * 86_400L) }
    private val earlier = listOf(airing(100, nowSec - 2 * 86_400L), airing(101, nowSec - 86_400L))

    private fun schedule(past: Airings, bottomUp: Boolean = true, days: Int = 14, pastDays: Int = 7) = ScheduleState(
        days = ScheduleViewModel.byDay(upcoming.take(days)),
        past = past,
        bottomUp = bottomUp,
        pastDays = pastDays,
        loaded = true,
    )

    private fun day(sec: Long) = Instant.ofEpochSecond(sec).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun keys(state: ScheduleState) = scheduleRows(state).let { (rows, start) -> rows.map { it.key } to start }

    @Test
    fun `earlier days of every show are counted from the oldest loaded`() {
        val mine = schedule(Airings.Loaded(earlier), pastDays = 30)
        assertThat(pastDaysShown(mine, nowSec)).isEqualTo(30)
        val all = mine.copy(onList = emptySet())
        assertThat(pastDaysShown(all, nowSec)).isEqualTo(2)
        assertThat(pastDaysShown(all.copy(past = Airings.Loading), nowSec)).isEqualTo(30)
    }

    @Test
    fun `rows put each day's heading above its airings and start at the closest airing`() {
        val (d1, d2) = upcoming.take(2).map { day(it.atEpochSec) }
        val (pa, pb) = earlier.map { day(it.atEpochSec) }
        assertThat(keys(schedule(Airings.NotLoaded, bottomUp = true, days = 2)))
            .isEqualTo(listOf("past", "a1-1", "d$d1", "a2-1", "d$d2") to 1)
        assertThat(keys(schedule(Airings.NotLoaded, bottomUp = false, days = 2)))
            .isEqualTo(listOf("past", "d$d1", "a1-1", "d$d2", "a2-1") to 1)
        assertThat(keys(schedule(Airings.Loaded(earlier), bottomUp = true, days = 2)))
            .isEqualTo(listOf("p100-1", "pd$pa", "p101-1", "pd$pb", "past", "a1-1", "d$d1", "a2-1", "d$d2") to 5)
        assertThat(keys(schedule(Airings.Loaded(earlier), bottomUp = false, days = 2)))
            .isEqualTo(listOf("pd$pa", "p100-1", "pd$pb", "p101-1", "past", "d$d1", "a1-1", "d$d2", "a2-1") to 5)
        assertThat(keys(schedule(Airings.NotLoaded, days = 2, pastDays = 0)))
            .isEqualTo(listOf("a1-1", "d$d1", "a2-1", "d$d2") to 0)
    }

    @Test
    fun `today comes first, with what already aired on it, even when nothing airs today`() {
        val today = day(nowSec)
        val d1 = day(upcoming[0].atEpochSec)
        // Around noon, so both are today in any time zone.
        val noon = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
        val earlierToday = airing(200, noon - 3_600)
        val laterToday = airing(201, noon + 3_600)
        val base = schedule(Airings.NotLoaded, days = 1)
        // Nothing today: its heading and a note, then the next airing.
        assertThat(keys(base.copy(today = today)))
            .isEqualTo(listOf("past", "nothing-today", "d$today", "a1-1", "d$d1") to 1)
        assertThat(keys(base.copy(today = today, bottomUp = false)))
            .isEqualTo(listOf("past", "d$today", "nothing-today", "d$d1", "a1-1") to 1)
        // Aired earlier today, and more to come: "now" between them.
        val withToday = base.copy(today = today, airedToday = listOf(earlierToday), days = ScheduleViewModel.byDay(listOf(laterToday) + upcoming.take(1)))
        assertThat(keys(withToday))
            .isEqualTo(listOf("past", "p200-1", "now", "a201-1", "d$today", "a1-1", "d$d1") to 1)
        // Loaded past releases leave today's to today (no duplicate), and the list still starts at today.
        val yesterday = airing(101, nowSec - 86_400L)
        val loaded = withToday.copy(past = Airings.Loaded(listOf(yesterday, earlierToday)))
        assertThat(keys(loaded))
            .isEqualTo(listOf("p101-1", "pd${day(yesterday.atEpochSec)}", "past", "p200-1", "now", "a201-1", "d$today", "a1-1", "d$d1") to 3)
        // The screen stayed open past midnight: what it read as aired "today" was yesterday's, and stays out of today.
        val stale = withToday.copy(airedToday = listOf(yesterday, earlierToday))
        assertThat(keys(stale)).isEqualTo(keys(withToday))
    }

    private fun opensWithoutLoadingPast(bottomUp: Boolean) {
        var loads = 0
        compose.setContent {
            MaterialTheme { ScheduleList(schedule(Airings.NotLoaded, bottomUp), nowSec, { loads++ }, {}, {}) }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Show 1").assertIsDisplayed()
        assertThat(loads).isEqualTo(0)
        // Scrolled back to, they load.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.waitForIdle()
        assertThat(loads).isGreaterThan(0)
    }

    @Test
    fun `bottom up, past releases load only once scrolled back to`() = opensWithoutLoadingPast(bottomUp = true)

    @Test
    fun `top down, past releases load only once scrolled back to`() = opensWithoutLoadingPast(bottomUp = false)

    /** Scrolled back to where they load, past releases come in without moving what's on screen. */
    private fun staysPutWhenPastLoads(bottomUp: Boolean, past: List<Airing>) {
        var state by mutableStateOf(schedule(Airings.Loading, bottomUp))
        compose.setContent { MaterialTheme { ScheduleList(state, nowSec, {}, {}, {}) } }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.waitForIdle()
        val before = listOf("Show 1", "Show 2").map { compose.onNodeWithText(it).assertIsDisplayed().getBoundsInRoot() }
        state = schedule(Airings.Loaded(past), bottomUp)
        compose.waitForIdle()
        assertThat(listOf("Show 1", "Show 2").map { compose.onNodeWithText(it).getBoundsInRoot() }).isEqualTo(before)
        // They're there when scrolled on to, the latest next to today.
        val last = past.last().anime.id
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(scheduleRows(state).first.indexOfFirst { it.key == "p$last-1" })
        compose.onNodeWithText("Show $last").assertIsDisplayed()
    }

    /** Every show's past week: hundreds of rows, more than the list itself finds its place through. */
    private val manyEarlier = (1..400).map { airing(1_000 + it, nowSec - 7 * 86_400L + it * 1_200L) }

    @Test
    fun `bottom up, nothing moves when past releases load`() = staysPutWhenPastLoads(bottomUp = true, earlier)

    @Test
    fun `top down, nothing moves when past releases load`() = staysPutWhenPastLoads(bottomUp = false, earlier)

    @Test
    fun `bottom up, nothing moves when hundreds of past releases load`() = staysPutWhenPastLoads(bottomUp = true, manyEarlier)

    @Test
    fun `top down, nothing moves when hundreds of past releases load`() = staysPutWhenPastLoads(bottomUp = false, manyEarlier)

    @Test
    fun `a list that comes back with past releases loaded stays on the closest airing`() {
        compose.setContent { MaterialTheme { ScheduleList(schedule(Airings.Loaded(earlier)), nowSec, {}, {}, {}) } }
        compose.waitForIdle()
        compose.onNodeWithText("Show 1").assertIsDisplayed()
        compose.onNodeWithText("Show 101").assertIsNotDisplayed()
    }

    @Test
    fun `what aired earlier today comes into view when it arrives after the list opened`() {
        val today = day(nowSec)
        val noon = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
        val base = schedule(Airings.NotLoaded).copy(today = today, days = ScheduleViewModel.byDay(listOf(airing(201, noon + 3_600)) + upcoming))
        var state by mutableStateOf(base)
        compose.setContent { MaterialTheme { ScheduleList(state, nowSec, {}, {}, {}) } }
        compose.waitForIdle()
        state = base.copy(airedToday = listOf(airing(200, noon - 3_600)))
        compose.waitForIdle()
        compose.onNodeWithText("Show 200").assertIsDisplayed()
        compose.onNodeWithText("Show 201").assertIsDisplayed()
    }

    /** Every show's schedule as it loads: today with one airing (less than a screen), then the days after it. */
    private fun opensOnTodayWhileTheRestLoads(bottomUp: Boolean) {
        val noon = day(nowSec).atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
        val todays = listOf(airing(201, noon + 3_600))
        val whole = schedule(Airings.NotLoaded, bottomUp)
            .copy(today = day(nowSec), onList = emptySet(), days = ScheduleViewModel.byDay(todays + upcoming))
        val first = whole.copy(days = ScheduleViewModel.byDay(todays), later = Airings.Loading)
        assertThat(scheduleRows(first).first.last()).isEqualTo(ScheduleRow.Later)
        var pastLoads = 0
        var state by mutableStateOf(first)
        compose.setContent { MaterialTheme { ScheduleList(state, nowSec, { pastLoads++ }, {}, {}) } }
        compose.waitForIdle()
        compose.onNodeWithText("Show 201").assertIsDisplayed()
        state = whole
        compose.waitForIdle()
        compose.onNodeWithText("Show 201").assertIsDisplayed()
        compose.onNodeWithText("Show 1").assertIsDisplayed()
        // The row past releases load at only showed for want of other days: it wasn't scrolled to.
        assertThat(pastLoads).isEqualTo(0)
    }

    @Test
    fun `bottom up, today shows first and stays while the coming days load`() = opensOnTodayWhileTheRestLoads(bottomUp = true)

    @Test
    fun `top down, today shows first and stays while the coming days load`() = opensOnTodayWhileTheRestLoads(bottomUp = false)

    @Test
    fun `today isn't called empty while what aired on it loads`() {
        val base = schedule(Airings.NotLoaded).copy(today = day(nowSec))
        var state by mutableStateOf(base.copy(todayLoading = true))
        compose.setContent { MaterialTheme { ScheduleList(state, nowSec, {}, {}, {}) } }
        compose.onNodeWithText("Checking what aired today…").assertIsDisplayed()
        state = base
        compose.waitForIdle()
        compose.onNodeWithText("Nothing airs today").assertIsDisplayed()
    }

    @Test
    fun `coming days that fail can be tried again`() {
        var retries = 0
        val state = schedule(Airings.NotLoaded, days = 1).copy(later = Airings.Failed)
        compose.setContent { MaterialTheme { ScheduleList(state, nowSec, {}, {}, {}, onLoadLater = { retries++ }) } }
        compose.onNodeWithText("Couldn't load the coming days. Retry").performClick()
        compose.waitForIdle()
        assertThat(retries).isEqualTo(1)
    }
}
