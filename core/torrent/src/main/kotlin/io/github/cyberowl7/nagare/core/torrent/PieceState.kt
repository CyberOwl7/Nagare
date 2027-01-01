package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import java.util.BitSet

/**
 * A stream's pieces as libtorrent reports them. A piece is *reported* once it passes its hash check
 * (piece_finished_alert), but libtorrent's threaded disk back-end may not have written all of it to the file yet, and
 * have_piece() is no help: it's true from the check on (see unwrittenPieces). Only *written* pieces may be read from the
 * file. Both are kept here because asking the handle waits on libtorrent's busy network thread.
 */
internal class PieceState(numPieces: Int) {
    private val reported = BitSet(numPieces)
    private val written = BitSet(numPieces)

    /** Debug mode: when a reported piece was first found not in the file yet, to log how long the reader waited. */
    private val waitingSince = HashMap<Int, Long>()

    @Synchronized
    fun isReported(piece: Int): Boolean = reported[piece]

    @Synchronized
    fun isWritten(piece: Int): Boolean = written[piece]

    @Synchronized
    fun markReported(piece: Int) {
        reported.set(piece)
    }

    /** The reader asked for a reported [piece] that isn't in the file yet. */
    @Synchronized
    fun noteNotWritten(piece: Int) {
        if (DebugLog.enabled && reported[piece] && !written[piece]) waitingSince.putIfAbsent(piece, System.nanoTime())
    }

    @Synchronized
    fun markWritten(piece: Int) {
        reported.set(piece)
        if (written[piece]) return
        written.set(piece)
        waitingSince.remove(piece)?.let { at ->
            DebugLog.log("torrent") { "piece $piece: waited ${(System.nanoTime() - at) / 1_000_000} ms for it to reach the file after its check" }
        }
    }
}
