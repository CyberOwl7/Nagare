package io.github.cyberowl7.nagare.core.model

/**
 * How long one file of an episode has really been playing: not paused, not buffering, and whatever was skipped doesn't
 * count. Until a few seconds have, the episode isn't started, so a file that's over at once (or a seek straight to the
 * end) can't pass for watching it. Times are of a clock that never goes back.
 */
class EpisodeSitting {
    private var playedMs = 0L
    private var playingSince: Long? = null

    /** The player started ([playing]) or stopped playing at [now]; the same again changes nothing. */
    fun onPlaying(playing: Boolean, now: Long) {
        val since = playingSince
        when {
            playing && since == null -> playingSince = now
            !playing && since != null -> {
                playedMs += now - since
                playingSince = null
            }
        }
    }

    /** Whether it has played long enough to count as started. */
    fun hasStarted(now: Long): Boolean = playedMs + (playingSince?.let { now - it } ?: 0) >= ProgressRules.STARTED_AFTER_MS
}
