package io.github.cyberowl7.nagare.core.data.net

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RequestPacerTest {
    private var now = 0L
    private val slept = mutableListOf<Long>()
    private val pacer = RequestPacer({ now }, { nanos -> slept += nanos; now += nanos })

    @Test
    fun `a burst goes at once, then requests leave at the set rate`() {
        val lane = pacer.newLane()
        val second = 1_000_000_000L
        // 1 per second: a burst of 5, then one each second.
        repeat(5) { pacer.acquire(lane, second) }
        assertThat(slept).isEmpty()
        pacer.acquire(lane, second)
        pacer.acquire(lane, second)
        assertThat(slept).containsExactly(second, second).inOrder()
    }

    @Test
    fun `idle time refills the burst`() {
        val lane = pacer.newLane()
        val second = 1_000_000_000L
        repeat(5) { pacer.acquire(lane, second) }
        now += 3 * second
        repeat(3) { pacer.acquire(lane, second) }
        assertThat(slept).isEmpty()
    }

    @Test
    fun `unpaced hosts never wait`() {
        val lane = pacer.newLane()
        repeat(100) { pacer.acquire(lane, 0) }
        assertThat(slept).isEmpty()
    }
}
