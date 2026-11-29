package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import org.libtorrent4j.Priority
import org.libtorrent4j.TorrentHandle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Until the pieces a player reads before the first frame ([Swarm.startupPieces]) are in, nothing else of the file
 * downloads. Otherwise 80+ peers each start another piece of sequential download and the read-ahead, and at a few
 * dozen KB/s each the first piece took 26 s at 2 MB/s (owner's debug log). Pieces the reader asks for with deadlines
 * stay wanted (a deadline raises a piece to top priority). [releaseIfDone] and [release] open the rest of the file.
 */
internal class StartupHold(
    private val handle: TorrentHandle,
    /** The file's pieces. */
    private val filePieces: IntRange,
    val pieces: Set<Int>,
    private val have: (Int) -> Boolean,
) {
    private val released = AtomicBoolean(false)
    private val startedAt = System.nanoTime()

    val isReleased: Boolean get() = released.get()

    fun hold() {
        val priorities = handle.piecePriorities()
        for (p in filePieces) if (p !in pieces) priorities[p] = Priority.IGNORE
        for (p in pieces) priorities[p] = Priority.TOP_PRIORITY
        handle.prioritizePieces(priorities)
        DebugLog.log("torrent") { "start-up: only pieces ${pieces.sorted()} until they're in" }
    }

    /** Opens the rest of the file once the start-up pieces are in, or after [MAX_HOLD_MS] whatever happens. */
    fun releaseIfDone() {
        if (released.get()) return
        when {
            pieces.all(have) -> release("start-up pieces are in")
            System.nanoTime() - startedAt > MAX_HOLD_MS * 1_000_000 -> release("start-up pieces still missing")
        }
    }

    fun release(reason: String) {
        if (!released.compareAndSet(false, true) || !handle.isValid) return
        val priorities = handle.piecePriorities()
        for (p in filePieces) if (priorities[p] == Priority.IGNORE) priorities[p] = Priority.DEFAULT
        handle.prioritizePieces(priorities)
        DebugLog.log("torrent") { "start-up hold over after ${(System.nanoTime() - startedAt) / 1_000_000} ms: $reason" }
    }

    companion object {
        /** A swarm that can't deliver the start-up pieces gets the whole file asked for again. */
        const val MAX_HOLD_MS = 45_000L
    }
}
