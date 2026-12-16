package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadWatchTest {
    @Test
    fun `no new bytes for the whole wait is a stall`() {
        val watch = DownloadWatch(stallMs = 1_000, startMs = 0)
        assertThat(watch.stalled(done = 10, paused = false, nowMs = 0)).isFalse()
        assertThat(watch.stalled(done = 10, paused = false, nowMs = 999)).isFalse()
        assertThat(watch.stalled(done = 10, paused = false, nowMs = 1_000)).isTrue()
    }

    @Test
    fun `progress starts the wait again`() {
        val watch = DownloadWatch(stallMs = 1_000, startMs = 0)
        watch.stalled(done = 10, paused = false, nowMs = 0)
        assertThat(watch.stalled(done = 11, paused = false, nowMs = 900)).isFalse()
        assertThat(watch.stalled(done = 11, paused = false, nowMs = 1_800)).isFalse()
        assertThat(watch.stalled(done = 11, paused = false, nowMs = 1_900)).isTrue()
    }

    @Test
    fun `time paused for a stream doesn't count`() {
        val watch = DownloadWatch(stallMs = 1_000, startMs = 0)
        watch.stalled(done = 10, paused = false, nowMs = 0)
        assertThat(watch.stalled(done = 10, paused = true, nowMs = 5_000)).isFalse()
        assertThat(watch.stalled(done = 10, paused = false, nowMs = 5_500)).isFalse()
        assertThat(watch.stalled(done = 10, paused = false, nowMs = 6_000)).isTrue()
    }
}
