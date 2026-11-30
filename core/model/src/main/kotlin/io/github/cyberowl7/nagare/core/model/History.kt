package io.github.cyberowl7.nagare.core.model

/** What happened, for Activity › History. */
enum class WatchEventType(val label: String) {
    STARTED("Started"),
    ENDED("Watched to the end"),
    /** Played past the completion threshold: counts as watched (for AniList too). */
    COUNTED("Counted as watched"),
    /** The final episode counted: the season (or movie) is done. */
    SEASON_FINISHED("Finished the season"),
    MARKED_WATCHED("Marked watched"),
    MARKED_UNWATCHED("Marked unwatched"),
    ADDED("Added to the library"),
    STATUS("List changed"),
    REMOVED("Removed from the library"),
    UNKNOWN("Event");

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}

/** One local event. [detail] is free text for the row (a list status, a percentage). */
data class WatchEvent(
    val id: Long,
    val anilistId: Int,
    val episode: Int?,
    val type: WatchEventType,
    val detail: String?,
    /** Epoch millis. */
    val at: Long,
    /** False when the change was kept local (not sent to AniList). */
    val synced: Boolean,
)

/** One entry of what AniList knows: a list activity ("Watched episode 5 - 7 of X", "Completed X"). */
data class RemoteActivity(
    val id: Long,
    val anime: Anime,
    /** AniList's own words: "watched episode", "completed", "plans to watch", "dropped", "paused watching"... */
    val status: String,
    /** "5" or "5 - 7" for watched episodes; null otherwise. */
    val progress: String?,
    /** Epoch seconds. */
    val createdAt: Long,
) {
    /** The episodes this activity covers, when it names any ("5 - 7" → 5..7). */
    val episodes: IntRange?
        get() {
            val p = progress ?: return null
            val parts = p.split('-').mapNotNull { it.trim().toIntOrNull() }
            return when (parts.size) {
                1 -> parts[0]..parts[0]
                2 -> parts[0]..parts[1]
                else -> null
            }
        }

    val completes: Boolean get() = status.equals("completed", ignoreCase = true)
}

/** A History row's tags, from comparing the two sides. */
enum class HistoryTag(val label: String) {
    ON_ANILIST("On AniList"),
    NOT_ON_ANILIST("Not on AniList yet"),
    LOCAL_ONLY("Kept local"),
    NOT_IN_NAGARE("Not in Nagare"),
    REWATCH("Rewatch"),
}

object HistoryCompare {
    /** Events that AniList would show (a counted episode, a finished season, a hand-marked episode). */
    private val countsOnAniList = setOf(WatchEventType.COUNTED, WatchEventType.SEASON_FINISHED, WatchEventType.MARKED_WATCHED)

    /**
     * Tags for local [events] against [remote] (null: AniList isn't linked, so nothing is compared). A counted
     * episode is on AniList when an activity of the same show covers it (or completes the show) at most a day
     * after it; an episode counted again after an earlier count is a rewatch.
     */
    fun localTags(events: List<WatchEvent>, remote: List<RemoteActivity>?): Map<Long, Set<HistoryTag>> {
        val counted = HashMap<Pair<Int, Int>, Long>() // (show, episode) → earliest count
        for (e in events.sortedBy { it.at }) if (e.type == WatchEventType.COUNTED && e.episode != null) counted.putIfAbsent(e.anilistId to e.episode, e.at)
        val byShow = remote?.groupBy { it.anime.id }
        return events.associate { e ->
            val tags = mutableSetOf<HistoryTag>()
            if (!e.synced) tags += HistoryTag.LOCAL_ONLY
            if (e.type == WatchEventType.COUNTED && e.episode != null && (counted[e.anilistId to e.episode] ?: e.at) < e.at) tags += HistoryTag.REWATCH
            if (byShow != null && e.synced && e.type in countsOnAniList) {
                val matches = byShow[e.anilistId].orEmpty().any { a ->
                    val after = a.createdAt * 1000 >= e.at - CLOCK_SLACK_MS && a.createdAt * 1000 <= e.at + MATCH_WINDOW_MS
                    after && (a.completes || (e.episode != null && a.episodes?.contains(e.episode) == true))
                }
                tags += if (matches) HistoryTag.ON_ANILIST else HistoryTag.NOT_ON_ANILIST
            }
            e.id to tags
        }
    }

    /** AniList activities with nothing in Nagare's history around them (watched elsewhere, or before Nagare). */
    fun remoteTags(remote: List<RemoteActivity>, events: List<WatchEvent>): Map<Long, Set<HistoryTag>> {
        val byShow = events.groupBy { it.anilistId }
        return remote.associate { a ->
            val local = byShow[a.anime.id].orEmpty().any { e ->
                e.type in countsOnAniList && a.createdAt * 1000 >= e.at - CLOCK_SLACK_MS && a.createdAt * 1000 <= e.at + MATCH_WINDOW_MS &&
                    (a.completes || (e.episode != null && a.episodes?.contains(e.episode) == true))
            } || byShow[a.anime.id].orEmpty().any { it.type == WatchEventType.ADDED || it.type == WatchEventType.STATUS }
            a.id to if (local) emptySet() else setOf(HistoryTag.NOT_IN_NAGARE)
        }
    }

    /** Syncs reach AniList within minutes, or up to a day later when offline. */
    private const val MATCH_WINDOW_MS = 24 * 3600_000L
    /** Phone and AniList clocks differ a little. */
    private const val CLOCK_SLACK_MS = 120_000L
}
