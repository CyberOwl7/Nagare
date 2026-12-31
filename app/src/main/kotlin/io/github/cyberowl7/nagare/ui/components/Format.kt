package io.github.cyberowl7.nagare.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.ClockFormat
import io.github.cyberowl7.nagare.core.data.DateStyle
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import kotlin.math.roundToInt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/**
 * How times and dates are written, from Settings → Region. Java's localized formats follow the language's habit
 * (12-hour for English) and ignore Android's own 24-hour switch, so times are formatted here instead.
 */
data class AppFormats(
    val use24h: Boolean,
    val dateStyle: DateStyle = DateStyle.SYSTEM,
    val locale: Locale = Locale.getDefault(),
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", locale)

    private val dateFormatter: DateTimeFormatter = when (dateStyle) {
        DateStyle.SYSTEM -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        DateStyle.ISO -> DateTimeFormatter.ISO_LOCAL_DATE
        DateStyle.DAY_MONTH_YEAR -> DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        DateStyle.MONTH_DAY_YEAR -> DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
    }

    /** [dateFormatter] without the year ("Dec 29"); ISO dates stay whole. */
    private val shortDateFormatter: DateTimeFormatter = when (dateStyle) {
        DateStyle.SYSTEM -> withoutYear(DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.MEDIUM, null, IsoChronology.INSTANCE, locale), locale)
        DateStyle.ISO -> null
        DateStyle.DAY_MONTH_YEAR -> DateTimeFormatter.ofPattern("d MMM", locale)
        DateStyle.MONTH_DAY_YEAR -> DateTimeFormatter.ofPattern("MMM d", locale)
    } ?: dateFormatter

    fun time(time: LocalTime): String = time.format(timeFormatter)

    fun time(epochMs: Long): String = time(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime())

    fun date(date: LocalDate): String = date.format(dateFormatter)

    /** A date near [today], without the year; further off than half a year, the year tells which one is meant. */
    fun shortDate(date: LocalDate, today: LocalDate = LocalDate.now(zone)): String =
        if (abs(date.toEpochDay() - today.toEpochDay()) <= HALF_YEAR_DAYS) date.format(shortDateFormatter) else date(date)

    fun dateTime(epochMs: Long): String = "${date(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate())}, ${time(epochMs)}"

    /** An ISO date or date-time from an API ("2026-11-25" or "2026-11-25T15:00:00Z"); the raw text if unparsable. */
    fun apiDate(value: String): String =
        runCatching { shortDate(LocalDate.parse(value.take(10))) }.getOrDefault(value.take(10))

    /** When an episode airs: "in 40 min", "in 5 h", "tomorrow 18:00", "Fri 18:00", or a date further out; a label of its own starts it with a capital. */
    fun airing(epochSec: Long, nowMs: Long = System.currentTimeMillis()): String {
        val minutes = (epochSec * 1000 - nowMs) / 60_000
        if (minutes < 1) return "now"
        if (minutes < 60) return "in $minutes min"
        if (minutes < 6 * 60) return "in ${minutes / 60} h"
        val at = Instant.ofEpochSecond(epochSec).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val clock = time(at.toLocalTime())
        val days = at.toLocalDate().toEpochDay() - today.toEpochDay()
        return when {
            days == 0L -> "today $clock"
            days == 1L -> "tomorrow $clock"
            days < 7 -> at.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) + " " + clock
            else -> shortDate(at.toLocalDate(), today)
        }
    }

    /** A timeline heading: "Today", "Yesterday", a weekday this week, else "Tue, Dec 29". */
    fun day(day: LocalDate, today: LocalDate = LocalDate.now(zone)): String =
        if (abs(day.toEpochDay() - today.toEpochDay()) < 7) dayName(day, today)
        else day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) + ", " + shortDate(day, today)

    /** The schedule's heading, which always has both: "Today · Dec 22", "Tuesday · Dec 29". */
    fun dayAndDate(day: LocalDate, today: LocalDate = LocalDate.now(zone)): String = dayName(day, today) + " · " + shortDate(day, today)

    /** The day of [epochMs] within a sentence: "today", "yesterday", "on Saturday", "on Dec 2". */
    fun dayInText(epochMs: Long, today: LocalDate = LocalDate.now(zone)): String {
        val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val away = abs(day.toEpochDay() - today.toEpochDay())
        return if (away <= 1) dayName(day, today).lowercase() else "on " + if (away < 7) dayName(day, today) else shortDate(day, today)
    }

    private fun dayName(day: LocalDate, today: LocalDate): String = when (day.toEpochDay() - today.toEpochDay()) {
        0L -> "Today"
        -1L -> "Yesterday"
        1L -> "Tomorrow"
        else -> day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    }

    companion object {
        private const val HALF_YEAR_DAYS = 182

        /**
         * A year in a date pattern, with what's around it: the punctuation, words in quotes ("de" in Spanish) and signs
         * such as 年. Spelled out, as \W leaves those signs in on Android and takes them on a computer (the tests).
         */
        private val yearInPattern = Regex("""[^A-Za-z']*(?:'[^']*'[^A-Za-z']*)?[yu]+[^A-Za-z']*(?:'[^']*'[^A-Za-z']*)*""")

        /** [pattern] without its year, or null when what's left isn't a pattern (a language that puts words around it). */
        private fun withoutYear(pattern: String, locale: Locale): DateTimeFormatter? = runCatching {
            DateTimeFormatter.ofPattern(pattern.replace(yearInPattern, ""), locale).also { it.format(LocalDate.of(2026, 12, 31)) }
        }.getOrNull()

        /** The formats [settings] ask for; "system" reads Android's 24-hour switch from [context]. */
        fun from(settings: AppSettings, context: Context): AppFormats = AppFormats(
            use24h = when (settings.clockFormat) {
                ClockFormat.H24 -> true
                ClockFormat.H12 -> false
                ClockFormat.SYSTEM -> DateFormat.is24HourFormat(context)
            },
            dateStyle = settings.dateStyle,
        )
    }
}

