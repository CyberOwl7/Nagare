package io.github.cyberowl7.nagare.player

/**
 * What the player does about an error that got past [LoadRetry]: streams hiccup (a torrent piece that's slow to land,
 * a connection the source drops, a few bad bytes), and pressing Retry played on fine, so the player does that itself
 * before it shows an error.
 *
 * First it prepares the media again where it was ([Action.REPREPARE]: a new connection and a fresh parse, the
 * position kept), up to [MAX_REPREPARES] times within [WINDOW_MS]. If errors keep coming it opens the stream again
 * ([Action.REOPEN], as Retry does), at most once per [REOPEN_EVERY_MS]. Only after that, or for an error that
 * retrying can't help (a format the device can't decode), the error shows ([Action.GIVE_UP]).
 *
 * Plain Kotlin, no Media3: the player decides which errors are [onError]'s `recoverable` ones.
 */
internal class PlaybackRecovery(private val now: () -> Long = System::currentTimeMillis) {
    enum class Action { REPREPARE, REOPEN, GIVE_UP }

    private val reprepares = ArrayDeque<Long>()
    private var reopenedAt: Long? = null

    fun onError(recoverable: Boolean): Action {
        if (!recoverable) return Action.GIVE_UP
        val t = now()
        while (reprepares.isNotEmpty() && t - reprepares.first() > WINDOW_MS) reprepares.removeFirst()
        if (reprepares.size < MAX_REPREPARES) {
            reprepares.addLast(t)
            return Action.REPREPARE
        }
        val last = reopenedAt
        if (last == null || t - last > REOPEN_EVERY_MS) {
            reopenedAt = t
            // The reopened stream starts with a full allowance of re-prepares.
            reprepares.clear()
            return Action.REOPEN
        }
        return Action.GIVE_UP
    }

    /** The user pressed Retry, or something else was loaded: a fresh allowance. */
    fun reset() {
        reprepares.clear()
        reopenedAt = null
    }

    companion object {
        const val MAX_REPREPARES = 3
        const val WINDOW_MS = 60_000L
        const val REOPEN_EVERY_MS = 5 * 60_000L

        /** How long the player waits before it prepares again: a moment, so a failing source isn't hammered. */
        const val REPREPARE_DELAY_MS = 1_000L
    }
}

/**
 * How ExoPlayer retries a load that failed (a dropped connection, a read timeout) before the error reaches the player.
 * Media3's default gives up after 3 retries within about 3 seconds, which a torrent waiting on a piece, or a debrid
 * server's hiccup, easily outlasts; the error then stopped playback although the next attempt would have worked.
 *
 * Plain Kotlin, no Media3, so it can be tested anywhere; [StreamLoadErrorPolicy] applies it.
 */
internal object LoadRetry {
    /** Retries of one load before its error reaches the player; the count starts over once a retry makes progress. */
    const val MAX_RETRIES = 10

    /** Retries of a load the server refused (403, 404, 410...): a link that expired doesn't come back. */
    const val MAX_REFUSED_RETRIES = 3

    /** Delay before retry [errorCount] (1 for the first error): at once, then 1 s more each time, at most 4 s. */
    fun delayMs(errorCount: Int): Long = ((errorCount - 1).coerceAtLeast(0) * 1_000L).coerceAtMost(4_000L)

    /**
     * Whether an HTTP [responseCode] (null when the load failed without one) is worth retrying at its [errorCount]:
     * a refusal (4xx other than 408 and 429) only a few times.
     */
    fun retries(responseCode: Int?, errorCount: Int): Boolean {
        val refused = responseCode != null && responseCode in 400..499 && responseCode != 408 && responseCode != 429
        return !refused || errorCount <= MAX_REFUSED_RETRIES
    }
}
