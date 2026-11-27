package io.github.cyberowl7.nagare.core.torrent

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** What [PieceReader] needs from a torrent: piece state and a way to ask for pieces urgently. */
interface PieceAccess {
    fun havePiece(piece: Int): Boolean

    /**
     * Asks the engine to fetch [pieces] urgently, earliest first. [seek] is true when the read position jumped,
     * so stale deadlines can be dropped. Deadlines are counted from [urgentFrom], the piece being read now.
     */
    fun prioritize(pieces: IntRange, seek: Boolean, urgentFrom: Int = pieces.first)

    /** Drops [pieces], requested earlier and left behind by a seek, back to normal priority. */
    fun deprioritize(pieces: List<Int>)
}

/**
 * Serves one file of a torrent as a [RangeSource]: maps byte offsets to pieces, requests the pieces around the
 * read position with deadlines, and blocks reads until those pieces are on disk.
 */
class PieceReader(
    private val file: File,
    /** Offset of this file within the torrent's concatenated data. */
    private val fileOffset: Long,
    override val length: Long,
    private val pieceLength: Int,
    private val numPieces: Int,
    private val access: PieceAccess,
    override val fileName: String = file.name,
    /** How far ahead of the read position to request pieces; asked again as the read position moves. */
    private val readAhead: () -> Long = { Swarm.MIN_READ_AHEAD_BYTES },
    private val readTimeoutMs: Long = 120_000,
) : RangeSource {
    override val mimeType: String = RangeSource.mimeTypeFor(fileName)

    private val lock = ReentrantLock()
    private val pieceArrived = lock.newCondition()

    @Volatile
    private var closed = false

    @Volatile
    private var lastPiece = -1

    /** Last piece already requested with a deadline; the window is topped up past it as playback advances. */
    @Volatile
    private var requestedUpTo = -1

    /** First piece of the window requested since the last jump; up to [requestedUpTo], they're at top priority. */
    @Volatile
    private var windowStart = -1

    private var raf: RandomAccessFile? = null

    /** The piece most recently read; the engine reports buffer health ahead of it. */
    val currentPiece: Int get() = lastPiece

    fun pieceAt(position: Long): Int = ((fileOffset + position) / pieceLength).toInt().coerceIn(0, numPieces - 1)

    val firstPiece: Int get() = pieceAt(0)
    val lastPieceOfFile: Int get() = pieceAt(maxOf(0, length - 1))

    /** Called by the engine whenever a piece finishes downloading. */
    fun onPieceFinished() = lock.withLock { pieceArrived.signalAll() }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int {
        if (closed) throw IOException("Stream closed")
        if (position >= this.length) return -1
        val piece = pieceAt(position)
        requestAround(piece)
        awaitPiece(piece, cancelled)
        // Read at most to the end of this piece so we never return bytes that aren't verified yet.
        val pieceEnd = (piece + 1).toLong() * pieceLength - fileOffset
        val n = minOf(length.toLong(), this.length - position, pieceEnd - position).toInt()
        val f = openFile()
        synchronized(f) {
            f.seek(position)
            return f.read(buffer, offset, n)
        }
    }

    private fun requestAround(piece: Int) {
        val previous = lastPiece
        lastPiece = piece
        if (previous == piece) return
        val seek = previous == -1 || piece < previous || piece > previous + 1
        val windowPieces = maxOf(4L, readAhead() / pieceLength).toInt()
        val end = minOf(lastPieceOfFile, piece + windowPieces)
        if (seek || requestedUpTo < piece) {
            // The old window's missing pieces would otherwise keep competing with the new one for bandwidth.
            if (windowStart >= 0) {
                val stale = (windowStart..requestedUpTo).filter { it < piece || it > end }
                if (stale.isNotEmpty()) access.deprioritize(stale)
            }
            // The first read is not a jump: dropping deadlines there would undo the ones the engine gave the
            // start-up pieces (the index at the end of the file).
            access.prioritize(piece..end, seek && previous != -1, urgentFrom = piece)
            windowStart = piece
            requestedUpTo = end
            return
        }
        // Moving forward one piece: tighten the next few deadlines and request only the pieces that entered the
        // window, not the whole window again (a 192 MB window is hundreds of pieces).
        access.prioritize(piece..minOf(piece + 2, end), false, urgentFrom = piece)
        if (requestedUpTo < end) access.prioritize(requestedUpTo + 1..end, false, urgentFrom = piece)
        requestedUpTo = maxOf(end, requestedUpTo)
    }

    private fun awaitPiece(piece: Int, cancelled: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(readTimeoutMs)
        var checkedAt = System.nanoTime() - CANCEL_CHECK_NS
        while (true) {
            // A reader that went away (the player seeked) mustn't wait out the timeout. Asked about twice a second
            // (pieces can finish hundreds of times a second), and outside the lock: the check blocks for a moment,
            // and the engine's thread takes the lock to report finished pieces.
            val askNow = lock.withLock { waitForPiece(piece, deadline, checkedAt) }
            if (!askNow) return
            checkedAt = System.nanoTime()
            if (cancelled()) throw IOException("Reader went away")
        }
    }

    /** Waits under the lock; true when it's time to ask whether the reader went away, false once [piece] is there. */
    private fun waitForPiece(piece: Int, deadline: Long, checkedAt: Long): Boolean {
        while (!access.havePiece(piece)) {
            if (closed) throw IOException("Stream closed")
            if (System.nanoTime() - checkedAt >= CANCEL_CHECK_NS) return true
            val left = deadline - System.nanoTime()
            if (left <= 0) throw IOException("Timed out waiting for data (piece $piece)")
            // Poll as a safety net in case a piece-finished notification is missed.
            pieceArrived.await(minOf(left, TimeUnit.MILLISECONDS.toNanos(500)), TimeUnit.NANOSECONDS)
        }
        return false
    }

    @Synchronized
    private fun openFile(): RandomAccessFile {
        // close() may have run since read() checked; a file opened now would never be closed.
        if (closed) throw IOException("Stream closed")
        raf?.let { return it }
        if (!file.exists()) throw IOException("File not created yet")
        return RandomAccessFile(file, "r").also { raf = it }
    }

    /** Bytes available contiguously from the current read position (how much is buffered ahead). */
    fun bufferedAheadBytes(): Long {
        val start = lastPiece.takeIf { it >= 0 } ?: firstPiece
        // Capped at the largest read-ahead: once the file is complete, the scan (run every second) would otherwise
        // walk every piece of it.
        val limit = minOf(lastPieceOfFile.toLong(), start + Swarm.MAX_READ_AHEAD_BYTES / pieceLength).toInt()
        var p = start
        while (p <= limit && access.havePiece(p)) p++
        return ((p - start).toLong() * pieceLength).coerceAtMost(length)
    }

    private companion object {
        val CANCEL_CHECK_NS = TimeUnit.MILLISECONDS.toNanos(400)
    }

    override fun close() {
        closed = true
        lock.withLock { pieceArrived.signalAll() }
        synchronized(this) {
            runCatching { raf?.close() }
            raf = null
        }
    }
}