/** The app's [AppFormats]; set by MainActivity from the settings. */
val LocalFormats = staticCompositionLocalOf { AppFormats(use24h = true) }

/**
 * "In 5 minutes", "In 3 hours", "In 2 days" (or "… ago" when [atSec] is past), for the schedule. Minutes under an
 * hour, hours under a day, then whole days, each rounded to the nearest.
 */
fun relativeLabel(atSec: Long, nowSec: Long = System.currentTimeMillis() / 1000): String {
    val diff = atSec - nowSec
    val away = abs(diff)
    if (away < 60) return "Now"
    val (n, unit) = when {
        away < 3_600 -> Math.round(away / 60.0).coerceAtMost(59) to "minute"
        away < 86_400 -> Math.round(away / 3_600.0).coerceAtMost(23) to "hour"
        else -> Math.round(away / 86_400.0) to "day"
    }
    val amount = "$n $unit" + if (n == 1L) "" else "s"
    return if (diff > 0) "In $amount" else "$amount ago"
}

fun episodeCount(n: Int): String = if (n == 1) "1 episode" else "$n episodes"

/** List changes AniList doesn't have yet: "1 change waiting". */
fun changesWaiting(n: Int): String = if (n == 1) "1 change waiting" else "$n changes waiting"

fun behindLabel(episodes: Int): String = "${episodeCount(episodes)} behind"

/** "Episode 4 · 12 min left": where an unfinished show picks up. */
fun nextEpisodeLine(show: UnfinishedShow): String =
    listOfNotNull("Episode ${show.nextEpisode}", timeLeftLabel(show.progress)).joinToString(" · ")

/** Puts [text] on the clipboard under [label] and says so. */
fun copyToClipboard(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/** "12 min left" for a started episode, or null when there's nothing to resume. */
fun timeLeftLabel(progress: EpisodeProgress?): String? {
    if (progress == null || progress.durationMs <= 0 || progress.positionMs <= 0) return null
    val left = ((progress.durationMs - progress.positionMs) / 60_000).coerceAtLeast(1)
    return "$left min left"
}

fun episodeRange(from: Int, to: Int): String = if (from == to) "Episode $from" else "Episodes $from–$to"

/** To one decimal, and none when it's whole: "8", "7.5" (a score out of 10, episodes per week). */
internal fun formatTenths(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
}
