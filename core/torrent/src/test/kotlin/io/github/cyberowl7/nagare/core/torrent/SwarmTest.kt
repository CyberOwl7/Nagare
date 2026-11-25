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
    fun `startup pieces cover the first megabytes and the end of the file`() {
        // 1 MiB pieces: 4 head pieces, then the last two.
        assertThat(Swarm.startupPieces(10, 400, 1 shl 20)).containsExactly(10, 11, 12, 13, 399, 400).inOrder()
        // 16 MiB pieces: at least two head pieces.
        assertThat(Swarm.startupPieces(0, 100, 16 shl 20)).containsExactly(0, 1, 99, 100).inOrder()
        // A tiny file: no duplicates, nothing outside the file.
        assertThat(Swarm.startupPieces(5, 6, 1 shl 20)).containsExactly(5, 6).inOrder()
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
