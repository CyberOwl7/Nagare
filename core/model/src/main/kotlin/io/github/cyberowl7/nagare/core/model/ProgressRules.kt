package io.github.cyberowl7.nagare.core.model

/** How local playback turns into list progress. Pure functions so the rules are unit-tested. */
object ProgressRules {
    const val DEFAULT_COMPLETION_THRESHOLD = 0.85f

    /** How long an episode has to play before it counts as started ([EpisodeSitting]). */
    const val STARTED_AFTER_MS = 5_000L

    /** How long before the end playback goes on at the latest: twice [STARTED_AFTER_MS]. */
    private const val RESUME_BEFORE_END_MS = 10_000L

    /** A file shorter than this share of the episode's usual length isn't the episode. */
    private const val SHORTEST_SHARE = 0.25

    /** The same for a show whose episode length AniList doesn't give. */
    private const val SHORTEST_UNKNOWN_MS = 60_000L

    /**
     * Whether a file of [durationMs] can be the episode, which usually runs [expectedMinutes] (AniList's length for the
     * show; null when unknown). A broken file, a debrid service's "being downloaded" clip or a trailer is far shorter.
     * Generous, since single episodes can be much shorter than the rest, and measured by the show, so that episodes
     * of a minute or two still count.
     */
    fun isWholeEpisode(durationMs: Long, expectedMinutes: Int?): Boolean {
        val shortest = expectedMinutes?.takeIf { it > 0 }?.let { (it * 60_000L * SHORTEST_SHARE).toLong() } ?: SHORTEST_UNKNOWN_MS
        return durationMs >= shortest
    }

    /** Treat playback as finished once [threshold] of the episode has played (credits are usually skipped). */
    fun isFinished(positionMs: Long, durationMs: Long, threshold: Float = DEFAULT_COMPLETION_THRESHOLD): Boolean =
        durationMs > 0 && positionMs >= (durationMs * threshold).toLong()

    /** Whether [row] was left at its end: past the user's [threshold], and past where its ending starts if that is later. */
    fun isFinished(row: EpisodeProgress, threshold: Float): Boolean =
        isFinished(row.positionMs, row.durationMs, maxOf(threshold, row.completionShare ?: 0f))

    /**
     * The share of an episode of [durationMs] to play before it counts as watched: the user's [threshold], or up to
     * where the ending in [segments] starts when that is later.
     */
    fun completionShare(threshold: Float, segments: List<SkipSegment>, durationMs: Long): Float {
        val ending = endings(segments, durationMs).minOfOrNull { it.startMs }
            ?: return threshold
        return maxOf(threshold, ending.toFloat() / durationMs)
    }

    /**
     * The endings among [segments] of an episode of [durationMs]. One in the first half isn't the episode's end (an ending
     * song can open a show), and one past the file's end is meant for a longer release.
     */
    internal fun endings(segments: List<SkipSegment>, durationMs: Long): List<SkipSegment> =
        segments.filter { it.type == SkipType.ENDING && it.startMs in durationMs / 2 until durationMs }

    /**
     * Resume from [positionMs] unless playback barely started or is effectively finished. Far enough from the end that
     * the episode can still play for as long as it takes to count ([EpisodeSitting]).
     */
    fun resumePosition(positionMs: Long, durationMs: Long, threshold: Float = DEFAULT_COMPLETION_THRESHOLD): Long =
        when {
            positionMs < 10_000 || durationMs in 1..RESUME_BEFORE_END_MS -> 0
            isFinished(positionMs, durationMs, threshold) -> 0
            durationMs <= 0 -> positionMs
            else -> minOf(positionMs, durationMs - RESUME_BEFORE_END_MS)
        }

