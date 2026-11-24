package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.StreamSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentBuilder
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/**
 * Streams a real multi-file torrent from a seeder on localhost, end to end: magnet → metadata → file selection
 * → piece prioritization → HTTP range reads. Skipped where libtorrent's desktop native library can't load.
 */
class TorrentEngineIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()

    // Created only after the native library is known to load, so the test is skipped (not failed) without it.
    private var seeder: SessionManager? = null
    private var engine: TorrentEngine? = null

    @After fun tearDown() {
        engine?.stop()
        seeder?.takeIf { it.isRunning }?.stop()
    }

    @Test
    fun `streams the requested episode from a batch torrent`() = runBlocking {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable: ${nativeError?.cause ?: nativeError}", nativeError == null)

        val seedRoot = tmp.newFolder("seed")
        val batch = File(seedRoot, "Show").apply { mkdirs() }
        val rnd = Random(42)
        val ep1 = File(batch, "[G] Show - 01 [1080p].mkv").apply { writeBytes(rnd.nextBytes(1_200_000)) }
        val ep2 = File(batch, "[G] Show - 02 [1080p].mkv").apply { writeBytes(rnd.nextBytes(3_000_000)) }
        File(batch, "[G] Show - 02 [1080p].ass").writeText("[Script Info]")

        val result = TorrentBuilder().path(batch).pieceSize(64 * 1024).generate()
        val info = TorrentInfo.bdecode(result.entry().bencode())

        val seeder = SessionManager(false).also { this@TorrentEngineIntegrationTest.seeder = it }
        seeder.start(SessionParams(SettingsPack().listenInterfaces("127.0.0.1:0").apply { setEnableDht(false); setEnableLsd(false) }))
        seeder.download(info, seedRoot)
        val seedHandle = seeder.find(info.infoHash())!!
        val deadline = System.currentTimeMillis() + 20_000
        while (!seedHandle.status().isSeeding && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertThat(seedHandle.status().isSeeding).isTrue()
        val port = seeder.swig().listen_port()

        val e = TorrentEngine(tmp.newFolder("cache")).also { engine = it }
        e.extraPeers = listOf("127.0.0.1:$port")
        val stream = e.open(StreamSource.Torrent(info.infoHash().toHex()), episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(stream.file.name).isEqualTo(ep2.name)

        // Seek to the middle first, like a player reading the container index, then read everything.
        val tail = (URL(stream.url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=2000000-2000999")
            readTimeout = 30_000
        }
        assertThat(tail.responseCode).isEqualTo(206)
        assertThat(tail.inputStream.readBytes()).isEqualTo(ep2.readBytes().copyOfRange(2_000_000, 2_001_000))

        val full = (URL(stream.url).openConnection() as HttpURLConnection).apply { readTimeout = 30_000 }
        assertThat(full.inputStream.readBytes()).isEqualTo(ep2.readBytes())

        // Only the chosen file is wanted.
        val files = stream.handle.torrentFile().files()
        val priorities = (0 until files.numFiles()).associate { files.fileName(it) to stream.handle.filePriority(it) }
        assertThat(priorities[ep1.name]).isEqualTo(org.libtorrent4j.Priority.IGNORE)
        assertThat(priorities[ep2.name]).isEqualTo(org.libtorrent4j.Priority.DEFAULT)

        e.close(stream)
        assertThat(e.stats.value).isNull()
    }
}
