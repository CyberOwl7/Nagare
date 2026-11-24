package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class AnimeMappingClientTest {
    private val server = MockWebServer()
    private lateinit var client: AnimeMappingClient

    @Before fun setUp() {
        server.start()
        client = AnimeMappingClient(OkHttpClient(), server.url("/anizip/"), server.url("/kitsu/"))
    }

    @After fun tearDown() = server.close()

    @Test
    fun `parses ani zip mappings and episodes`() = runTest {
        server.enqueue(MockResponse(body = resource("anizip.json")))
        val meta = client.fetch(154587, malId = null)
        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/anizip/mappings")
        assertThat(request.url.queryParameter("anilist_id")).isEqualTo("154587")
        assertThat(meta.mapping.kitsuId).isEqualTo(46474)
        assertThat(meta.mapping.imdbId).isEqualTo("tt22248376")
        assertThat(meta.mapping.malId).isEqualTo(52991)
        assertThat(meta.episodes.map { it.number }).containsExactly(1, 2).inOrder()
        assertThat(meta.episodes[0].title).isEqualTo("The Start")
        assertThat(meta.episodes[0].seasonEpisode).isEqualTo(1)
        assertThat(meta.episodes[1].title).isEqualTo("Tsugi")
        assertThat(meta.episodes[1].runtimeMinutes).isEqualTo(24)
    }

    @Test
    fun `falls back to kitsu mappings when ani zip fails`() = runTest {
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(body = """{"data":[{"id":"9","relationships":{"item":{"data":{"type":"anime","id":"777"}}}}]}"""))
        val meta = client.fetch(1, malId = 55)
        server.takeRequest()
        val kitsu = server.takeRequest()
        assertThat(kitsu.url.queryParameter("filter[externalSite]")).isEqualTo("myanimelist/anime")
        assertThat(kitsu.url.queryParameter("filter[externalId]")).isEqualTo("55")
        assertThat(meta.mapping.kitsuId).isEqualTo(777)
        assertThat(meta.mapping.malId).isEqualTo(55)
        assertThat(meta.episodes).isEmpty()
    }
}
