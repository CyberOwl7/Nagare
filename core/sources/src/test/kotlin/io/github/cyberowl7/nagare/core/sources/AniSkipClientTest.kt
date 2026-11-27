package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.model.SkipType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class AniSkipClientTest {
    private val server = MockWebServer()
    private lateinit var client: AniSkipClient

    @Before fun setUp() {
        server.start()
        client = AniSkipClient(OkHttpClient(), server.url("/v2/"))
    }

    @After fun tearDown() = server.close()

    @Test
    fun `reads opening and ending times, then answers from cache`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"found":true,"results":[
                    {"interval":{"startTime":1300.5,"endTime":1390.0},"skipType":"ed","skipId":"b","episodeLength":1420.0},
                    {"interval":{"startTime":85.2,"endTime":175.2},"skipType":"op","skipId":"a","episodeLength":1420.0}
                ],"message":"Successfully found skip times","statusCode":200}""",
            ),
        )
        val segments = client.skipTimes(malId = 21, episode = 3, durationMs = 1_420_000)
        assertThat(segments).containsExactly(
            SkipSegment(SkipType.OPENING, 85_200, 175_200),
            SkipSegment(SkipType.ENDING, 1_300_500, 1_390_000),
        ).inOrder()
        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/v2/skip-times/21/3")
        assertThat(request.url.queryParameterValues("types")).containsAtLeast("op", "ed")
        assertThat(request.url.queryParameter("episodeLength")).isEqualTo("1420")
        assertThat(client.skipTimes(21, 3, 1_420_000)).isEqualTo(segments)
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `no times known`() = runTest {
        server.enqueue(MockResponse(code = 404, body = """{"found":false,"results":[],"statusCode":404}"""))
        assertThat(client.skipTimes(21, 4, 0)).isEmpty()
    }
}
