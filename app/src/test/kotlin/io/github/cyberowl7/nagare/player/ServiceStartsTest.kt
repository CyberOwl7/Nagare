package io.github.cyberowl7.nagare.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The streaming service never stops while a start is on its way, and stops once it arrives. */
class ServiceStartsTest {
    @Test
    fun `a stop with no start pending stops at once`() {
        val s = ServiceStarts()
        assertThat(s.stopRequested()).isTrue()
    }

    @Test
    fun `a stop during a start waits for it, then the service stops itself`() {
        val s = ServiceStarts()
        s.beforeStart()
        assertThat(s.stopRequested()).isFalse()
        assertThat(s.arrived(counted = true, external = false)).isTrue()
        // Only once.
        assertThat(s.arrived(counted = false, external = false)).isFalse()
    }

    @Test
    fun `a newer start overrides a waiting stop`() {
        val s = ServiceStarts()
        s.beforeStart()
        s.stopRequested()
        s.beforeStart()
        assertThat(s.arrived(counted = true, external = false)).isFalse()
        assertThat(s.arrived(counted = true, external = false)).isFalse()
        assertThat(s.pendingStarts).isEqualTo(0)
    }

    @Test
    fun `an external open isn't cancelled by the stop of the stream before it`() {
        val s = ServiceStarts()
        s.beforeStart() // keep-alive for the in-app stream
        s.stopRequested() // that stream stops; the stop waits
        assertThat(s.arrived(counted = true, external = true)).isFalse()
    }

    @Test
    fun `a start that fails to send puts the waiting stop back`() {
        val s = ServiceStarts()
        s.beforeStart()
        s.stopRequested()
        val stopWas = s.beforeStart()
        s.startFailed(stopWas)
        assertThat(s.pendingStarts).isEqualTo(1)
        // The first start arrives and the stop still stands.
        assertThat(s.arrived(counted = true, external = false)).isTrue()
    }

    @Test
    fun `the notification's Stop action isn't counted`() {
        val s = ServiceStarts()
        s.beforeStart()
        assertThat(s.arrived(counted = false, external = false)).isFalse()
        assertThat(s.pendingStarts).isEqualTo(1)
    }
}
