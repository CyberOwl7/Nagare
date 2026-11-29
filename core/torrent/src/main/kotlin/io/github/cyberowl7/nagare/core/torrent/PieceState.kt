package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import java.util.BitSet

/**
 * A stream's pieces as libtorrent reports them. A piece is *reported* once it passes its hash check
 * (piece_finished_alert), but libtorrent's memory-mapped disk back-end may not have written all of it to the file
 * yet: as the alert's documentation says, have_piece() may still be false then. Only *written* pieces may be read
 * from the file. Both are kept here because asking the handle waits on libtorrent's busy network thread.
 */
internal class PieceState(numPieces: Int) {
    private val reported = BitSet(numPieces)
    private val written = BitSet(numPieces)

    /** Debug mode: when each piece was reported, to log how long it took to reach the file. */
    private val reportedAt = HashMap<Int, Long>()

    @Synchronized
    fun isReported(piece: Int): Boolean = reported[piece]

    @Synchronized
    fun isWritten(piece: Int): Boolean = written[piece]

    @Synchronized
    fun markReported(piece: Int) {
        reported.set(piece)
        if (DebugLog.enabled && !written[piece]) reportedAt[piece] = System.nanoTime()
    }

    @Synchronized
    fun markWritten(piece: Int) {
        reported.set(piece)
        if (written[piece]) return
        written.set(piece)
        reportedAt.remove(piece)?.let { at ->
            val ms = (System.nanoTime() - at) / 1_000_000
            if (ms > 0) DebugLog.log("torrent") { "piece $piece reached the file $ms ms after passing its check" }
        }
    }
}
