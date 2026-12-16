package io.github.cyberowl7.nagare.core.torrent

import java.io.IOException

/** The disk is too full for the rest of a background download (with [TorrentEngine.MIN_FREE_BYTES] to spare). */
class NotEnoughSpaceException(message: String) : IOException(message)

/**
 * Tells when a background download has stopped getting anywhere: no new bytes for [stallMs] while it was allowed to
 * run. Time spent paused for a stream doesn't count, and any progress starts the wait again.
 */
class DownloadWatch(private val stallMs: Long, startMs: Long) {
    private var lastDone = -1L
    private var since = startMs

    /** Records [done] bytes at [nowMs]; true when the download has stalled. */
    fun stalled(done: Long, paused: Boolean, nowMs: Long): Boolean {
        if (paused || done != lastDone) {
            lastDone = done
            since = nowMs
            return false
        }
        return nowMs - since >= stallMs
    }
}
