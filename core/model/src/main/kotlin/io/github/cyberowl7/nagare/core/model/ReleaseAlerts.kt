package io.github.cyberowl7.nagare.core.model

/** What the release watcher notifies about. */
data class ReleaseAlertSettings(
    /** When AniList's airing schedule says an episode is out. */
    val onAir: Boolean = true,
    /** Also remind this many minutes before an episode airs; 0 = no reminder. */
    val remindBeforeMinutes: Int = 0,
    /** When a stream for a new episode meets the thresholds below. */
    val whenStreamable: Boolean = true,
    /** Lowest quality that counts; [Quality.UNKNOWN] accepts any. */
    val minQuality: Quality = Quality.P1080,
    /** Fewest seeders a torrent needs (cached and direct links always count). */
    val minSeeders: Int = 10,
    /** Only count releases from the preferred release groups (Settings → Streams). */
    val preferredGroupsOnly: Boolean = false,
    /** List statuses whose shows are watched. */
    val statuses: Set<ListStatus> = setOf(ListStatus.CURRENT, ListStatus.REPEATING, ListStatus.PLANNING),
    /** How often the watcher runs. Android doesn't allow less than 15 minutes. */
    val checkIntervalMinutes: Int = 30,
    /** How long after an episode airs to keep looking for a good stream. */
    val lookForStreamsHours: Int = 72,
    /** Download a new episode in the background (on Wi-Fi) once a stream meets the thresholds. */
    val autoDownload: Boolean = false,
    /** Background downloads only while the phone charges. */
    val downloadWhileChargingOnly: Boolean = false,
) {
    val enabled: Boolean get() = onAir || remindBeforeMinutes > 0 || whenStreamable || autoDownload

    /** Whether new episodes' streams are looked up: to announce them, or to download them. */
    val checksStreams: Boolean get() = whenStreamable || autoDownload
}

/** The latest episode seen as aired for one show, and when it was first seen (0 = before the watcher knew the show). */
data class AiredSnapshot(val episode: Int, val seenAtSec: Long)

sealed interface ReleaseAlert {
    val anime: Anime
    val episode: Int

    /** A stable key, so each alert is posted once. */
    val key: String

    data class Reminder(override val anime: Anime, override val episode: Int, val airingAtSec: Long) : ReleaseAlert {
        override val key get() = "remind:${anime.id}:$episode"
    }

    data class Aired(override val anime: Anime, override val episode: Int) : ReleaseAlert {
        override val key get() = "aired:${anime.id}:$episode"
    }

    data class Streamable(override val anime: Anime, override val episode: Int, val stream: Stream) : ReleaseAlert {
        override val key get() = "ready:${anime.id}:$episode"
    }
}

/** An aired episode to ask the stream sources about. */
data class StreamCheck(val anime: Anime, val episode: Int)

data class ReleasePlan(
    val alerts: List<ReleaseAlert>,
    val streamChecks: List<StreamCheck>,
    val snapshots: Map<Int, AiredSnapshot>,
)

/** Decides which release notifications are due. Pure, so it's unit-tested; the worker does the I/O. */
object ReleaseAlerts {
    /**
     * The newest aired episode: AniList's count, or the scheduled one once its airing time has passed. A finished
     * show has no next airing any more, so its last episode counts: that's how a season finale gets announced.
     */
    fun airedEpisode(anime: Anime, nowSec: Long): Int? {
        val scheduled = anime.nextAiringEpisode?.takeIf { anime.nextAiringAtEpochSec?.let { it <= nowSec } == true }
        val counted = when {
            anime.nextAiringEpisode != null -> anime.availableEpisodes
            anime.status == AiringStatus.FINISHED -> anime.episodes
            else -> null
        }
        val aired = listOfNotNull(counted, scheduled).maxOrNull()
        return aired?.takeIf { it > 0 }
    }

