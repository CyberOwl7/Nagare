package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.Inet6Address
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class LocalStreamServerTest {
    private val server = LocalStreamServer()
    private val data = ByteArray(300_000) { (it % 251).toByte() }

    private val source = object : RangeSource {
        override val length = data.size.toLong()
        override val mimeType = "video/x-matroska"
        override val fileName = "Show - 01.mkv"
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int {
            // Return short reads to exercise the server's loop.
            val n = minOf(length, 1000, data.size - position.toInt())
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }
        override fun close() = Unit
    }

    @After fun tearDown() = server.stop()

    private fun get(url: String, range: String? = null, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            range?.let { setRequestProperty("Range", it) }
        }

    @Test
    fun `a client that hangs up frees a read waiting for data`() {
        val gave = java.util.concurrent.CountDownLatch(1)
        val waiting = object : RangeSource {
            override val length = 1000L
            override val mimeType = "video/x-matroska"
            override val fileName = "slow.mkv"
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int {
                // Data that never comes, like a piece no peer has.
                while (!cancelled()) Thread.sleep(50)
                gave.countDown()
                throw java.io.IOException("Reader went away")
            }
            override fun close() = Unit
        }
        val url = URL(server.register(waiting))
        java.net.Socket(url.host, url.port).use { s ->
            s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            s.getOutputStream().flush()
            s.getInputStream().read() // the response head arrives before the body blocks
        }
        assertThat(gave.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun `a request can't fill the memory with headers`() {
        val url = URL(server.register(source))
        java.net.Socket(url.host, url.port).use { s ->
            s.soTimeout = 5000
            val headers = (1..1000).joinToString("") { "X-$it: y\r\n" }
            runCatching { s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\n$headers\r\n".toByteArray()) }
            // Closed without an answer (or reset, with some of it unread).
            assertThat(runCatching { s.getInputStream().read() }.getOrDefault(-1)).isEqualTo(-1)
        }
    }

    @Test
    fun `connections that ask for nothing are limited, and make way when they go`() {
        val url = URL(server.register(source))
        val idle = List(100) { java.net.Socket(url.host, url.port).apply { soTimeout = 5000 } }
        // The ones past the limit are closed right away; the others are waited for.
        assertThat(runCatching { idle.last().getInputStream().read() }.getOrDefault(-1)).isEqualTo(-1)
        idle.forEach { it.close() }
        val deadline = System.nanoTime() + 5_000_000_000
        while (runCatching { get(url.toString()).responseCode }.getOrNull() != 200) {
            assertThat(System.nanoTime()).isLessThan(deadline)
            Thread.sleep(50)
        }
    }

    @Test
    fun `a request that shouldn't wait long is cut short, the client still there`() {
        val waiting = object : RangeSource {
            override val length = 1000L
            override val mimeType = "video/x-matroska"
            override val fileName = "slow.mkv"
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int {
                val start = System.nanoTime()
                while (!cancelled()) {
                    if (System.nanoTime() - start > 5_000_000_000) return length
                    Thread.sleep(10)
                }
                throw java.io.IOException("Reader went away")
            }
            override fun close() = Unit
        }
        val c = get(server.register(waiting)).apply { setRequestProperty(LocalStreamServer.MAX_WAIT_HEADER, "200") }
        val start = System.nanoTime()
        assertThat(runCatching { c.inputStream.readBytes() }.getOrNull()?.size ?: 0).isEqualTo(0)
        assertThat(System.nanoTime() - start).isLessThan(3_000_000_000)
    }

    @Test
    fun `serves whole file`() {
        val url = server.register(source)
        assertThat(url).endsWith("/Show%20-%2001.mkv")
        val c = get(url)
        assertThat(c.responseCode).isEqualTo(200)
        assertThat(c.getHeaderField("Content-Length")).isEqualTo("300000")
        assertThat(c.getHeaderField("Accept-Ranges")).isEqualTo("bytes")
        assertThat(c.contentType).isEqualTo("video/x-matroska")
        assertThat(c.inputStream.readBytes()).isEqualTo(data)
    }

    @Test
    fun `urls use 127_0_0_1 whatever the platform's default loopback`() {
        // Android's InetAddress.getLoopbackAddress() is ::1, which the player couldn't use; the network security
        // config only allows cleartext to 127.0.0.1 and localhost.
        assertThat(server.register(source)).startsWith("http://127.0.0.1:")
    }

    @Test
    fun `ipv6 hosts are bracketed`() {
        val v6 = InetAddress.getByName("::1") as Inet6Address
        assertThat(LocalStreamServer.urlHost(v6)).isEqualTo("[0:0:0:0:0:0:0:1]")
        assertThat(LocalStreamServer.urlHost(LocalStreamServer.IPV4_LOOPBACK)).isEqualTo("127.0.0.1")
    }

    @Test
    fun `serves over ipv6 when bound to it`() {
        val v6 = InetAddress.getByName("::1")
        val v6Server = LocalStreamServer(v6)
        try {
            val url = try {
                v6Server.register(source)
            } catch (e: java.io.IOException) {
                assumeTrue("no IPv6 loopback here: $e", false)
                return
            }
            assertThat(get(url, "bytes=0-9").inputStream.readBytes()).isEqualTo(data.copyOf(10))
        } finally {
            v6Server.stop()
        }
    }

    @Test
    fun `serves ranges`() {
        val url = server.register(source)
        val c = get(url, "bytes=1000-1999")
        assertThat(c.responseCode).isEqualTo(206)
        assertThat(c.getHeaderField("Content-Range")).isEqualTo("bytes 1000-1999/300000")
        assertThat(c.inputStream.readBytes()).isEqualTo(data.copyOfRange(1000, 2000))

        val open = get(url, "bytes=299000-")
        assertThat(open.inputStream.readBytes()).isEqualTo(data.copyOfRange(299000, 300000))

        val suffix = get(url, "bytes=-500")
        assertThat(suffix.getHeaderField("Content-Range")).isEqualTo("bytes 299500-299999/300000")

        assertThat(get(url, "bytes=400000-").responseCode).isEqualTo(416)
    }

    @Test
    fun `head and unknown tokens`() {
        val url = server.register(source)
        val head = get(url, method = "HEAD")
        assertThat(head.responseCode).isEqualTo(200)
        assertThat(head.getHeaderField("Content-Length")).isEqualTo("300000")
        assertThat(get(url.replace(Regex("/stream/[0-9a-f]+/"), "/stream/nope/")).responseCode).isEqualTo(404)
        server.unregister(url)
        assertThat(get(url).responseCode).isEqualTo(404)
    }

    @Test
    fun `parses range headers`() {
        assertThat(LocalStreamServer.parseRange("bytes=0-", 10)).isEqualTo(0L..9L)
        assertThat(LocalStreamServer.parseRange("bytes=5-100", 10)).isEqualTo(5L..9L)
        assertThat(LocalStreamServer.parseRange("bytes=-3", 10)).isEqualTo(7L..9L)
        assertThat(LocalStreamServer.parseRange("bytes=10-", 10)).isNull()
        assertThat(LocalStreamServer.parseRange("bytes=5-2", 10)).isNull()
        assertThat(LocalStreamServer.parseRange("items=1-2", 10)).isNull()
    }
}