    /**
     * The list entry after finishing [episode], or null when the entry should stay as it is.
     *
     * Progress only moves forward: rewatching an older episode doesn't lower it. Finishing the last
     * episode completes the show; watching a planned, paused or dropped show resumes it.
     */
    fun afterEpisodeFinished(
        current: LibraryEntry?,
        anilistId: Int,
        episode: Int,
        totalEpisodes: Int?,
        now: Long,
    ): LibraryEntry? {
        val isLast = totalEpisodes != null && totalEpisodes > 0 && episode >= totalEpisodes
        if (current == null) {
            return LibraryEntry(
                anilistId = anilistId,
                status = if (isLast) ListStatus.COMPLETED else ListStatus.CURRENT,
                progress = episode,
                updatedAt = now,
            )
        }
        if (current.status == ListStatus.COMPLETED || episode <= current.progress) {
            return null
        }
        val status = when {
            isLast -> ListStatus.COMPLETED
            current.status == ListStatus.REPEATING -> ListStatus.REPEATING
            else -> ListStatus.CURRENT
        }
        return current.copy(status = status, progress = episode, updatedAt = now)
    }

    /** The list entry with its progress set to [progress] by hand, within the show's length when that's known. */
    fun withProgress(current: LibraryEntry?, anilistId: Int, progress: Int, totalEpisodes: Int?, now: Long): LibraryEntry {
        val clamped = if (totalEpisodes != null) progress.coerceIn(0, totalEpisodes) else progress.coerceAtLeast(0)
        val status = when {
            totalEpisodes != null && clamped >= totalEpisodes -> ListStatus.COMPLETED
            // Moved back from the end (an episode unmarked): watching again, not completed.
            current == null || current.status == ListStatus.PLANNING || current.status == ListStatus.COMPLETED -> ListStatus.CURRENT
            else -> current.status
        }
        return LibraryEntry(anilistId, status, clamped, current?.score, now)
    }

    /**
     * The list entry after episodes were marked by hand ([marks]: episode to watched), or null when it stays as it is.
     * Watched ones count like [afterEpisodeFinished], in order. Unmarking an episode the progress covers moves the
     * progress back to before it, or it would still count as watched.
     */
    fun afterMarks(current: LibraryEntry?, anilistId: Int, marks: Map<Int, Boolean>, totalEpisodes: Int?, now: Long): LibraryEntry? {
        val (watched, unwatched) = marks.keys.sorted().partition { marks[it] == true }
        var entry = current
        for (episode in watched) entry = afterEpisodeFinished(entry, anilistId, episode, totalEpisodes, now) ?: entry
        val first = unwatched.firstOrNull()
        if (first != null && (entry?.progress ?: 0) >= first) entry = withProgress(entry, anilistId, first - 1, totalEpisodes, now)
        return entry.takeIf { it != current }
    }

    /**
     * How far a show is watched: its list progress, or further when later episodes were watched. On a rewatch
     * (REPEATING) only the list's progress counts: the episodes stay marked from the first time.
     */
    fun watchedUpTo(entry: LibraryEntry?, history: Collection<EpisodeProgress>): Int {
        entry?.takeIf { it.status == ListStatus.REPEATING }?.let { return it.progress }
        return maxOf(entry?.progress ?: 0, history.filter { it.watched }.maxOfOrNull { it.episode } ?: 0)
    }

    /**
     * The episode past [watchedUpTo] that was stopped partway, most recent first; null when there's none. On a
     * rewatch, an episode is partway when its position says so (rows from the first time sit at their end), by the
     * user's completion [threshold] and where its ending starts.
     */
    fun inProgress(
        entry: LibraryEntry?,
        history: Collection<EpisodeProgress>,
        watchedUpTo: Int = watchedUpTo(entry, history),
        threshold: Float = DEFAULT_COMPLETION_THRESHOLD,
    ): EpisodeProgress? {
        val repeating = entry?.status == ListStatus.REPEATING
        return history.filter { row ->
            row.positionMs > 0 && row.episode > watchedUpTo &&
                if (repeating) !isFinished(row, threshold) else !row.watched
        }.maxByOrNull { it.updatedAt }
    }

    /** The episode to offer next: the first unwatched one after the list progress, if it exists. */
    fun nextEpisode(progress: Int, available: Int?): Int? {
        val next = progress + 1
        return if (available == null || next <= available) next else null
    }
}
