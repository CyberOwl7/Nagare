package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.IdMapping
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
}
