package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class PieceReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeAccess : PieceAccess {
        val have = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        val requests = CopyOnWriteArrayList<Pair<IntRange, Boolean>>()
        override fun havePiece(piece: Int) = piece in have
        val lowered = CopyOnWriteArrayList<Int>()
        override fun prioritize(pieces: IntRange, seek: Boolean, urgentFrom: Int) { requests += pieces to seek }
        override fun deprioritize(pieces: List<Int>) { lowered += pieces }
    }

    // A 3-file torrent with 100-byte pieces; our file starts at offset 250 and is 1000 bytes long.
    private fun reader(access: FakeAccess, timeoutMs: Long = 2_000, readAhead: () -> Long = { 300 }): Pair<PieceReader, ByteArray> {
        val bytes = ByteArray(1000) { it.toByte() }
        val f = tmp.newFile("ep.mkv").apply { writeBytes(bytes) }
        return PieceReader(
            f, fileOffset = 250, length = 1000, pieceLength = 100, numPieces = 20, access = access,
            readAhead = readAhead, readTimeoutMs = timeoutMs,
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
        assertThat(access.requests.first()).isEqualTo((2..6) to false) // the first read keeps the start-up deadlines
    }

    @Test
    fun `blocks until the piece arrives`() {
        val access = FakeAccess()
        val (r, bytes) = reader(access)
        thread {
            Thread.sleep(200)
            access.have += 5
            r.onPieceFinished()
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
        // The first read keeps the start-up deadlines; a forward step tightens the next pieces and adds the new one.
        assertThat(access.requests.map { it.second }).containsExactly(false, false, false, true).inOrder()
        assertThat(r.bufferedAheadBytes()).isEqualTo(300) // pieces 10, 11 and 12 are on disk from the read position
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
    fun `moving forward only requests pieces that entered the window, and the window follows the rate`() {
        val access = FakeAccess().apply { addAll(2..12) }
        var ahead = 300L
        val (r, _) = reader(access, readAhead = { ahead })
        val buf = ByteArray(100)
        r.read(0, buf, 0, 100) // piece 2: window 2..6
        r.read(50, buf, 0, 100) // piece 3: window 3..7: next pieces 3..5 tightened, only 7 is new
        ahead = 700 // the swarm got faster
        r.read(150, buf, 0, 100) // piece 4: window 4..11
        assertThat(access.requests.map { it.first }).containsExactly(2..6, 3..5, 7..7, 4..6, 8..11).inOrder()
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
        assertThat(access.lowered).containsExactly(2, 3, 4, 5, 6, 7).inOrder()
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
            override fun prioritize(pieces: IntRange, seek: Boolean, urgentFrom: Int) = Unit
            override fun deprioritize(pieces: List<Int>) = Unit
        }
        val f = tmp.newFile("ep.mkv").apply { writeBytes(ByteArray(1000)) }
        r = PieceReader(f, fileOffset = 0, length = 1000, pieceLength = 100, numPieces = 10, access = access)
        r.read(0, ByteArray(10), 0, 10)
    }

    private fun FakeAccess.addAll(range: IntRange) = range.forEach { have += it }
}
