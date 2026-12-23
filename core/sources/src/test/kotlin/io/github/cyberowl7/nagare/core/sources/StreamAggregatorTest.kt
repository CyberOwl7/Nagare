package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.IdMapping
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class StreamAggregatorTest {
    private val server = MockWebServer()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            // Like an addon that only knows IMDb ids and errors on the others.
            override fun dispatch(request: RecordedRequest): MockResponse =
                if ("kitsu" in request.url.encodedPath) MockResponse(code = 500) else MockResponse(body = resource("streams.json"))
        }
        server.start()
    }

    @After fun tearDown() = server.close()

    @Test
    fun `an id the addon fails on still lets it be asked with the others`() = runBlocking {
        val addon = Addon(server.url("/").toString().trimEnd('/'), "a", "Addon", "1", null, null, listOf("movie"), emptyList())
        val results = StreamAggregator(StremioAddonClient(OkHttpClient()))
            .fetch(listOf(addon), IdMapping(anilistId = 1, kitsuId = 9, imdbId = "tt1"), episode = null, episodeNumber = 1, isMovie = true)
        assertThat(results.failures).isEmpty()
        assertThat(results.streams).isNotEmpty()
    }

    @Test
    fun `slower addons aren't waited for once the stream to play is listed`() = runBlocking {
        fun addon(name: String) = Addon(server.url("/$name").toString(), name, name, "1", null, null, listOf("movie"), listOf("tt"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if ("slow" in request.url.encodedPath) Thread.sleep(3_000)
                return MockResponse(body = resource("streams.json"))
            }
        }
        val aggregator = StreamAggregator(StremioAddonClient(OkHttpClient()))
        suspend fun ask(enough: Boolean) = aggregator.fetch(
            listOf(addon("fast"), addon("slow")), IdMapping(anilistId = 1, imdbId = "tt1"), null, 1, isMovie = true, settleMs = 1_500, enough = { enough },
        )
        val quick = measureTimeMillis { assertThat(ask(enough = true).complete).isFalse() }
        assertThat(quick).isLessThan(1_400)
        val settled = measureTimeMillis { assertThat(ask(enough = false).complete).isFalse() }
        assertThat(settled).isAtLeast(1_500)
    }
}