    /**
     * The settings for a check and the shows to keep quiet in it. With every list status unticked, "Remind me" shows
     * still alert: they go in as watching (the status [reminded] entries get), and the other [listed] shows stay quiet.
     */
    fun forReminders(settings: ReleaseAlertSettings, listed: Set<Int>, reminded: Set<Int>): Pair<ReleaseAlertSettings, Set<Int>> =
        if (settings.statuses.isNotEmpty()) settings to emptySet()
        else settings.copy(statuses = setOf(ListStatus.CURRENT)) to (listed - reminded)

    /**
     * @param shows library entries with their cached anime
     * @param muted anime the user silenced on their show page
     * @param snapshots what the previous run knew; shows seen for the first time are recorded without alerts, so
     *   turning the watcher on doesn't announce every episode already out
     * @param posted alert keys already posted
     */
    fun plan(
        shows: List<Pair<LibraryEntry, Anime>>,
        muted: Set<Int>,
        snapshots: Map<Int, AiredSnapshot>,
        posted: Set<String>,
        nowSec: Long,
        settings: ReleaseAlertSettings,
    ): ReleasePlan {
        val alerts = mutableListOf<ReleaseAlert>()
        val checks = mutableListOf<StreamCheck>()
        val next = mutableMapOf<Int, AiredSnapshot>()
        for ((entry, anime) in shows) {
            if (entry.status !in settings.statuses || anime.id in muted || anime.isMovie) continue
            val aired = airedEpisode(anime, nowSec)
            val known = snapshots[anime.id]
            val snapshot = when {
                aired == null -> known
                known == null -> AiredSnapshot(aired, 0)
                aired > known.episode -> AiredSnapshot(aired, nowSec)
                else -> known
            }
            snapshot?.let { next[anime.id] = it }

            // Newly aired since the last run: one alert for the newest episode.
            if (aired != null && known != null && aired > known.episode && settings.onAir) {
                ReleaseAlert.Aired(anime, aired).takeIf { it.key !in posted }?.let(alerts::add)
            }

            // Look for streams of a recent, unwatched episode until one is good enough.
            if (settings.checksStreams && snapshot != null && snapshot.seenAtSec > 0 &&
                nowSec - snapshot.seenAtSec <= settings.lookForStreamsHours * 3600L &&
                entry.progress < snapshot.episode && "ready:${anime.id}:${snapshot.episode}" !in posted
            ) {
                checks += StreamCheck(anime, snapshot.episode)
            }

            // Reminder ahead of the next airing, on the last run before the reminder is due: runs are
            // checkIntervalMinutes apart, so waiting for one inside the reminder window would miss most of them.
            val nextEp = anime.nextAiringEpisode
            val nextAt = anime.nextAiringAtEpochSec
            if (settings.remindBeforeMinutes > 0 && nextEp != null && nextAt != null && nextAt > nowSec &&
                nextAt - nowSec < (settings.remindBeforeMinutes + settings.checkIntervalMinutes.coerceAtLeast(0)) * 60L
            ) {
                ReleaseAlert.Reminder(anime, nextEp, nextAt).takeIf { it.key !in posted }?.let(alerts::add)
            }
        }
        return ReleasePlan(alerts, checks, next)
    }

    /** Whether [stream] is good enough to announce an episode as ready to watch. */
    fun meetsThreshold(stream: Stream, settings: ReleaseAlertSettings, preferredGroups: List<String>): Boolean {
        val instant = stream.source is StreamSource.Http || StreamTag.CACHED in stream.tags
        if (!instant && (stream.seeders ?: 0) < settings.minSeeders) return false
        if (settings.minQuality != Quality.UNKNOWN && stream.quality.height < settings.minQuality.height) return false
        if (settings.preferredGroupsOnly && preferredGroups.isNotEmpty() &&
            preferredGroups.none { it.equals(stream.releaseGroup, ignoreCase = true) }
        ) {
            return false
        }
        return true
    }
}
