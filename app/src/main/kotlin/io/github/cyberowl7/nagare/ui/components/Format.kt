package io.github.cyberowl7.nagare.ui.components

import io.github.cyberowl7.nagare.core.model.EpisodeProgress
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** When an episode airs: "in 40 min", "in 5 h", "Tomorrow 18:00", "Fri 18:00", or a date further out. */
fun airingLabel(epochSec: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (epochSec * 1000 - nowMs) / 60_000
    if (minutes < 1) return "now"
    if (minutes < 60) return "in $minutes min"
    if (minutes < 6 * 60) return "in ${minutes / 60} h"
    val at = Instant.ofEpochSecond(epochSec).atZone(zone)
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val time = at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val days = at.toLocalDate().toEpochDay() - today.toEpochDay()
    return when {
        days == 0L -> "Today $time"
        days == 1L -> "Tomorrow $time"
        days < 7 -> at.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + time
        else -> at.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

/** A timeline heading: "Today", "Yesterday", a weekday this week, else the date. */
fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String {
    val days = today.toEpochDay() - day.toEpochDay()
    return when {
        days == 0L -> "Today"
        days == 1L -> "Yesterday"
        days < 7 -> day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

fun behindLabel(episodes: Int): String = if (episodes == 1) "1 episode behind" else "$episodes episodes behind"

/** "12 min left" for a started episode, or null when there's nothing to resume. */
fun timeLeftLabel(progress: EpisodeProgress?): String? {
    if (progress == null || progress.durationMs <= 0 || progress.positionMs <= 0) return null
    val left = ((progress.durationMs - progress.positionMs) / 60_000).coerceAtLeast(1)
    return "$left min left"
}

fun episodeRange(from: Int, to: Int): String = if (from == to) "Episode $from" else "Episodes $from–$to"
