package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.IdMapping
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class TmdbClientTest {
    private val server = MockWebServer()
    private lateinit var client: TmdbClient

    @Before fun setUp() {
        server.start()
        client = TmdbClient(OkHttpClient(), server.url("/3/"), "https://img/")
    }

    @After fun tearDown() = server.close()

    @Test
    fun `finds a backdrop by tvdb id with a v3 key, then serves it from cache`() = runTest {
        server.enqueue(MockResponse(body = """{"tv_results":[{"id":1,"backdrop_path":"/bd.jpg"}],"movie_results":[]}"""))
        val mapping = IdMapping(anilistId = 1, tvdbId = 424536)
        assertThat(client.backdrop(mapping, "abc123")).isEqualTo("https://img/w1280/bd.jpg")
        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/3/find/424536")
        assertThat(request.url.queryParameter("external_source")).isEqualTo("tvdb_id")
        assertThat(request.url.queryParameter("api_key")).isEqualTo("abc123")
        assertThat(client.backdrop(mapping, "abc123")).isEqualTo("https://img/w1280/bd.jpg")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `falls back to the imdb id and sends v4 tokens as bearer`() = runTest {
        server.enqueue(MockResponse(body = """{"tv_results":[],"movie_results":[]}"""))
        server.enqueue(MockResponse(body = """{"tv_results":[],"movie_results":[{"backdrop_path":"/m.jpg"}]}"""))
        val result = client.backdrop(IdMapping(anilistId = 1, tvdbId = 5, imdbId = "tt1"), "eyJtoken")
        assertThat(result).isEqualTo("https://img/w1280/m.jpg")
        server.takeRequest()
        val second = server.takeRequest()
        assertThat(second.url.queryParameter("external_source")).isEqualTo("imdb_id")
        assertThat(second.url.queryParameter("api_key")).isNull()
        assertThat(second.headers["Authorization"]).isEqualTo("Bearer eyJtoken")
        // Asked again: the tvdb miss is cached, and the imdb backdrop still comes back, without new requests.
        assertThat(client.backdrop(IdMapping(anilistId = 1, tvdbId = 5, imdbId = "tt1"), "eyJtoken")).isEqualTo("https://img/w1280/m.jpg")
        assertThat(server.requestCount).isEqualTo(2)
    }
}
