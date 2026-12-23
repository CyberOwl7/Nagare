package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.net.HttpException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import kotlinx.serialization.json.jsonObject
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
        assertThat(meta.logoUrl).isEqualTo("https://artworks.thetvdb.com/banners/v4/series/1/clearlogo/b.png")
        assertThat(meta.fanartUrl).isEqualTo("https://artworks.thetvdb.com/banners/v4/series/1/backgrounds/a.jpg")
    }

    @Test
    fun `an icon filed as the logo isn't taken for one`() {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"images":[{"coverType":"Clearlogo","url":"https://artworks.thetvdb.com/banners/series/81797/icons/x.jpg"}]}""",
        ).jsonObject
        assertThat(client.parseAniZip(1, root).logoUrl).isNull()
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

    @Test
    fun `a failed kitsu lookup by mal id still tries the anilist id`() = runTest {
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(code = 503))
        server.enqueue(MockResponse(body = """{"data":[{"id":"9","relationships":{"item":{"data":{"type":"anime","id":"777"}}}}]}"""))
        val meta = client.fetch(1, malId = 55)
        server.takeRequest()
        server.takeRequest()
        assertThat(server.takeRequest().url.queryParameter("filter[externalSite]")).isEqualTo("anilist/anime")
        assertThat(meta.mapping.kitsuId).isEqualTo(777)
    }

    @Test
    fun `fails instead of answering with no ids when neither source can be reached`() = runTest {
        server.enqueue(MockResponse(code = 503))
        server.enqueue(MockResponse(code = 503))
        val error = runCatching { client.fetch(1, malId = 55) }.exceptionOrNull()
        assertThat(error).isInstanceOf(HttpException::class.java)
    }

    @Test
    fun `fails when ani zip doesn't know the show and kitsu can't be asked, but not when kitsu doesn't know it either`() = runTest {
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(body = """{"data":[]}"""))
        server.enqueue(MockResponse(code = 503))
        assertThat(runCatching { client.fetch(1, malId = 55) }.exceptionOrNull()).isInstanceOf(HttpException::class.java)

        server.enqueue(MockResponse(code = 404))
        repeat(2) { server.enqueue(MockResponse(body = """{"data":[]}""")) }
        val meta = client.fetch(1, malId = 55)
        assertThat(meta.mapping.kitsuId).isNull()
        assertThat(meta.complete).isTrue()
    }

    @Test
    fun `what ani zip knows is kept while kitsu can't be asked`() = runTest {
        server.enqueue(MockResponse(body = """{"episodes":{"1":{"title":{"en":"One"}}},"mappings":{"mal_id":55}}"""))
        repeat(2) { server.enqueue(MockResponse(code = 503)) }
        val meta = client.fetch(1, malId = 55)
        assertThat(meta.episodes.single().title).isEqualTo("One")
        assertThat(meta.complete).isFalse()
    }

    @Test
    fun `a kitsu answer while ani zip is down is kept but marked incomplete`() = runTest {
        server.enqueue(MockResponse(code = 503))
        server.enqueue(MockResponse(body = """{"data":[{"id":"9","relationships":{"item":{"data":{"type":"anime","id":"777"}}}}]}"""))
        val meta = client.fetch(1, malId = 55)
        assertThat(meta.mapping.kitsuId).isEqualTo(777)
        assertThat(meta.complete).isFalse()
    }
}
