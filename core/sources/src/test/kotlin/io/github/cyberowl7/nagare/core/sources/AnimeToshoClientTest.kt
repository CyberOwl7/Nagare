package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class AnimeToshoClientTest {
    private val server = MockWebServer()
    private lateinit var client: AnimeToshoClient

    /** Shaped as feed.animetosho.net answered on 2026-12-26. */
    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val storage = "http://${server.hostName}:${server.port}/attachments"
                fun sub(lang: String, name: String?, url: String, format: String = "ASS") =
                    """{"id":1,"info":{"default":true,"forced":false,"format":"$format","language_code":"$lang",${name?.let { "\"name\":\"$it\"," }.orEmpty()}"tracknum":3},"size":null,"type":"subtitle","url":"$url"}"""
                return when {
                    request.url.queryParameter("eid") == "42" -> json(
                        """[{"id":7,"title":"[Fans] Show - 02","info_hash":"ABCDEF","num_files":1,"is_seadex":true},
                            {"id":8,"title":"[Batch] Show 01-12","info_hash":null,"num_files":12,"is_seadex":false},{"title":"no id"}]""",
                    )
                    request.url.queryParameter("id") == "7" -> json(
                        """{"files":[{"filename":"[Fans] Show - 02.mkv","attachments":[${sub("enm", "Honorifics", "$storage/a.xz")},
                            ${sub("eng", null, "https://elsewhere.test/a.xz")},${sub("eng", "PGS", "$storage/b.xz", "PGS")},{"type":"font","url":"$storage/f.xz"}]}]}""",
                    )
                    request.url.queryParameter("id") == "8" -> json(
                        """{"files":[{"filename":"Show - 01.mkv","attachments":[${sub("eng", "one", "$storage/1.xz")}]},
                            {"filename":"Show - 02.mkv","attachments":[${sub("eng", "two", "$storage/2.xz")}]},{"filename":"Show - 03.mkv"}]}""",
                    )
                    request.url.queryParameter("id") == "9" -> json(
                        """{"files":[{"filename":"[New] Show - 02.mkv"}],"attachments":[${sub("und", null, "$storage/n.xz")}]}""",
                    )
                    request.url.queryParameter("aid") == "5" -> {
                        val page = request.url.queryParameter("page")?.toInt() ?: 1
                        val ids = if (page == 1) 1..75 else 75..80
                        json(ids.joinToString(",", "[", "]") { """{"id":$it,"title":"Show","num_files":12,"anidb_eid":null}""" })
                    }
                    request.url.encodedPath == "/attachments/a.xz" -> MockResponse.Builder().body(Buffer().write(xz("[Events]\nHello".encodeToByteArray()))).build()
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        client = AnimeToshoClient(OkHttpClient(), server.url("/json"), server.hostName)
    }

    @After fun tearDown() = server.close()

    private fun json(body: String) = MockResponse(body = body)

    private fun xz(bytes: ByteArray) = ByteArrayOutputStream().also { out -> XZOutputStream(out, LZMA2Options(1)).use { it.write(bytes) } }.toByteArray()

    @Test fun `lists an episode's releases and their text subtitles, from its own storage only`() = runBlocking<Unit> {
        val releases = client.releases(42)
        assertThat(releases.map { it.id }).containsExactly(7, 8).inOrder()
        assertThat(releases[0].infoHash).isEqualTo("abcdef")
        assertThat(releases[0].recommended).isTrue()
        val track = client.tracks(releases[0], setOf(2)).single()
        assertThat(track.language).isEqualTo("enm")
        assertThat(track.label).isEqualTo("Honorifics")
        assertThat(AnimeToshoClient.unpack(client.download(track.url))).isEqualTo("[Events]\nHello")
    }

    @Test fun `of a batch, only the episode's file`() = runBlocking<Unit> {
        assertThat(client.tracks(client.releases(42)[1], setOf(2)).map { it.label }).containsExactly("two")
    }

    @Test fun `a batch's file is only sure to be the episode when nothing else could be`() = runBlocking<Unit> {
        val batch = client.releases(42)[1]
        assertThat(client.tracks(batch, setOf(2)).single().sure).isTrue()
        assertThat(client.tracks(batch, setOf(2, 1)).map { it.sure }).containsExactly(false, false)
    }

    @Test fun `reads tracks listed beside the file`() = runBlocking<Unit> {
        val track = client.tracks(SubtitleRelease(9, "[New] Show - 02", null, 1, false), setOf(2)).single()
        assertThat(track.fileName).isEqualTo("[New] Show - 02.mkv")
        assertThat(track.sure).isTrue()
    }

    @Test fun `a show's releases come page by page`() = runBlocking<Unit> {
        assertThat(client.showReleases(5).map { it.id }).isEqualTo((1..80).toList())
    }

    @Test fun `a file with too many signs keeps its dialogue`() {
        val spoken = "Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hello"
        val sign = "Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\\pos(1,2)}Shop"
        val file = xz(("[Events]\n" + "$sign\n".repeat(500) + spoken).encodeToByteArray())
        assertThat(AnimeToshoClient.unpack(file, maxBytes = 2_000)).isEqualTo("[Events]\n$spoken\n")
        assertThrows(IOException::class.java) { AnimeToshoClient.unpack(xz("$spoken\n".repeat(500).encodeToByteArray()), maxBytes = 2_000) }
    }
}
