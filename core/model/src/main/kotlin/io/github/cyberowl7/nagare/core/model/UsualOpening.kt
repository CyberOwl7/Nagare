package io.github.cyberowl7.nagare.core.model

/**
 * Skipping an opening nobody marked: neither the file's chapters nor AniSkip say where it is, so the player offers a jump
 * as long as an opening usually is, during the minutes one usually starts in. The user says when it starts, by tapping.
 */
object UsualOpening {
    /** TV openings last 90 s; a tap comes a few seconds into it, and landing early beats missing the first scene. */
    const val SKIP_MS = 85_000L

    /** Even after a long scene before it, an opening has started by now. */
    const val LATEST_START_MS = 6 * 60_000L

    /** Shorter episodes have a short opening, or none. */
    private const val SHORTEST_EPISODE_MS = 15 * 60_000L

    /** Whether a file of [durationMs] is likely to have an opening of the usual length at all. */
    fun fits(durationMs: Long, isMovie: Boolean): Boolean = !isMovie && durationMs >= SHORTEST_EPISODE_MS

    /**
     * Whether to offer the jump at [positionMs]: no opening is marked in [skips], and it wasn't skipped already
     * ([skippedFromMs], where the user did). Gone back to before that point, it's offered again.
     */
    fun offeredAt(positionMs: Long, skips: List<SkipSegment>, skippedFromMs: Long?): Boolean =
        positionMs < LATEST_START_MS && skips.none { it.type == SkipType.OPENING } && (skippedFromMs == null || positionMs < skippedFromMs)
}
