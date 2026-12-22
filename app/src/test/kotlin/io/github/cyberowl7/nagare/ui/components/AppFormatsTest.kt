package io.github.cyberowl7.nagare.ui.components

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.DateStyle
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.Locale

class AppFormatsTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDate.of(2026, 11, 25).atTime(12, 0).toInstant(zone).toEpochMilli()

    @Test
    fun `the clock setting wins over the language's habit`() {
        // English defaults to 12-hour; the 24-hour setting must still give 18:30.
        val h24 = AppFormats(use24h = true, locale = Locale.US, zone = zone)
        val h12 = AppFormats(use24h = false, locale = Locale.US, zone = zone)
        assertThat(h24.time(LocalTime.of(18, 30))).isEqualTo("18:30")
        assertThat(h12.time(LocalTime.of(18, 30))).isEqualTo("6:30 PM")
        // And German (24-hour by habit) can be switched to 12-hour.
        assertThat(AppFormats(use24h = false, locale = Locale.GERMANY, zone = zone).time(LocalTime.of(9, 5))).startsWith("9:05")
    }

    @Test
    fun `relative labels pick minutes, hours or days`() {
        val now = 1_000_000L
        assertThat(relativeLabel(now + 30, now)).isEqualTo("Now")
        assertThat(relativeLabel(now + 60, now)).isEqualTo("In 1 minute")
        assertThat(relativeLabel(now + 45 * 60, now)).isEqualTo("In 45 minutes")
        assertThat(relativeLabel(now + 3_599, now)).isEqualTo("In 59 minutes")
        assertThat(relativeLabel(now + 110 * 60, now)).isEqualTo("In 2 hours")
        assertThat(relativeLabel(now + 3 * 86_400 + 3_600, now)).isEqualTo("In 3 days")
        assertThat(relativeLabel(now - 86_400, now)).isEqualTo("1 day ago")
    }

    @Test
    fun `airing labels use the chosen clock`() {
        val f = AppFormats(use24h = true, locale = Locale.US, zone = zone)
        val tomorrowEvening = LocalDate.of(2026, 11, 26).atTime(18, 0).toEpochSecond(zone)
        assertThat(f.airing(tomorrowEvening, now)).isEqualTo("Tomorrow 18:00")
        assertThat(f.airing(now / 1000 + 40 * 60, now)).isEqualTo("in 40 min")
        val nextWeekday = LocalDate.of(2026, 11, 28).atTime(23, 15).toEpochSecond(zone)
        assertThat(f.airing(nextWeekday, now)).isEqualTo("Sat 23:15")
    }

    @Test
    fun `date styles`() {
        val day = LocalDate.of(2026, 3, 7)
        assertThat(AppFormats(true, DateStyle.ISO, Locale.US).date(day)).isEqualTo("2026-03-07")
        assertThat(AppFormats(true, DateStyle.DAY_MONTH_YEAR, Locale.US).date(day)).isEqualTo("7 Mar 2026")
        assertThat(AppFormats(true, DateStyle.MONTH_DAY_YEAR, Locale.US).date(day)).isEqualTo("Mar 7, 2026")
        assertThat(AppFormats(true, DateStyle.ISO, Locale.US).apiDate("2026-03-07T10:00:00Z")).isEqualTo("2026-03-07")
        assertThat(AppFormats(true, DateStyle.ISO, Locale.US).apiDate("soon")).isEqualTo("soon")
    }

    @Test
    fun `dates nearby leave the year out`() {
        val today = LocalDate.of(2026, 12, 22)
        val near = LocalDate.of(2027, 1, 3)
        val far = LocalDate.of(2025, 11, 1)
        fun short(style: DateStyle, day: LocalDate, locale: Locale = Locale.US) = AppFormats(true, style, locale, zone).shortDate(day, today)
        assertThat(short(DateStyle.SYSTEM, near)).isEqualTo("Jan 3")
        assertThat(short(DateStyle.SYSTEM, far)).isEqualTo("Nov 1, 2025")
        assertThat(short(DateStyle.DAY_MONTH_YEAR, near)).isEqualTo("3 Jan")
        assertThat(short(DateStyle.MONTH_DAY_YEAR, near)).isEqualTo("Jan 3")
        // An ISO date without its year isn't one.
        assertThat(short(DateStyle.ISO, near)).isEqualTo("2027-01-03")
    }

    @Test
    fun `every language's date works without its year`() {
        val today = LocalDate.of(2026, 12, 22)
        for (locale in Locale.getAvailableLocales()) {
            val label = AppFormats(true, DateStyle.SYSTEM, locale, zone).shortDate(today, today)
            assertThat(label).isNotEmpty()
        }
        for (locale in listOf(Locale.US, Locale.UK, Locale.GERMANY, Locale.FRANCE, Locale.JAPAN, Locale.forLanguageTag("es"), Locale.forLanguageTag("pt-BR"))) {
            assertThat(AppFormats(true, DateStyle.SYSTEM, locale, zone).shortDate(today, today)).doesNotContain("26")
        }
    }

    @Test
    fun `days are named by how far off they are`() {
        val today = LocalDate.of(2026, 12, 22) // a Tuesday
        val f = AppFormats(use24h = true, locale = Locale.US, zone = zone)
        assertThat(f.day(today, today)).isEqualTo("Today")
        assertThat(f.day(today.minusDays(1), today)).isEqualTo("Yesterday")
        assertThat(f.day(today.minusDays(6), today)).isEqualTo("Wednesday")
        assertThat(f.day(today.minusDays(7), today)).isEqualTo("Tue, Dec 15")
        assertThat(f.dayAndDate(today.plusDays(1), today)).isEqualTo("Tomorrow · Dec 23")
        assertThat(f.dayAndDate(today.plusDays(7), today)).isEqualTo("Tuesday · Dec 29")
        fun inText(day: LocalDate) = f.dayInText(day.atTime(12, 0).toInstant(zone).toEpochMilli(), today)
        assertThat(inText(today)).isEqualTo("today")
        assertThat(inText(today.minusDays(3))).isEqualTo("on Saturday")
        assertThat(inText(today.minusDays(20))).isEqualTo("on Dec 2")
    }

    @Test
    fun `airing times within a sentence are lower case`() {
        val f = AppFormats(use24h = true, locale = Locale.US, zone = zone)
        fun airing(day: Int, hour: Int) = f.airing(LocalDate.of(2026, 11, day).atTime(hour, 0).toEpochSecond(zone), now, inText = true)
        assertThat(airing(25, 20)).isEqualTo("today 20:00")
        assertThat(airing(26, 18)).isEqualTo("tomorrow 18:00")
        assertThat(airing(28, 18)).isEqualTo("Sat 18:00")
    }

    @Test
    fun `a title splits into the show and its episode`() {
        assertThat(splitTitle("Show · Episode 3")).isEqualTo("Show" to "Episode 3")
        assertThat(splitTitle("A · Episode of Life · Episode 12")).isEqualTo("A · Episode of Life" to "Episode 12")
        assertThat(splitTitle("Glass Harbor")).isEqualTo("Glass Harbor" to null)
    }
}
