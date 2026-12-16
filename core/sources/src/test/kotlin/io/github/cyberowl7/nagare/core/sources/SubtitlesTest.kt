package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.IdMapping
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class SubtitlesTest {
    private val server = MockWebServer()
    private val client = StremioAddonClient(OkHttpClient())

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            // A subtitles addon that knows IMDb ids only; a stream addon with no subtitles resource at all.
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.startsWith("/subs/subtitles/series/tt1:1:2") -> MockResponse(
                        body = """{"subtitles":[{"id":"1","url":"https://s.example/1","lang":"eng"},
                            {"id":"2","url":"https://s.example/2.vtt","lang":"jpn"},{"id":"3","lang":"fre"}]}""",
                    )
                    path.startsWith("/subs/subtitles/") -> MockResponse(body = """{"subtitles":[]}""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.close()

    private fun addon(path: String, name: String) =
        Addon(server.url(path).toString().trimEnd('/'), name, name, "1", null, null, emptyList(), emptyList())

    @Test
    fun `every addon is asked, ids in turn, and a 404 is just none`() = runBlocking<Unit> {
        val found = StreamAggregator(client).subtitles(
            listOf(addon("/subs", "Subs"), addon("/streams", "Streams")),
            IdMapping(anilistId = 1, kitsuId = 9, imdbId = "tt1"),
            episode = io.github.cyberowl7.nagare.core.model.Episode(number = 2, seasonNumber = 1, seasonEpisode = 2),
            episodeNumber = 2,
            isMovie = false,
        )
        assertThat(found).containsExactly(
            SubtitleLink("https://s.example/1", "eng", "Subs"),
            SubtitleLink("https://s.example/2.vtt", "jpn", "Subs"),
        )
    }

    @Test
    fun `a manifest with only subtitles says so`() {
        val manifest = Json.parseToJsonElement("""{"id":"os","name":"OpenSubtitles","types":["movie","series"],"resources":["subtitles"]}""").jsonObject
        val addon = client.parseManifest("https://os.example", manifest)
        assertThat(addon.providesSubtitles).isTrue()
        assertThat(addon.providesStreams).isFalse()
    }

    @Test
    fun `a stream's own subtitles are read`() {
        val obj = Json.parseToJsonElement(
            """{"url":"https://v.example/e.mkv","name":"X","subtitles":[{"id":"a","url":"https://s.example/a.srt","lang":"eng"}]}""",
        ).jsonObject
        val stream = client.parseStream(addon("/streams", "Streams"), obj)
        assertThat(stream?.subtitles).containsExactly(SubtitleLink("https://s.example/a.srt", "eng", "Streams"))
    }
}
