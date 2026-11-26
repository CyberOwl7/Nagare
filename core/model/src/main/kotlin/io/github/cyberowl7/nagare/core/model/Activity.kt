package io.github.cyberowl7.nagare.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A show with episodes left to watch: resume [progress] of [nextEpisode], or start it. */
data class UnfinishedShow(
    val anime: Anime,
    val nextEpisode: Int,
    /** Playback of [nextEpisode] when it was started but not finished. */
    val progress: EpisodeProgress?,
    /** Episodes that are out and not watched yet. */
    val behind: Int,
    val lastActivityAt: Long,
)

data class UpcomingEpisode(val anime: Anime, val episode: Int, val airingAtEpochSec: Long)

sealed interface TimelineEvent {
    val anime: Anime
    val at: Long

    /** Episodes [from] to [to] (one episode when equal) watched that day. */
    data class Watched(override val anime: Anime, val from: Int, val to: Int, override val at: Long) : TimelineEvent

    /** The show was completed. */
    data class Finished(override val anime: Anime, override val at: Long) : TimelineEvent
}

data class TimelineDay(val day: LocalDate, val events: List<TimelineEvent>)

data class ActivityFeed(
    val unfinished: List<UnfinishedShow> = emptyList(),
    val upcoming: List<UpcomingEpisode> = emptyList(),
    val timeline: List<TimelineDay> = emptyList(),
)

/** Turns the library and the watch history into the Activity tab. Pure, so it is unit-tested. */
object ActivityBuilder {
    private val WATCHING = setOf(ListStatus.CURRENT, ListStatus.REPEATING)
    private val UPCOMING = setOf(ListStatus.CURRENT, ListStatus.REPEATING, ListStatus.PLANNING, ListStatus.PAUSED)
    private val NOT_UNFINISHED = setOf(ListStatus.COMPLETED, ListStatus.DROPPED, ListStatus.PLANNING, ListStatus.PAUSED)

    /**
     * @param library list entries with their anime (null when its details aren't cached yet)
     * @param history episode progress, any order (the recent part of the history is enough)
     * @param anime details for anime that appear only in [history]
     */
    fun build(
        library: List<Pair<LibraryEntry, Anime?>>,
        history: List<EpisodeProgress>,
        anime: Map<Int, Anime>,
        nowMs: Long,
        zone: ZoneId,
        timelineDays: Int = 60,
    ): ActivityFeed {
        val entries = library.associate { it.first.anilistId to it.first }
        val animeById = anime + library.mapNotNull { (e, a) -> a?.let { e.anilistId to it } }
        val historyById = history.groupBy { it.anilistId }

        val candidates = entries.values.filter { it.status in WATCHING }.map { it.anilistId } +
            historyById.keys.filter { entries[it]?.status !in NOT_UNFINISHED }
        val unfinished = candidates.distinct().mapNotNull { id ->
            val show = animeById[id] ?: return@mapNotNull null
            val entry = entries[id]
            val rows = historyById[id].orEmpty()
            // A rewatch starts over: episodes watched the first time stay marked, so only the list's progress counts,
            // and an episode is under way when it's stopped partway (first-time rows sit at their end).
            val repeating = entry?.status == ListStatus.REPEATING
            val watched = if (repeating) {
                entry?.progress ?: 0
            } else {
                maxOf(entry?.progress ?: 0, rows.filter { it.watched }.maxOfOrNull { it.episode } ?: 0)
            }
            val partial = rows.filter { row ->
                row.positionMs > 0 && row.episode > watched &&
                    if (repeating) !ProgressRules.isFinished(row.positionMs, row.durationMs) else !row.watched
            }.maxByOrNull { it.updatedAt }
            val behind = ((show.availableEpisodes ?: 0) - watched).coerceAtLeast(0)
            if (partial == null && behind == 0) return@mapNotNull null
            UnfinishedShow(
                anime = show,
                nextEpisode = partial?.episode ?: (watched + 1),
                progress = partial,
                behind = behind,
                lastActivityAt = maxOf(entry?.updatedAt ?: 0, rows.maxOfOrNull { it.updatedAt } ?: 0),
            )
        }.sortedByDescending { it.lastActivityAt }

        val nowSec = nowMs / 1000
        val upcoming = entries.values.filter { it.status in UPCOMING }.mapNotNull { e ->
            val show = animeById[e.anilistId] ?: return@mapNotNull null
            val at = show.nextAiringAtEpochSec ?: return@mapNotNull null
            val episode = show.nextAiringEpisode ?: return@mapNotNull null
            if (at <= nowSec) null else UpcomingEpisode(show, episode, at)
        }.sortedBy { it.airingAtEpochSec }

        val oldest = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().minusDays(timelineDays.toLong())
        fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val events = mutableListOf<Pair<LocalDate, TimelineEvent>>()
        history.filter { it.watched && it.updatedAt > 0 }.groupBy { it.anilistId to dayOf(it.updatedAt) }
            .forEach { (key, rows) ->
                val show = animeById[key.first] ?: return@forEach
                // Consecutive episodes collapse into one "E3–E5" event.
                val sorted = rows.sortedBy { it.episode }
                var start = sorted.first()
                var prev = start
                var latest = start.updatedAt
                for (row in sorted.drop(1)) {
                    if (row.episode == prev.episode + 1) {
                        prev = row
                        latest = maxOf(latest, row.updatedAt)
                        continue
                    }
                    events += key.second to TimelineEvent.Watched(show, start.episode, prev.episode, latest)
                    start = row
                    prev = row
                    latest = row.updatedAt
                }
                events += key.second to TimelineEvent.Watched(show, start.episode, prev.episode, latest)
            }
        entries.values.filter { it.status == ListStatus.COMPLETED && it.updatedAt > 0 }.forEach { e ->
            val show = animeById[e.anilistId] ?: return@forEach
            events += dayOf(e.updatedAt) to TimelineEvent.Finished(show, e.updatedAt)
        }
        val timeline = events.filter { it.first > oldest }
            .groupBy({ it.first }, { it.second })
            .map { (day, list) -> TimelineDay(day, list.sortedByDescending { it.at }) }
            .sortedByDescending { it.day }

        return ActivityFeed(unfinished, upcoming, timeline)
    }
}
