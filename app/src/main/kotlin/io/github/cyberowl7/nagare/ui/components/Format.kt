package io.github.cyberowl7.nagare.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.ClockFormat
import io.github.cyberowl7.nagare.core.data.DateStyle
import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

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

    fun time(time: LocalTime): String = time.format(timeFormatter)

    fun time(epochMs: Long): String = time(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime())

    fun date(date: LocalDate): String = date.format(dateFormatter)

    fun dateTime(epochMs: Long): String = "${date(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate())}, ${time(epochMs)}"

    /** An ISO date or date-time from an API ("2026-11-25" or "2026-11-25T15:00:00Z"); the raw text if unparsable. */
    fun apiDate(value: String): String =
        runCatching { date(LocalDate.parse(value.take(10))) }.getOrDefault(value.take(10))

    /** When an episode airs: "in 40 min", "in 5 h", "Tomorrow 18:00", "Fri 18:00", or a date further out. */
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
            days == 0L -> "Today $clock"
            days == 1L -> "Tomorrow $clock"
            days < 7 -> at.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) + " " + clock
            else -> date(at.toLocalDate())
        }
    }

    /** A timeline heading: "Today", "Yesterday", a weekday this week, else the date. */
    fun day(day: LocalDate, today: LocalDate = LocalDate.now(zone)): String {
        val days = today.toEpochDay() - day.toEpochDay()
        return when {
            days == 0L -> "Today"
            days == 1L -> "Yesterday"
            days == -1L -> "Tomorrow"
            days in 2..6 || days in -6..-2 -> day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            else -> date(day)
        }
    }

    companion object {
        /** The formats [settings] ask for; "system" reads Android's 24-hour switch from [context]. */
        fun from(settings: AppSettings, context: Context): AppFormats = AppFormats(
            use24h = when (settings.clockFormat) {
                ClockFormat.H24 -> true
                ClockFormat.H12 -> false
                ClockFormat.SYSTEM -> android.text.format.DateFormat.is24HourFormat(context)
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
    val abs = kotlin.math.abs(diff)
    if (abs < 60) return "Now"
    val (n, unit) = when {
        abs < 3_600 -> Math.round(abs / 60.0).coerceAtMost(59) to "minute"
        abs < 86_400 -> Math.round(abs / 3_600.0).coerceAtMost(23) to "hour"
        else -> Math.round(abs / 86_400.0) to "day"
    }
    val amount = "$n $unit" + if (n == 1L) "" else "s"
    return if (diff > 0) "In $amount" else "$amount ago"
}

fun behindLabel(episodes: Int): String = if (episodes == 1) "1 episode behind" else "$episodes episodes behind"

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
