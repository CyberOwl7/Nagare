package io.github.cyberowl7.nagare.player

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.player.PlaybackRecovery.Action
import org.junit.Test

/** The player gets over stream hiccups itself, and shows an error only when that keeps failing. */
class PlaybackRecoveryTest {
    private var now = 0L
    private val recovery = PlaybackRecovery { now }

    @Test
    fun `an error the player can't get over shows at once`() {
        assertThat(recovery.onError(recoverable = false)).isEqualTo(Action.GIVE_UP)
    }

    @Test
    fun `hiccups are prepared again, then the stream is opened again, then the error shows`() {
        repeat(PlaybackRecovery.MAX_REPREPARES) { assertThat(recovery.onError(true)).isEqualTo(Action.REPREPARE) }
        assertThat(recovery.onError(true)).isEqualTo(Action.REOPEN)
        // The reopened stream gets its own re-prepares.
        repeat(PlaybackRecovery.MAX_REPREPARES) { assertThat(recovery.onError(true)).isEqualTo(Action.REPREPARE) }
        assertThat(recovery.onError(true)).isEqualTo(Action.GIVE_UP)
    }

    @Test
    fun `hiccups spread over time never show an error`() {
        repeat(50) {
            assertThat(recovery.onError(true)).isEqualTo(Action.REPREPARE)
            now += PlaybackRecovery.WINDOW_MS / 2
        }
    }

    @Test
    fun `the stream can be opened again after a while`() {
        repeat(PlaybackRecovery.MAX_REPREPARES) { recovery.onError(true) }
        assertThat(recovery.onError(true)).isEqualTo(Action.REOPEN)
        now += PlaybackRecovery.REOPEN_EVERY_MS + 1
        repeat(PlaybackRecovery.MAX_REPREPARES) { recovery.onError(true) }
        assertThat(recovery.onError(true)).isEqualTo(Action.REOPEN)
    }

    @Test
    fun `retry starts over`() {
        repeat(PlaybackRecovery.MAX_REPREPARES * 2 + 1) { recovery.onError(true) }
        recovery.reset()
        assertThat(recovery.onError(true)).isEqualTo(Action.REPREPARE)
    }

    @Test
    fun `loads are retried patiently, refusals only a few times`() {
        assertThat(LoadRetry.delayMs(1)).isEqualTo(0)
        assertThat(LoadRetry.delayMs(2)).isEqualTo(1_000)
        assertThat(LoadRetry.delayMs(LoadRetry.MAX_RETRIES)).isEqualTo(4_000)
        assertThat(LoadRetry.retries(responseCode = null, errorCount = 15)).isTrue()
        assertThat(LoadRetry.retries(responseCode = 503, errorCount = 15)).isTrue()
        assertThat(LoadRetry.retries(responseCode = 408, errorCount = 15)).isTrue()
        assertThat(LoadRetry.retries(responseCode = 404, errorCount = LoadRetry.MAX_REFUSED_RETRIES)).isTrue()
        assertThat(LoadRetry.retries(responseCode = 404, errorCount = LoadRetry.MAX_REFUSED_RETRIES + 1)).isFalse()
    }
}
