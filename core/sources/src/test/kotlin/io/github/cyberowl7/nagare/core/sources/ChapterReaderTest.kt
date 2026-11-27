package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Test

class ChapterReaderTest {
    private val server = MockWebServer()

    @After fun tearDown() = server.close()

    @Test
    fun `reads chapters with ranged requests`() = runTest {
        // EBML header, then a Segment that holds only the Chapters element (one chapter "Opening" at 90 s).
        val atom = el(0xB6, el(0x91, longBytes(90_000_000_000L)), el(0x80, el(0x85, "Opening".toByteArray())))
        val chapters = el(0x1043A770, el(0x45B9, atom))
        val file = el(0x1A45DFA3, el(0x4282, "matroska".toByteArray())) + el(0x18538067, chapters + ByteArray(300_000))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val (from, to) = request.headers["Range"]!!.removePrefix("bytes=").split('-').map { it.toInt() }
                val slice = file.copyOfRange(from, minOf(to + 1, file.size))
                return MockResponse.Builder().code(206).body(Buffer().write(slice)).build()
            }
        }
        server.start()
        val result = ChapterReader(OkHttpClient()).read(server.url("/video.mkv").toString())
        assertThat(result.map { it.title to it.startMs }).containsExactly("Opening" to 90_000L)
    }

    private fun longBytes(v: Long) = ByteArray(8) { i -> (v shr (56 - 8 * i)).toByte() }

    private fun el(id: Int, vararg children: ByteArray): ByteArray {
        val data = children.fold(ByteArray(0)) { acc, c -> acc + c }
        val idBytes = generateSequence(id) { it ushr 8 }.takeWhile { it != 0 }.map { it.toByte() }.toList().reversed().toByteArray()
        val size = ByteArray(8) { i -> if (i == 0) 0x01 else (data.size.toLong() shr (8 * (7 - i))).toByte() }
        return idBytes + size + data
    }
}
