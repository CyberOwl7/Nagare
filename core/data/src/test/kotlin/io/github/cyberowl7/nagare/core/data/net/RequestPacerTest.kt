package io.github.cyberowl7.nagare.core.data.net

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.RateLimits
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import kotlin.io.path.createTempDirectory

class RequestPacerTest {
    private var now = 0L
    private val slept = mutableListOf<Long>()
    private val pacer = RequestPacer({ now }, { nanos -> slept += nanos; now += nanos })
    private val second = 1_000_000_000L

    /** When each of [count] requests made back to back is let through. */
    private fun sendTimes(lane: RequestPacer.Lane, count: Int, interval: Long = second) = (1..count).map { pacer.acquire(lane, interval); now }

    @Test
    fun `a burst goes at once, then requests leave at the set rate`() {
        // 1 per second: a burst of 5, then one each second.
        assertThat(sendTimes(pacer.lane("a"), 7)).containsExactly(0L, 0L, 0L, 0L, 0L, second, 2 * second).inOrder()
    }

    @Test
    fun `idle time refills the burst`() {
        val lane = pacer.lane("a")
        sendTimes(lane, 5)
        now += 3 * second
        repeat(3) { pacer.acquire(lane, second) }
        assertThat(slept).isEmpty()
    }

    @Test
    fun `unpaced hosts never wait`() {
        val lane = pacer.lane("a")
        repeat(100) { pacer.acquire(lane, 0) }
        assertThat(slept).isEmpty()
    }

    @Test
    fun `a request cancelled while waiting stops waiting and gives its slot to the next one`() {
        val lane = pacer.lane("a")
        sendTimes(lane, 5)
        assertThrows(IOException::class.java) { pacer.acquire(lane, second) { now > 0 } }
        assertThat(now).isLessThan(second)
        pacer.acquire(lane, second)
        assertThat(now).isEqualTo(second)
    }

    @Test
    fun `a request cancelled before its turn doesn't use up the burst`() {
        val lane = pacer.lane("a")
        assertThrows(IOException::class.java) { pacer.acquire(lane, second) { true } }
        assertThat(sendTimes(lane, 5)).containsExactly(0L, 0L, 0L, 0L, 0L)
    }

    @Test
    fun `background requests leave part of the burst for the user's own`() {
        // 1 per second: a burst of 5, of which background requests leave 2 (and the slot they'd take) free.
        val lane = pacer.lane("a")
        val background = (1..5).map { pacer.acquireBackground(lane, second); now }
        assertThat(background).containsExactly(0L, 0L, 0L, second, 2 * second).inOrder()
        // Right after them, the user's requests still get two at once.
        val start = now
        assertThat(sendTimes(lane, 3).map { it - start }).containsExactly(0L, 0L, second).inOrder()
    }

    @Test
    fun `a background request behind a long queue gives way for a while, then queues`() {
        val lane = pacer.lane("a")
        lane.nextSlot = 40 * second // requests booked for the next 40 s
        pacer.acquireBackground(lane, second)
        // Gave way for 20 s, then took the next slot like anyone else (the burst lets it go 4 s early).
        assertThat(now).isEqualTo(36 * second)
    }

    @Test
    fun `a cancelled background request takes no slot`() {
        val lane = pacer.lane("a")
        assertThrows(IOException::class.java) { pacer.acquireBackground(lane, second) { true } }
        assertThat(sendTimes(lane, 5)).containsExactly(0L, 0L, 0L, 0L, 0L)
    }

    @Test
    fun `fresh cached responses skip the pacer`() {
        val server = MockWebServer().apply { start() }
        val cacheDir = createTempDirectory("pacer").toFile()
        try {
            server.enqueue(MockResponse.Builder().addHeader("Cache-Control", "max-age=600").body("hi").build())
            val strict = RequestPacer({ now }, { throw AssertionError("paced a cached response") }).apply {
                limits = RateLimits(otherPerSecond = 1)
            }
            val client = OkHttpClient.Builder()
                .addInterceptor(strict)
                .cache(Cache(cacheDir, 1L shl 20))
                .proxy(Proxy.NO_PROXY)
                .dns(object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByName(server.hostName)) })
                .build()
            val url = server.url("/a").newBuilder().host("pacer.test").build()
            client.newCall(Request(url)).execute().use { assertThat(it.body.string()).isEqualTo("hi") }
            // The rest of the burst used up: a request that went to the pacer now would have to wait.
            repeat(4) { strict.acquire(strict.lane("pacer.test"), second) }
            client.newCall(Request(url)).execute().use {
                assertThat(it.body.string()).isEqualTo("hi")
                assertThat(it.cacheResponse).isNotNull()
            }
            assertThat(server.requestCount).isEqualTo(1)
        } finally {
            server.close()
            cacheDir.deleteRecursively()
        }
    }
}
