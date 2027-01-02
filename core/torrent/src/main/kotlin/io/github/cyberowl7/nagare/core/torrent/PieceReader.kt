package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.BitSet
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** What [PieceReader] needs from a torrent: piece state and a way to ask for pieces urgently. */
interface PieceAccess {
    /** Whether [piece] is downloaded and checked, as far as the engine knows. Asked often, so it must be cheap. */
    fun havePiece(piece: Int): Boolean

    /**
     * Whether [piece] is known to be in the file, so it can be read. Can lag [havePiece]: libtorrent may report a piece
     * before writing all of it. Cheap, like [havePiece].
     */
    fun readable(piece: Int): Boolean = havePiece(piece)

    /**
     * Asks libtorrent itself whether [piece] is in the file (slower than [readable]): for a piece reported but maybe
     * not written yet, or in case a report was missed.
     */
    fun recheckPiece(piece: Int): Boolean = havePiece(piece)

    /** Called for each piece libtorrent reports finished. */
    fun onPieceFinished(piece: Int) = Unit

    /**
     * Asks for [urgent] with deadlines, earliest first (the player waits for them), and for [ahead] before the rest of
     * the file, without deadlines. [jump] is true when the read position jumped: the old deadlines are dropped first.
     */
    fun prioritize(urgent: List<Int>, ahead: List<Int>, jump: Boolean)

    /** Drops [pieces], requested earlier and left behind by a jump, back to normal priority. */
    fun deprioritize(pieces: List<Int>)

    /** [piece]'s SHA-1 from the torrent, as hex, for debug mode's check of what's on disk; null when unknown. */
    fun pieceSha1(piece: Int): String? = null

    /**
     * The player waits for [pieces] (the one it reads first): fetch them before anything else of the file, until
     * they're in ([settle]). [then] is what it reads next: fetched before anything a focus put off.
     */
    fun focus(pieces: List<Int>, then: List<Int>, reason: String) = Unit

    /** The reader got a piece it waited for: a [focus] whose pieces are all in ends. */
    fun settle() = Unit
}

