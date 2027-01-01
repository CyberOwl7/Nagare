package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SwarmTest {
    @Test
    fun `read-ahead follows the download rate within its bounds`() {
        assertThat(Swarm.readAheadBytes(0)).isEqualTo(Swarm.MIN_READ_AHEAD_BYTES)
        assertThat(Swarm.readAheadBytes(500L shl 10)).isEqualTo(Swarm.MIN_READ_AHEAD_BYTES) // 500 KB/s
        assertThat(Swarm.readAheadBytes(4L shl 20)).isEqualTo(60L shl 20) // 4 MB/s → 15 s worth
        assertThat(Swarm.readAheadBytes(110L shl 20)).isEqualTo(Swarm.MAX_READ_AHEAD_BYTES) // Gigabit
    }

    @Test
    fun `a resumed episode also fetches the pieces around its guessed resume point`() {
        val mib = 1 shl 20
        // The owner's logs: 919 MB in 2 MiB pieces resumed 38.5 s into 24 minutes, the player read piece 12; 1.8 GB in
        // 1 MiB pieces (fonts attached before the video) resumed at 10 s, it read piece 16.
        assertThat(Swarm.resumePieces(0, 919_154_799, 2 * mib, 38.49 / 1440)).containsExactly(10, 11, 12, 13, 14).inOrder()
        assertThat(Swarm.resumePieces(0, 1_799_844_604, mib, 10.0 / 1420)).contains(16)
        // A file starting at piece 10: the guess falls in it, and never outside it.
        assertThat(Swarm.resumePieces(10L * mib, 100L * mib, mib, 0.5)).containsExactlyElementsIn(58..65).inOrder()
        assertThat(Swarm.resumePieces(10L * mib, 100L * mib, mib, 0.999)).containsExactly(107, 108, 109).inOrder()
        // From the start, or nothing known.
        for (fraction in listOf(null, 0.0, 1.0, Double.NaN)) assertThat(Swarm.resumePieces(0, 100L * mib, mib, fraction)).isEmpty()
    }

    @Test
    fun `startup pieces are the file's first piece, its end, then the rest of its start`() {
        val mib = 1 shl 20
        // 1 MiB pieces, a 400 MiB file starting at piece 10: four head pieces, the end, in the order players read.
        assertThat(Swarm.startupPieces(10L * mib, 400L * mib, mib)).containsExactly(10, 409, 11, 12, 13).inOrder()
        // 16 MiB pieces: one head piece, not 64 MiB of them.
        assertThat(Swarm.startupPieces(0, 1600L * mib, 16 * mib)).containsExactly(0, 99).inOrder()
        // The file ends just inside a piece: the previous piece holds most of its last megabyte.
        assertThat(Swarm.startupPieces(0, 100L * mib + 4096, 4 * mib)).containsExactly(0, 24, 25).inOrder()
        // A file that's mostly in another file's pieces, and a tiny file: no duplicates, nothing outside the file.
        assertThat(Swarm.startupPieces(3L * mib - 10, 20, mib)).containsExactly(2, 3).inOrder()
        assertThat(Swarm.startupPieces(5L * mib, mib.toLong(), mib)).containsExactly(5)
        assertThat(Swarm.startupPieces(0, 0, mib)).isEmpty()
        // Small pieces: the whole last megabyte, not two pieces of it.
        assertThat(Swarm.startupPieces(0, 100L * mib, mib / 8).subList(1, 9)).containsExactlyElementsIn(792..799).inOrder()
        assertThat(Swarm.firstReads(0, 100L * mib, mib / 8)).containsExactlyElementsIn(listOf(0) + (792..799)).inOrder()
        // A preload fetches more of the start.
        assertThat(Swarm.startupPieces(0, 400L * mib, mib, headBytes = Swarm.PRELOAD_HEAD_BYTES)).hasSize(9)
    }

    @Test
    fun `only udp and http trackers are announced to`() {
        val own = listOf("udp://a.example:80/announce", "wss://b.example", "ws://c.example", "HTTPS://d.example/announce", "WSS://e.example", "http://f.example/announce", "")
        val usable = listOf("udp://a.example:80/announce", "HTTPS://d.example/announce", "http://f.example/announce")
        assertThat(Swarm.trackers(own, withPublic = false)).containsExactlyElementsIn(usable).inOrder()
        assertThat(Swarm.trackers(own, withPublic = true)).containsExactlyElementsIn(usable + Swarm.PUBLIC_TRACKERS).inOrder()
        // One the addon sent as well isn't announced to twice.
        assertThat(Swarm.trackers(Swarm.PUBLIC_TRACKERS.take(2), withPublic = true)).containsExactlyElementsIn(Swarm.PUBLIC_TRACKERS).inOrder()
    }

    @Test
    fun `deadlines grow with the position`() {
        assertThat(Swarm.deadlineMs(0)).isEqualTo(0)
        assertThat(Swarm.deadlineMs(3)).isGreaterThan(Swarm.deadlineMs(1))
    }

    @Test
    fun `the urgent window spans about 8 MB, in whole pieces`() {
        assertThat(Swarm.urgentPieces(1 shl 20)).isEqualTo(8)
        assertThat(Swarm.urgentPieces(16 shl 20)).isEqualTo(2) // never fewer than the next two pieces
        assertThat(Swarm.urgentPieces(16 shl 10)).isEqualTo(16) // tiny pieces: not hundreds of deadlines
        assertThat(Swarm.urgentPieces(0)).isEqualTo(2)
        // About 2 s of the download rate: while a stream starts, the first pieces don't share the swarm with 8 MB.
        assertThat(Swarm.urgentPieces(1 shl 20, downloadRateBytesPerSec = 0)).isEqualTo(2)
        assertThat(Swarm.urgentPieces(1 shl 20, downloadRateBytesPerSec = 2L shl 20)).isEqualTo(4)
        assertThat(Swarm.urgentPieces(1 shl 20, downloadRateBytesPerSec = 50L shl 20)).isEqualTo(8)
    }

    @Test
    fun `a stream looks slow only after the grace period and below the needed rate`() {
        assertThat(Swarm.looksSlow(5_000, 0, null)).isFalse()
        assertThat(Swarm.looksSlow(20_000, 100L shl 10, null)).isTrue()
        assertThat(Swarm.looksSlow(20_000, 2L shl 20, null)).isFalse()
        // A 1080p release at about 1 MB/s needs more than 600 KB/s.
        assertThat(Swarm.looksSlow(20_000, 600L shl 10, 1L shl 20)).isTrue()
    }

    @Test
    fun `public trackers are well-formed announce urls`() {
        Swarm.PUBLIC_TRACKERS.forEach { assertThat(it).matches("^(udp|https?)://[a-z0-9.-]+:\\d+/announce$") }
        assertThat(Swarm.PUBLIC_TRACKERS).containsNoDuplicates()
    }
}
