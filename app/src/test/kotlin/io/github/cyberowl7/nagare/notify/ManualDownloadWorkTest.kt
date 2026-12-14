package io.github.cyberowl7.nagare.notify

import androidx.work.NetworkType
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.player.PlaybackRequest
import org.junit.Test

/** A download asked for on a show page: what its queued work carries. */
class ManualDownloadWorkTest {
    private val picked = PlaybackRequest(7, 3, "Show · Episode 3", "key", infoHash = "a".repeat(40), fileIdx = 2)

    @Test
    fun `a new one names only the episode, and picks its stream when it starts`() {
        val work = DownloadWorker.manualWork(7, 3, "Show · Episode 3", wifiOnly = false)
        val input = work.workSpec.input
        assertThat(input.getBoolean("manual", false)).isTrue()
        assertThat(input.getInt("anime", -1)).isEqualTo(7)
        assertThat(input.getInt("episode", -1)).isEqualTo(3)
        assertThat(input.getString("request")).isNull()
        assertThat(work.workSpec.constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)
        assertThat(work.tags).contains(DownloadWorker.TAG_MANUAL)
    }

    @Test
    fun `queued again while its torrent is busy, it keeps the stream it picked`() {
        val work = DownloadWorker.manualWork(7, 3, "Show · Episode 3", wifiOnly = true, delayMs = 60_000, picked = picked)
        val input = work.workSpec.input
        assertThat(input.getBoolean("manual", false)).isTrue()
        assertThat(PlaybackRequest.decode(input.getString("request")!!)).isEqualTo(picked)
        assertThat(work.workSpec.initialDelay).isEqualTo(60_000L)
        assertThat(work.workSpec.constraints.requiredNetworkType).isEqualTo(NetworkType.UNMETERED)
    }
}