/**
 * Serves one file of a torrent as a [RangeSource]: maps byte offsets to pieces, requests the pieces right after the
 * read position with deadlines (sequential download fetches the rest in order), and blocks reads until those pieces
 * are on disk.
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
    /** How many pieces from the read position on are requested with deadlines; asked again as the position moves. */
    private val urgentPieces: () -> Int = { Swarm.urgentPieces(pieceLength) },
    /** The pieces a player reads before the first frame ([Swarm.startupPieces]); a jump never drops them. */
    startupPieces: List<Int> = emptyList(),
    /** Those of [startupPieces] that stay urgent after a jump ([Swarm.firstReads]). */
    firstReads: List<Int> = startupPieces,
    private val readTimeoutMs: Long = 120_000,
    /** How long a read waits for the file to reach a piece that's in ([readFile]). */
    private val shortReadWaitMs: Long = 5_000,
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

    /** First piece of the window requested since the last jump; up to [requestedUpTo], they may be raised. */
    @Volatile
    private var windowStart = -1

    private val startupPieces = startupPieces.toSet()
    private val firstReads = firstReads.toSet()

    /** No piece of the file before this one is missing. Only grows: pieces never leave the disk while streaming. */
    @Volatile
    private var completeUpTo = -1

    private var raf: RandomAccessFile? = null

    /** Debug mode: pieces whose bytes on disk were checked against their hash. */
    private val verified = BitSet()

    /** Where the last read ended, to log jumps (debug mode). */
    @Volatile
    private var lastReadEnd = -1L

    /**
     * The connections that have read, by the [read] callers' `cancelled` callback ([LocalStreamServer] passes one per
     * request), and the newest of them. After a seek the old connection may read on for a moment: only the newest
     * moves the read position and the priorities, or its reads would look like a jump back.
     */
    private val connections: MutableSet<Any> = Collections.newSetFromMap(WeakHashMap())
    private var newestConnection: Any? = null

    /** The piece most recently read; the engine reports buffer health ahead of it. */
    val currentPiece: Int get() = lastPiece

    fun pieceAt(position: Long): Int = ((fileOffset + position) / pieceLength).toInt().coerceIn(0, numPieces - 1)

    val firstPiece: Int get() = pieceAt(0)
    val lastPieceOfFile: Int get() = pieceAt(maxOf(0, length - 1))

    /** Called by the engine whenever a piece finishes downloading. */
    fun onPieceFinished(piece: Int) {
        access.onPieceFinished(piece)
        lock.withLock { pieceArrived.signalAll() }
    }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int =
        readAt(position, buffer, offset, length, cancelled, passive = false)

    /** A side reader's read (chapters): it waits for its piece but leaves the player's position and priorities alone. */
    override fun peek(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int =
        readAt(position, buffer, offset, length, cancelled, passive = true)

    private fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean, passive: Boolean): Int {
        if (closed) throw IOException("Stream closed")
        if (position >= this.length) return -1
        val piece = pieceAt(position)
        val leads = !passive && isNewestConnection(cancelled)
        if (leads) {
            if (DebugLog.enabled && position != lastReadEnd) DebugLog.log("reader") { "$fileName: read jumps to $position (piece $piece)" }
            requestAround(piece)
        }
        val waitStart = System.nanoTime()
        try {
            awaitPiece(piece, cancelled, passive = !leads)
        } catch (e: IOException) {
            DebugLog.log("reader") { "$fileName: no piece $piece after ${(System.nanoTime() - waitStart) / 1_000_000} ms: ${e.message}" }
            throw e
        }
        if (DebugLog.enabled) {
            val waitedMs = (System.nanoTime() - waitStart) / 1_000_000
            if (waitedMs >= 50) DebugLog.log("reader") { "$fileName: waited $waitedMs ms for piece $piece" }
            verifyOnce(piece)
        }
        // Read at most to the end of this piece so we never return bytes that aren't verified yet.
        val pieceEnd = (piece + 1).toLong() * pieceLength - fileOffset
        val n = minOf(length.toLong(), this.length - position, pieceEnd - position).toInt()
        if (n <= 0) return 0
        val f = openFile()
        val got = readFile(f, position, buffer, offset, n, piece, cancelled)
        if (leads) lastReadEnd = position + got
        return got
    }

    /**
     * Reads [n] bytes (at least one) of [piece] at [position]. A piece that's in, as libtorrent says, can still end
     * past the end of the file for a moment (a write libtorrent hasn't flushed): the file is read again for a while
     * rather than end the stream there: an end mid-file cut the server's response short, which the player takes as a
     * failed load.
     */
    private fun readFile(f: RandomAccessFile, position: Long, buffer: ByteArray, offset: Int, n: Int, piece: Int, cancelled: () -> Boolean): Int {
        val start = System.nanoTime()
        while (true) {
            val got = synchronized(f) {
                f.seek(position)
                f.read(buffer, offset, n)
            }
            if (got > 0) return got
            if (closed) throw IOException("Stream closed")
            if (cancelled()) throw IOException("Reader went away")
            val waited = (System.nanoTime() - start) / 1_000_000
            if (waited >= shortReadWaitMs) throw IOException("The file ends before piece $piece (at $position) after $waited ms")
            if (waited < SHORT_READ_POLL_MS) DebugLog.log("reader") { "$fileName: piece $piece is in, but the file ends before $position; reading again" }
            Thread.sleep(SHORT_READ_POLL_MS)
        }
    }

    /**
     * Debug mode: checks [piece]'s bytes in the file against its hash the first time it's served, and logs a mismatch
     * (how many bytes are zero, and whether the file has them a moment later). Pieces shared with another file of the
     * torrent aren't checked: only part of them is in this file.
     */
    private fun verifyOnce(piece: Int) {
        synchronized(verified) { if (verified[piece]) return else verified.set(piece) }
        val start = piece.toLong() * pieceLength - fileOffset
        if (start < 0 || start + pieceLength > length) return
        val expected = access.pieceSha1(piece) ?: return
        val result = checkPiece(start, expected)
        if (result == null) return
        DebugLog.log("verify") { "$fileName: piece $piece served but the file doesn't match its hash: $result" }
        // A piece reported finished before its bytes were written shows up here a moment later.
        Thread {
            for (delayMs in listOf(250L, 1_000L, 5_000L)) {
                Thread.sleep(delayMs)
                if (closed) return@Thread
                val again = checkPiece(start, expected)
                DebugLog.log("verify") {
                    if (again == null) "$fileName: piece $piece matches its hash ${delayMs} ms later" else "$fileName: piece $piece still wrong after ${delayMs} ms: $again"
                }
                if (again == null) return@Thread
            }
        }.apply { isDaemon = true; name = "nagare-verify" }.start()
    }

    /** Null when the piece at [start] in the file has the SHA-1 [expectedHex]; else what's wrong with it. */
    private fun checkPiece(start: Long, expectedHex: String): String? = try {
        val bytes = ByteArray(pieceLength)
        RandomAccessFile(file, "r").use { f ->
            f.seek(start)
            f.readFully(bytes)
        }
        val actual = MessageDigest.getInstance("SHA-1").digest(bytes).toHexString()
        if (actual.equals(expectedHex, ignoreCase = true)) null
        else "${bytes.count { it == 0.toByte() }} of ${bytes.size} bytes are zero, first at ${bytes.indexOfFirst { it == 0.toByte() }}"
    } catch (e: IOException) {
        "couldn't read it: ${e.message}"
    }

    private fun requestAround(piece: Int) {
        val previous = lastPiece
        lastPiece = piece
        if (previous == piece) return
        val jump = previous != -1 && (piece < previous || piece > previous + 1)
        val urgentEnd = urgentEnd(piece)
        val end = maxOf(urgentEnd, minOf(lastPieceOfFile, piece + maxOf(4L, readAhead() / pieceLength).toInt()))
        val urgent = missing(piece..urgentEnd)
        // Sequential download fetches the window in order, from the first missing piece. After a jump forward that
        // piece lies behind the read position, so the window is raised above it.
        val raise = firstMissingPiece() < piece
        if (previous == -1 || jump || requestedUpTo < piece) {
            // The old window's missing pieces would otherwise keep competing with the new one for bandwidth.
            if (windowStart >= 0) {
                val stale = (windowStart..requestedUpTo).filter { (it < piece || it > end) && it !in startupPieces && !access.havePiece(it) }
                if (stale.isNotEmpty()) access.deprioritize(stale)
            }
            // Before the first frame the player jumps between the file's start and its end (MKV cues, an MP4 index):
            // those pieces stay urgent until they're on disk, or each jump would drop the ones it jumped away from.
            val startup = if (jump) missing(firstReads).filter { it !in piece..urgentEnd } else emptyList()
            // A seek, or the player moving on to the resume point: it waits for this piece, so the swarm goes to it.
            // The first read is the start-up pieces' (already held), unless it starts elsewhere.
            if ((jump || previous == -1 && piece !in startupPieces) && !access.havePiece(piece)) {
                access.focus(urgent + startup, readNext(urgentEnd), "the player jumped to piece $piece")
            }
            // The first read is not a jump: dropping deadlines there would undo the start-up pieces' ones.
            access.prioritize(urgent + startup, if (raise) missing(urgentEnd + 1..end) else emptyList(), jump)
            windowStart = piece
            requestedUpTo = end
            return
        }
        // Moving forward one piece: renew the next pieces' deadlines, and raise only the pieces that entered the window,
        // not the whole window again (a 192 MB window is hundreds of pieces).
        access.prioritize(urgent, if (raise) missing(maxOf(urgentEnd, requestedUpTo) + 1..end) else emptyList(), jump = false)
        requestedUpTo = maxOf(end, requestedUpTo)
    }

    private fun isNewestConnection(connection: Any): Boolean = synchronized(connections) {
        if (connections.add(connection)) newestConnection = connection
        newestConnection === connection
    }

    private fun missing(pieces: Iterable<Int>): List<Int> = pieces.filterNot(access::havePiece)

    /** The last piece of the window after [piece] that is requested with deadlines. */
    private fun urgentEnd(piece: Int) = minOf(lastPieceOfFile, piece + maxOf(1, urgentPieces()) - 1)

    /** The missing pieces of about [Swarm.READ_NEXT_BYTES] after [piece]. */
    private fun readNext(piece: Int): List<Int> =
        missing(piece + 1..minOf(lastPieceOfFile, piece + (Swarm.READ_NEXT_BYTES / pieceLength).toInt()))

    private fun firstMissingPiece(): Int {
        var p = maxOf(completeUpTo, firstPiece)
        while (p <= lastPieceOfFile && access.havePiece(p)) p++
        completeUpTo = p
        return p
    }

    private fun awaitPiece(piece: Int, cancelled: () -> Boolean, passive: Boolean = false) {
        val start = System.nanoTime()
        val deadline = start + TimeUnit.MILLISECONDS.toNanos(readTimeoutMs)
        var checkedAt = start - CANCEL_CHECK_NS
        var focused = false
        while (true) {
            // A reader that went away (the player seeked) mustn't wait out the timeout. Asked about twice a second
            // (pieces can finish hundreds of times a second), and outside the lock: the check blocks for a moment,
            // and the engine's thread takes the lock to report finished pieces.
            val askNow = lock.withLock { waitForPiece(piece, deadline, checkedAt) }
            if (!askNow) return access.settle()
            // Whether a reported piece is in the file yet, or in case its report was missed (the alert queue
            // overflowed, say).
            if (access.recheckPiece(piece)) return access.settle()
            // Stuck, typically on a few last blocks asked of slow peers: every peer is put on it.
            if (!passive && !focused && System.nanoTime() - start >= FOCUS_AFTER_NS) {
                focused = true
                access.focus(missing(piece..urgentEnd(piece)), emptyList(), "waited ${(System.nanoTime() - start) / 1_000_000} ms for piece $piece")
            }
            if (System.nanoTime() - checkedAt >= CANCEL_CHECK_NS) {
                checkedAt = System.nanoTime()
                if (cancelled()) throw IOException("Reader went away")
            }
            // Reported but not in the file yet: libtorrent writes it within moments.
            if (access.havePiece(piece)) Thread.sleep(WRITE_POLL_MS)
        }
    }

    /**
     * Waits under the lock; false once [piece] can be read, true when it's time to ask libtorrent (outside the lock:
     * asking blocks for a moment, and the engine's thread takes the lock to report pieces): whether a reported piece
     * is in the file yet, and whether the reader went away.
     */
    private fun waitForPiece(piece: Int, deadline: Long, checkedAt: Long): Boolean {
        while (!access.readable(piece)) {
            if (closed) throw IOException("Stream closed")
            if (System.nanoTime() - checkedAt >= CANCEL_CHECK_NS) return true
            val left = deadline - System.nanoTime()
            if (left <= 0) throw IOException("Timed out waiting for data (piece $piece)")
            if (access.havePiece(piece)) return true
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

    /** Bytes available contiguously from where the player's last read ended (how much is buffered ahead). */
    fun bufferedAheadBytes(): Long {
        val from = lastReadEnd.coerceIn(0, length)
        val start = pieceAt(from)
        // Capped at the largest read-ahead: once the file is complete, the scan (run every second) would otherwise
        // walk every piece of it.
        val limit = minOf(lastPieceOfFile.toLong(), start + Swarm.MAX_READ_AHEAD_BYTES / pieceLength).toInt()
        var p = start
        while (p <= limit && access.havePiece(p)) p++
        val end = minOf(length, p.toLong() * pieceLength - fileOffset)
        return (end - from).coerceAtLeast(0)
    }

    private companion object {
        val CANCEL_CHECK_NS = TimeUnit.MILLISECONDS.toNanos(400)
        /** How long the reader waits for a piece before the whole swarm is put on it ([PieceAccess.focus]). */
        val FOCUS_AFTER_NS = TimeUnit.MILLISECONDS.toNanos(1_000)
        /** How often to ask whether a reported piece is in the file yet. */
        const val WRITE_POLL_MS = 5L
        /** How often a read looks again for the file to reach a piece that's in ([readFile]). */
        const val SHORT_READ_POLL_MS = 50L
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
