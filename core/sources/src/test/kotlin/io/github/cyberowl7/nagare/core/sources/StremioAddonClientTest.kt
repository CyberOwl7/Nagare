package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.StreamQuery
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.StreamTag
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class StremioAddonClientTest {
    private val server = MockWebServer()
    private val client = StremioAddonClient(OkHttpClient())

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private fun base() = server.url("/cfg=abc").toString()

    @Test
    fun `fetches manifest with object and string resources`() = runTest {
        server.enqueue(MockResponse(body = resource("manifest.json")))
        val addon = client.fetchManifest(base() + "/manifest.json")
        assertThat(server.takeRequest().url.encodedPath).isEqualTo("/cfg=abc/manifest.json")
        assertThat(addon.id).isEqualTo("org.example.streams")
        assertThat(addon.name).isEqualTo("Example Streams")
        assertThat(addon.transportUrl).isEqualTo(base())
        assertThat(addon.streamTypes).containsExactly("movie", "series", "anime")
        assertThat(addon.streamIdPrefixes).containsExactly("tt", "kitsu")
    }

    @Test
    fun `parses torrent and url streams, skips unplayable ones`() = runTest {
        server.enqueue(MockResponse(body = resource("manifest.json")))
        server.enqueue(MockResponse(body = resource("streams.json")))
        val addon = client.fetchManifest(base())
        server.takeRequest()
        val streams = client.fetchStreams(addon, StreamQuery("series", "kitsu:46474:1"))
        assertThat(server.takeRequest().url.encodedPath).isEqualTo("/cfg=abc/stream/series/kitsu:46474:1.json")
        assertThat(streams).hasSize(2)

        val torrent = streams[0]
        val src = torrent.source as StreamSource.Torrent
        assertThat(src.infoHash).isEqualTo("abcdef0123456789abcdef0123456789abcdef01")
        assertThat(src.fileIdx).isEqualTo(3)
        assertThat(src.trackers).containsExactly("udp://tracker.example:1337/announce")
        assertThat(src.fileNameHint).isEqualTo("[Group] Show - 01 [1080p HEVC].mkv")
        assertThat(torrent.quality).isEqualTo(Quality.P1080)
        assertThat(torrent.seeders).isEqualTo(54)
        assertThat(torrent.tags).containsAtLeast(StreamTag.HEVC, StreamTag.BATCH)
        assertThat(torrent.bingeGroup).isEqualTo("example|abc")

        val direct = streams[1]
        assertThat(direct.source).isEqualTo(StreamSource.Http("https://cdn.example/file.mkv", mapOf("Referer" to "https://example.org")))
        assertThat(direct.tags).contains(StreamTag.CACHED)
        assertThat(direct.quality).isEqualTo(Quality.P720)
    }

    @Test
    // runBlocking: runTest's virtual clock would fire the aggregator's timeouts while real I/O is pending.
    fun `aggregator falls back to imdb id and reports failing addons`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.startsWith("/good/manifest.json") || path.startsWith("/bad/manifest.json") ->
                        MockResponse(body = resource("manifest.json"))
                    path == "/good/stream/series/kitsu:1:5.json" -> MockResponse(body = """{"streams":[]}""")
                    path == "/good/stream/series/tt9:1:5.json" -> MockResponse(body = resource("streams.json"))
                    else -> MockResponse(code = 500)
                }
            }
        }
        val good = client.fetchManifest(server.url("/good").toString())
        val bad = client.fetchManifest(server.url("/bad").toString()).copy(name = "Broken")
        val results = StreamAggregator(client).fetch(
            addons = listOf(good, bad),
            mapping = IdMapping(anilistId = 1, kitsuId = 1, imdbId = "tt9"),
            episode = Episode(number = 5, seasonNumber = 1, seasonEpisode = 5),
            episodeNumber = 5,
            isMovie = false,
        )
        assertThat(results.streams).hasSize(2)
        assertThat(results.failures.map { it.addonName }).containsExactly("Broken")
        assertThat(results.queriedAddons).isEqualTo(2)
    }

    @Test(expected = java.io.IOException::class)
    fun `rejects non manifest responses`() = runTest {
        server.enqueue(MockResponse(body = "<html>nope</html>"))
        client.fetchManifest(base())
    }

    @Test
    fun `skips torrents whose info hash isn't a hex v1 hash`() {
        val addon = Addon("https://addon.example", "a", "Addon", "1", null, null, listOf("series"), emptyList())
        fun parse(hash: String) = client.parseStream(addon, kotlinx.serialization.json.buildJsonObject {
            put("infoHash", kotlinx.serialization.json.JsonPrimitive(hash))
        })
        assertThat(parse("../..")).isNull()
        assertThat(parse("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567")).isNull() // base32
        assertThat((parse("AB".repeat(20))!!.source as StreamSource.Torrent).infoHash).isEqualTo("ab".repeat(20))
    }

    @Test
    fun `skips stream links that aren't http`() {
        val addon = Addon("https://addon.example", "a", "Addon", "1", null, null, listOf("series"), emptyList())
        fun parse(url: String) = client.parseStream(addon, kotlinx.serialization.json.buildJsonObject {
            put("url", kotlinx.serialization.json.JsonPrimitive(url))
        })
        assertThat(parse("file:///data/data/io.github.cyberowl7.nagare/shared_prefs/launch.xml")).isNull()
        assertThat(parse("content://media/external/video/1")).isNull()
        assertThat((parse("HTTPS://cdn.example/ep1.mkv")!!.source as StreamSource.Http).url).isEqualTo("HTTPS://cdn.example/ep1.mkv")
    }

    @Test
    fun `reads an answer that starts with a byte order mark`() = runTest {
        server.enqueue(MockResponse(body = "\uFEFF" + """{"id":"a","name":"Home addon","version":"1","resources":["stream"],"types":["series"]}"""))
        assertThat(client.fetchManifest(base()).name).isEqualTo("Home addon")
    }

    @Test(expected = java.io.IOException::class)
    fun `refuses an answer too large to hold in memory`() = runTest {
        server.enqueue(MockResponse.Builder().body(okio.Buffer().write(ByteArray((io.github.cyberowl7.nagare.core.net.MAX_BODY_BYTES + 1).toInt()))).build())
        client.fetchManifest(base())
    }
}
