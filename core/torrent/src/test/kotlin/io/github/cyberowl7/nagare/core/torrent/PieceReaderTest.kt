package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.DebugLog
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class PieceReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private data class Request(val urgent: List<Int>, val ahead: List<Int>, val jump: Boolean)

    private open class FakeAccess : PieceAccess {
        val have = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        val requests = CopyOnWriteArrayList<Request>()
        override fun havePiece(piece: Int) = piece in have
        val lowered = CopyOnWriteArrayList<Int>()
        override fun prioritize(urgent: List<Int>, ahead: List<Int>, jump: Boolean) { requests += Request(urgent, ahead, jump) }
        override fun deprioritize(pieces: List<Int>) { lowered += pieces }
        val focused = CopyOnWriteArrayList<List<Int>>()
        @Volatile var settled = 0
        override fun focus(pieces: List<Int>, then: List<Int>, reason: String) { focused += pieces }
        override fun settle() { settled++ }
    }

    // A 3-file torrent with 100-byte pieces; our file starts at offset 250 and is 1000 bytes long (pieces 2..12).
    // The next 2 pieces are urgent.
    private fun reader(
        access: FakeAccess,
        timeoutMs: Long = 2_000,
        readAhead: () -> Long = { 300 },
        startupPieces: List<Int> = emptyList(),
        firstReads: List<Int> = startupPieces,
    ): Pair<PieceReader, ByteArray> {
        val bytes = ByteArray(1000) { it.toByte() }
        val f = tmp.newFile("ep.mkv").apply { writeBytes(bytes) }
        return PieceReader(
            f, fileOffset = 250, length = 1000, pieceLength = 100, numPieces = 20, access = access,
            readAhead = readAhead, urgentPieces = { 2 }, startupPieces = startupPieces, firstReads = firstReads, readTimeoutMs = timeoutMs,
        ) to bytes
    }

    @Test
    fun `maps positions to pieces and never reads past a piece`() {
        val access = FakeAccess().apply { have += 2 }
        val (r, bytes) = reader(access)
        assertThat(r.firstPiece).isEqualTo(2)
        assertThat(r.lastPieceOfFile).isEqualTo(12)
        val buf = ByteArray(500)
        val n = r.read(0, buf, 0, 500)
        assertThat(n).isEqualTo(50) // piece 2 covers torrent bytes 200..299 = file bytes 0..49
        assertThat(buf.copyOf(n)).isEqualTo(bytes.copyOf(50))
        // The first read keeps the start-up deadlines. Nothing before the file's start is missing: sequential download
        // fetches the window in order without raising it.
        assertThat(access.requests.first()).isEqualTo(Request(urgent = listOf(3), ahead = emptyList(), jump = false))
    }

    @Test
    fun `a read on a connection replaced by a newer one leaves the priorities alone`() {
        val access = FakeAccess().apply { have += (2..12).toList() }
        val (r, _) = reader(access)
        val buf = ByteArray(10)
        val old = { false }
        val new = { false }
        r.read(0, buf, 0, 10, old)
        r.read(800, buf, 0, 10, new) // the player seeked: a new connection
        val before = access.requests.size
        r.read(10, buf, 0, 10, old) // the old connection reads on for a moment
        assertThat(access.requests.size).isEqualTo(before)
        assertThat(r.currentPiece).isEqualTo(r.pieceAt(800))
    }

    @Test
    fun `debug mode checks a served piece against its hash and logs one that doesn't match`() {
        val lines = CopyOnWriteArrayList<String>()
        DebugLog.sink = DebugLog.Sink { tag, message -> lines += "$tag: $message" }
        try {
            lateinit var bytes: ByteArray
            fun sha1(from: Int) = java.security.MessageDigest.getInstance("SHA-1").digest(bytes.copyOfRange(from, from + 100))
                .joinToString("") { "%02x".format(it) }
            // Piece 3 is file bytes 50..149 and has its right hash; piece 4 (150..249) stands for one whose bytes
            // aren't in the file yet.
            val access = object : FakeAccess() {
                override fun pieceSha1(piece: Int) = when (piece) { 3 -> sha1(50); 4 -> "00".repeat(20); else -> null }
            }.apply { have += listOf(3, 4) }
            val (r, b) = reader(access)
            bytes = b
            val buf = ByteArray(10)
            r.read(50, buf, 0, 10)
            r.read(150, buf, 0, 10)
            r.read(160, buf, 0, 10) // checked once only

            val verify = lines.filter { it.startsWith("verify:") && "served" in it }
            assertThat(verify).hasSize(1)
            assertThat(verify.single()).contains("piece 4 served but the file doesn't match its hash")
            r.close()
        } finally {
            DebugLog.sink = null
        }
    }

    @Test
    fun `a piece reported finished is served only once it's in the file`() {
        // libtorrent's memory-mapped back-end reports a piece once it passes its check, maybe before writing all of
        // it: the file still had zeros there, which played as corrupt video.
        val written = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        val access = object : FakeAccess() {
            override fun readable(piece: Int) = piece in written
            override fun recheckPiece(piece: Int) = piece in written
        }.apply { have += 5 }
        val (r, bytes) = reader(access)
        val buf = ByteArray(10)
        var n = -1
        val read = thread { n = r.read(300, buf, 0, 10) } // file 300 = torrent 550 = piece 5
        read.join(150)
        assertThat(read.isAlive).isTrue()

        written += 5
        read.join(2_000)
        assertThat(read.isAlive).isFalse()
        assertThat(n).isEqualTo(10)
        assertThat(buf).isEqualTo(bytes.copyOfRange(300, 310))
    }

    @Test
    fun `blocks until the piece arrives`() {
        val access = FakeAccess()
        val (r, bytes) = reader(access)
        thread {
            Thread.sleep(200)
            access.have += 5
            r.onPieceFinished(5)
        }
        val buf = ByteArray(10)
        val n = r.read(300, buf, 0, 10) // file 300 = torrent 550 = piece 5
        assertThat(n).isEqualTo(10)
        assertThat(buf).isEqualTo(bytes.copyOfRange(300, 310))
    }

    @Test
    fun `sequential reads are not seeks, jumps are`() {
        val access = FakeAccess().apply { addAll(2..12) }
        val (r, _) = reader(access)
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100)
        r.read(50, buf, 0, 100)
        r.read(800, buf, 0, 100)
        // The first read keeps the start-up deadlines; a forward step renews the next pieces' deadlines.
        assertThat(access.requests.map { it.jump }).containsExactly(false, false, true).inOrder()
        // From where the read ended (file 850, the end of piece 10) to the file's end: what was read isn't ahead.
        assertThat(r.bufferedAheadBytes()).isEqualTo(150)
    }

    @Test
    fun `a side reader's peeks don't move the read position`() {
        val access = FakeAccess().apply { addAll(2..12) }
        val (r, bytes) = reader(access)
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100)
        val n = r.peek(800, buf, 0, 100)
        assertThat(buf.copyOf(n)).isEqualTo(bytes.copyOfRange(800, 800 + n))
        r.read(50, buf, 0, 100)
        // The peek asked for nothing, and the player's next read is still a step forward, not a jump.
        assertThat(access.requests.map { it.jump }).containsExactly(false, false).inOrder()
        assertThat(r.currentPiece).isEqualTo(3)
    }

    @Test(expected = IOException::class)
    fun `times out without data`() {
        val (r, _) = reader(FakeAccess(), timeoutMs = 300)
        r.read(0, ByteArray(10), 0, 10)
    }

    @Test(expected = IOException::class)
    fun `closing unblocks readers`() {
        val (r, _) = reader(FakeAccess(), timeoutMs = 10_000)
        thread { Thread.sleep(200); r.close() }
        r.read(0, ByteArray(10), 0, 10)
    }

    @Test
    fun `past missing pieces, moving forward raises only pieces that entered the window, and the window follows the rate`() {
        val access = FakeAccess().apply { addAll(6..8) } // pieces 2..5 are missing: sequential download would fetch them first
        var ahead = 300L
        val (r, _) = reader(access, readAhead = { ahead })
        val buf = ByteArray(100)
        r.read(350, buf, 0, 100) // piece 6: urgent 6..7 (on disk), window up to 10
        r.read(450, buf, 0, 100) // piece 7: only 11 entered the window
        ahead = 700 // the swarm got faster
        r.read(550, buf, 0, 100) // piece 8: urgent 8..9, window up to 12 (the file's end)
        assertThat(access.requests).containsExactly(
            Request(urgent = emptyList(), ahead = listOf(9, 10), jump = false),
            Request(urgent = emptyList(), ahead = listOf(11), jump = false),
            Request(urgent = listOf(9), ahead = listOf(12), jump = false),
        ).inOrder()
    }

    @Test
    fun `start-up pieces stay urgent across the player's jumps until they're on disk`() {
        // The player reads the header (piece 2), jumps to the index at the end (piece 12), then back to the start.
        val access = FakeAccess().apply { have += 2; have += 12 }
        val (r, _) = reader(access, startupPieces = listOf(2, 12, 3, 4))
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100)
        r.read(950, buf, 0, 50)
        r.read(10, buf, 0, 40)
        assertThat(access.requests).containsExactly(
            Request(urgent = listOf(3), ahead = emptyList(), jump = false),
            Request(urgent = listOf(3, 4), ahead = emptyList(), jump = true),
            Request(urgent = listOf(3, 4), ahead = emptyList(), jump = true),
        ).inOrder()
        assertThat(access.lowered).containsExactly(5, 6).inOrder() // the head's other pieces go back to normal
        assertThat(access.focused).isEmpty() // the jumps' pieces were there: nothing to wait for
    }

    @Test
    fun `a jump makes only the first reads urgent again, not every start-up piece`() {
        val access = FakeAccess().apply { have += 2; have += 12 }
        val (r, _) = reader(access, startupPieces = listOf(2, 11, 12, 3, 4, 5, 6), firstReads = listOf(2, 11, 12))
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100)
        r.read(950, buf, 0, 50)
        assertThat(access.requests.last()).isEqualTo(Request(urgent = listOf(11), ahead = emptyList(), jump = true))
        assertThat(access.lowered).isEmpty() // the others keep their turn
    }

    @Test
    fun `a jump to a missing piece puts the swarm on it, until it's there`() {
        // A seek's target took 12 s while the whole file downloaded around it (owner's debug log).
        val access = FakeAccess().apply { addAll(2..4) }
        val (r, bytes) = reader(access)
        val buf = ByteArray(10)
        r.read(0, buf, 0, 10)
        val read = thread { r.read(700, buf, 0, 10) } // file 700 = torrent 950 = piece 9
        Thread.sleep(200)
        assertThat(access.focused).containsExactly(listOf(9, 10)) // the piece read and the next urgent one
        val settledBefore = access.settled
        access.have += 9
        r.onPieceFinished(9)
        read.join(2_000)
        assertThat(buf).isEqualTo(bytes.copyOfRange(700, 710))
        assertThat(access.settled).isGreaterThan(settledBefore)
    }

    @Test
    fun `a piece waited on for a second puts the swarm on it`() {
        // A piece hung 10 s on its last two blocks, asked of slow peers (owner's debug log).
        val access = FakeAccess().apply { have += 2 }
        val (r, _) = reader(access, timeoutMs = 5_000)
        val buf = ByteArray(10)
        r.read(0, buf, 0, 10)
        val read = thread { r.read(50, buf, 0, 10) } // the next piece, 3: no jump
        Thread.sleep(500)
        assertThat(access.focused).isEmpty()
        Thread.sleep(1_000)
        assertThat(access.focused).containsExactly(listOf(3, 4))
        access.have += 3
        r.onPieceFinished(3)
        read.join(2_000)
        assertThat(read.isAlive).isFalse()
    }

    @Test
    fun `a missed finished report doesn't leave the read waiting`() {
        val access = object : FakeAccess() {
            override fun recheckPiece(piece: Int) = true // on disk, but its alert never came
        }
        val (r, bytes) = reader(access, timeoutMs = 1_500)
        val buf = ByteArray(10)
        assertThat(r.read(300, buf, 0, 10)).isEqualTo(10)
        assertThat(buf).isEqualTo(bytes.copyOfRange(300, 310))
    }

    @Test
    fun `a jump lowers the old window's pieces it no longer needs`() {
        val access = FakeAccess().apply { addAll(2..3); addAll(9..12) }
        val (r, _) = reader(access)
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100) // piece 2: window 2..6
        r.read(50, buf, 0, 100) // piece 3: window up to 7
        assertThat(access.lowered).isEmpty()
        r.read(750, buf, 0, 100) // piece 10: window 10..12 (the file's end); 2..7 left behind, nothing overlaps
        assertThat(access.lowered).containsExactly(4, 5, 6, 7).inOrder() // 2 and 3 are on disk already
    }

    @Test
    fun `a reader that went away stops waiting long before the timeout`() {
        val (r, _) = reader(FakeAccess(), timeoutMs = 30_000)
        val started = System.currentTimeMillis()
        val e = runCatching { r.read(0, ByteArray(10), 0, 10) { System.currentTimeMillis() - started > 300 } }.exceptionOrNull()
        assertThat(e).isInstanceOf(IOException::class.java)
        assertThat(System.currentTimeMillis() - started).isLessThan(3_000)
    }

    @Test(expected = IOException::class)
    fun `a read that a close overtakes doesn't open the file again`() {
        lateinit var r: PieceReader
        val access = object : PieceAccess {
            // The piece arrives just as the stream is closed (the episode was deleted, say).
            override fun havePiece(piece: Int) = true.also { r.close() }
            override fun prioritize(urgent: List<Int>, ahead: List<Int>, jump: Boolean) = Unit
            override fun deprioritize(pieces: List<Int>) = Unit
        }
        val f = tmp.newFile("ep.mkv").apply { writeBytes(ByteArray(1000)) }
        r = PieceReader(f, fileOffset = 0, length = 1000, pieceLength = 100, numPieces = 10, access = access)
        r.read(0, ByteArray(10), 0, 10)
    }

    @Test
    fun `a piece that's in but past the file's end yet is read once the file reaches it`() {
        val access = FakeAccess().apply { have += 0 }
        // libtorrent says the piece is in; the file doesn't have its bytes for a moment.
        val f = tmp.newFile("late.mkv")
        val r = PieceReader(f, fileOffset = 0, length = 1000, pieceLength = 100, numPieces = 10, access = access)
        val bytes = ByteArray(100) { (it + 1).toByte() }
        val writer = thread {
            Thread.sleep(200)
            f.writeBytes(bytes)
        }
        val buf = ByteArray(100)
        val n = r.read(0, buf, 0, 100)
        writer.join()
        assertThat(n).isGreaterThan(0)
        assertThat(buf.copyOf(n)).isEqualTo(bytes.copyOf(n))
    }

    @Test
    fun `a file that never reaches a piece that's in fails the read instead of ending the stream`() {
        val access = FakeAccess().apply { have += 5 }
        val f = tmp.newFile("short.mkv").apply { writeBytes(ByteArray(100)) }
        val r = PieceReader(f, fileOffset = 0, length = 1000, pieceLength = 100, numPieces = 10, access = access, shortReadWaitMs = 300)
        val e = runCatching { r.read(500, ByteArray(10), 0, 10) }.exceptionOrNull()
        assertThat(e).isInstanceOf(IOException::class.java)
    }

    private fun FakeAccess.addAll(range: IntRange) = range.forEach { have += it }
}
