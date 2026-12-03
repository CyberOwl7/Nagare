package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.net.HttpException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class SpeedTestClientTest {
    private val server = MockWebServer()
    private lateinit var client: SpeedTestClient

    @Before fun setUp() {
        server.start()
        client = SpeedTestClient(OkHttpClient(), server.url("/"))
    }

    @After fun tearDown() = server.close()

    @Test
    fun `download spends the byte budget across connections, unencoded, and times it`() = runTest {
        repeat(4) { server.enqueue(MockResponse(body = "x".repeat(512 * 1024))) }
        val result = client.download(budgetBytes = 2L * 1024 * 1024, connections = 2)
        assertThat(result.bytes).isEqualTo(2L * 1024 * 1024)
        assertThat(result.bytesPerSec).isGreaterThan(0)
        assertThat(server.requestCount).isEqualTo(4)
        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/__down")
        assertThat(request.url.queryParameter("bytes")).isEqualTo((512 * 1024).toString())
        assertThat(request.headers["Accept-Encoding"]).isEqualTo("identity")
    }

    @Test
    fun `upload posts the byte budget in small requests`() = runTest {
        repeat(4) { server.enqueue(MockResponse(code = 200)) }
        val result = client.upload(budgetBytes = 1024L * 1024, connections = 2)
        assertThat(result.bytes).isEqualTo(1024L * 1024)
        assertThat(result.bytesPerSec).isGreaterThan(0)
        val sizes = (1..4).map { server.takeRequest().also { r -> assertThat(r.url.encodedPath).isEqualTo("/__up") }.bodySize }
        assertThat(sizes.sum()).isEqualTo(1024L * 1024)
    }

    @Test(expected = HttpException::class)
    fun `a refused test is an error, not a zero speed`() = runTest {
        repeat(4) { server.enqueue(MockResponse(code = 429)) }
        client.download(budgetBytes = 1024L * 1024, connections = 1)
    }
}
