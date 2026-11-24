package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class LocalStreamServerTest {
    private val server = LocalStreamServer()
    private val data = ByteArray(300_000) { (it % 251).toByte() }

    private val source = object : RangeSource {
        override val length = data.size.toLong()
        override val mimeType = "video/x-matroska"
        override val fileName = "Show - 01.mkv"
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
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
