package io.github.cyberowl7.nagare.core.model

/** How local playback turns into list progress. Pure functions so the rules are unit-tested. */
object ProgressRules {
    const val DEFAULT_COMPLETION_THRESHOLD = 0.85f

    /** Treat playback as finished once [threshold] of the episode has played (credits are usually skipped). */
    fun isFinished(positionMs: Long, durationMs: Long, threshold: Float = DEFAULT_COMPLETION_THRESHOLD): Boolean =
        durationMs > 0 && positionMs >= (durationMs * threshold).toLong()

    /** Resume from [positionMs] unless playback barely started or is effectively finished. */
    fun resumePosition(positionMs: Long, durationMs: Long, threshold: Float = DEFAULT_COMPLETION_THRESHOLD): Long =
        when {
            positionMs < 10_000 -> 0
            isFinished(positionMs, durationMs, threshold) -> 0
            else -> positionMs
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

    /** The episode to offer next: the first unwatched one after the list progress, if it exists. */
    fun nextEpisode(progress: Int, available: Int?): Int? {
        val next = progress + 1
        return if (available == null || next <= available) next else null
    }
}
