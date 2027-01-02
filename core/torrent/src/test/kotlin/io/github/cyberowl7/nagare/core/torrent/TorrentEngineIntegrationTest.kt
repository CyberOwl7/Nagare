package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.libtorrent4j.Priority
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

    /** [hash] is the v1 info-hash, the one addons put in magnets, also for hybrid v1/v2 torrents. */
    private class Seeded(val info: TorrentInfo, val hash: String, val port: Int, val ep1: File, val ep2: File, val torrentFile: ByteArray)

    /**
     * Seeds a two-episode batch from localhost; skips the test where libtorrent's native library can't load.
     * libtorrent makes hybrid v1/v2 torrents by default, as qBittorrent can; [v1Only] makes a plain v1 one.
     */
    private fun seedBatch(v1Only: Boolean = false, ep2Bytes: Int = 3_000_000): Seeded {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable: ${nativeError?.cause ?: nativeError}", nativeError == null)

        val seedRoot = tmp.newFolder("seed")
        val batch = File(seedRoot, "Show").apply { mkdirs() }
        val rnd = Random(42)
        val ep1 = File(batch, "[G] Show - 01 [1080p].mkv").apply { writeBytes(rnd.nextBytes(1_200_000)) }
        val ep2 = File(batch, "[G] Show - 02 [1080p].mkv").apply { writeBytes(rnd.nextBytes(ep2Bytes)) }
        File(batch, "[G] Show - 02 [1080p].ass").writeText("[Script Info]")

        val builder = TorrentBuilder().path(batch).pieceSize(64 * 1024)
        if (v1Only) builder.flags(TorrentBuilder.V1_ONLY)
        val torrentFile = builder.generate().entry().bencode()
        val info = TorrentInfo.bdecode(torrentFile)
        val hashes = info.infoHashes()
        assertThat(hashes.hasV2()).isEqualTo(!v1Only)
        val v1 = hashes.v1.toHex()

        val seeder = SessionManager(false).also { this.seeder = it }
        seeder.start(SessionParams(SettingsPack().listenInterfaces("127.0.0.1:0").apply { setEnableDht(false); setEnableLsd(false) }))
        seeder.download(info, seedRoot)
        val seedHandle = seeder.find(info.infoHash())!!
        val deadline = System.currentTimeMillis() + 20_000
        while (!seedHandle.status().isSeeding && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertThat(seedHandle.status().isSeeding).isTrue()
        return Seeded(info, v1, seeder.swig().listen_port(), ep1, ep2, torrentFile)
    }

    private fun engine(seeded: Seeded? = null, cache: File = tmp.newFolder("cache"), metadata: File? = null): TorrentEngine =
        TorrentEngine(cache, metadataDir = metadata).also { e ->
            engine = e
            seeded?.let { e.extraPeers = listOf("127.0.0.1:${it.port}") }
        }

    /** Whether [hash] has a torrent in [e]'s session. */
    private fun inSession(e: TorrentEngine, hash: String): Boolean =
        TorrentEngine::class.java.getDeclaredMethod("findHandle", String::class.java).apply { isAccessible = true }.invoke(e, hash) != null

    private fun readAll(url: String): ByteArray =
        (URL(url).openConnection() as HttpURLConnection).apply { readTimeout = 30_000 }.inputStream.readBytes()

    /**
     * Sizes and the first difference only: Truth prints a mismatch of megabytes as hex, which ran Gradle's test
     * worker out of memory and hid which test failed.
     */
    private fun assertSameBytes(actual: ByteArray, expected: ByteArray) {
        if (actual.contentEquals(expected)) return
        val at = (0 until minOf(actual.size, expected.size)).firstOrNull { actual[it] != expected[it] } ?: minOf(actual.size, expected.size)
        fun around(b: ByteArray) = b.copyOfRange(at.coerceAtMost(b.size), (at + 16).coerceAtMost(b.size)).joinToString(" ") { "%02x".format(it) }
        throw AssertionError("got ${actual.size} bytes, expected ${expected.size}; first difference at byte $at: got [${around(actual)}], expected [${around(expected)}]")
    }

    @Test
    fun `streams the requested episode from a hybrid v1+v2 batch opened from its v1 magnet`() = streamsEpisode(seedBatch())

    @Test
    fun `streams the requested episode from a v1 batch`() = streamsEpisode(seedBatch(v1Only = true))

    @Test
    fun `streams with the threaded disk engine, which maps no file into memory`() {
        // Nagare died of SIGSEGV with libtorrent's memory-mapped files on a phone. Linux lists a process's mappings;
        // the engine's files are mapped only while open, so look all along.
        val cache = tmp.newFolder("cache")
        val maps = File("/proc/self/maps")
        val mapped = java.util.concurrent.atomic.AtomicReference<String?>()
        val watching = java.util.concurrent.atomic.AtomicBoolean(maps.isFile)
        val watcher = Thread {
            while (watching.get() && mapped.get() == null) {
                maps.readLines().firstOrNull { cache.canonicalPath in it }?.let(mapped::set)
                Thread.sleep(2)
            }
        }.apply { start() }
        try {
            streamsEpisode(seedBatch(), TorrentSettings(threadedDiskIo = true), cache)
        } finally {
            watching.set(false)
            watcher.join()
        }
        assertThat(mapped.get()).isNull()
    }

    private fun streamsEpisode(
        seeded: Seeded,
        settings: TorrentSettings = TorrentSettings(),
        cache: File = tmp.newFolder("cache"),
    ) = runBlocking {
        val ep1 = seeded.ep1
        val ep2 = seeded.ep2
        val e = engine(seeded, cache)
        e.start(settings)
        val stream = e.open(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(stream.file.name).isEqualTo(ep2.name)

        // Seek to the middle first, like a player reading the container index, then read everything.
        val tail = (URL(stream.url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=2000000-2000999")
            readTimeout = 30_000
        }
        assertThat(tail.responseCode).isEqualTo(206)
        assertSameBytes(tail.inputStream.readBytes(), ep2.readBytes().copyOfRange(2_000_000, 2_001_000))

        val full = (URL(stream.url).openConnection() as HttpURLConnection).apply { readTimeout = 30_000 }
        assertSameBytes(full.inputStream.readBytes(), ep2.readBytes())

        // Only the chosen file is wanted.
        val files = stream.handle.torrentFile().files()
        val priorities = (0 until files.numFiles()).associate { files.fileName(it) to stream.handle.filePriority(it) }
        assertThat(priorities[ep1.name]).isEqualTo(org.libtorrent4j.Priority.IGNORE)
        assertThat(priorities[ep2.name]).isEqualTo(org.libtorrent4j.Priority.DEFAULT)

        e.close(stream)
        assertThat(e.stats.value).isNull()
    }

    @Test
    fun `reopening a torrent right after closing it reuses it`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        val first = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertSameBytes(readAll(first.url), seeded.ep2.readBytes())

        // Like Retry or the next episode of the same batch: close, then open the same torrent at once.
        e.close(first)
        val second = e.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(second.file.name).isEqualTo(seeded.ep1.name)
        // Outlive the grace period: the old stream's removal must not take the new one's files with it.
        Thread.sleep(4_000)
        assertThat(second.handle.isValid).isTrue()
        assertSameBytes(readAll(second.url), seeded.ep1.readBytes())
        assertThat(File(cache, source.infoHash).exists()).isTrue()
        e.close(second)
    }

    @Test
    fun `an episode whose pieces were half fetched for another one plays`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        // Slow until the other episode is skipped, or it's all there by then.
        val seeding = seeder!!.find(seeded.info.infoHash())!!
        seeding.setUploadLimit(20_000)
        val first = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        seeding.setUploadLimit(0)
        assertSameBytes(readAll(first.url), seeded.ep2.readBytes())
        // A piece of the episode that's skipped goes to libtorrent's part file. Cut short, it's as half-fetched ones are.
        first.handle.piecePriority(3, org.libtorrent4j.Priority.TOP_PRIORITY)
        withTimeout(20_000) { while (!first.handle.havePiece(3)) kotlinx.coroutines.delay(50) }
        val parts = File(cache, source.infoHash).listFiles()!!.single { it.name.endsWith(".parts") }
        java.io.RandomAccessFile(parts, "rw").use { it.setLength(it.length() - 1) }

        e.close(first)
        val second = e.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)
        val expected = seeded.ep1.readBytes().also { it[4 * 64 * 1024 - 1] = 0 } // what was cut
        assertSameBytes(readAll(second.url), expected)
        e.close(second)
    }

    @Test
    fun `closing an old stream again leaves the reopened torrent alone`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        val first = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        e.close(first)
        val second = e.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)
        // A late second close of the old stream (the player and a cancelled open both closing it).
        e.close(first)
        Thread.sleep(4_000) // past the grace period
        assertThat(second.handle.isValid).isTrue()
        assertSameBytes(readAll(second.url), seeded.ep1.readBytes())
        e.close(second)
    }

    @Test
    fun `a closed torrent leaves the session and its files are deleted`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val stream = e.open(StreamSource.Torrent(seeded.hash), 2, "Show", metadataTimeoutMs = 30_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
        val deadline = System.currentTimeMillis() + 20_000
        while ((stream.handle.isValid || File(cache, stream.infoHash).exists()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        assertThat(stream.handle.isValid).isFalse()
        assertThat(File(cache, stream.infoHash).exists()).isFalse()
    }

    @Test
    fun `says when the session has torrents, once for all of them`() = runBlocking {
        val seeded = seedBatch()
        val present = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val e = TorrentEngine(tmp.newFolder("cache"), onTorrentsPresent = present::add).also { engine = it }
        e.extraPeers = listOf("127.0.0.1:${seeded.port}")
        e.start()
        assertThat(present).isEmpty()
        val stream = e.open(StreamSource.Torrent(seeded.hash), 2, "Show", metadataTimeoutMs = 30_000)
        e.preload(StreamSource.Torrent("0123456789abcdef0123456789abcdef01234567"), 1, "Nobody")
        e.close(stream)
        // Closed and opened again within the grace period: it never left.
        e.close(e.open(StreamSource.Torrent(seeded.hash), 2, "Show", metadataTimeoutMs = 30_000))
        assertThat(present).containsExactly(true)
        e.cancelPreload(StreamSource.Torrent("0123456789abcdef0123456789abcdef01234567"))
        withTimeout(20_000) { while (present.size < 2) delay(50) }
        assertThat(present).containsExactly(true, false).inOrder()
    }

    @Test
    fun `a stream goes on when the network's addresses changed`() = runBlocking {
        val seeded = seedBatch()
        val e = engine(seeded)
        e.networkChanged() // no session yet
        val stream = e.open(StreamSource.Torrent(seeded.hash), 2, "Show", metadataTimeoutMs = 30_000)
        e.networkChanged()
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
    }

    @Test
    fun `metadata timeout says no peers, cancellation stays a cancellation`() = runBlocking {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable", nativeError == null)
        val e = engine()
        val nobody = StreamSource.Torrent("0123456789abcdef0123456789abcdef01234567")

        val timeout = runCatching { e.open(nobody, 1, "Nobody", metadataTimeoutMs = 1_000) }.exceptionOrNull()
        assertThat(timeout).isInstanceOf(java.io.IOException::class.java)
        assertThat(timeout!!.message).contains("no reachable peers")
        assertThat(e.stats.value?.error).isEqualTo("Couldn't find peers for this torrent")

        val job = launch(Dispatchers.IO) { e.open(nobody, 1, "Nobody", metadataTimeoutMs = 30_000) }
        Thread.sleep(500)
        job.cancel()
        job.join()
        assertThat(job.isCancelled).isTrue()
        // Not turned into a "no peers" error.
        assertThat(e.stats.value).isNull()
    }

    @Test
    fun `a stream that takes over a failing download keeps waiting for its own metadata`() = runBlocking {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable", nativeError == null)
        val e = engine()
        val nobody = StreamSource.Torrent("0123456789abcdef0123456789abcdef01234568")
        val download = async(Dispatchers.IO) { runCatching { e.download(nobody, 1, "Nobody", metadataTimeoutMs = 1_000) } }
        delay(500)
        // The download gives up while this waits; its clean-up mustn't call off this stream's wait.
        val opened = runCatching { e.open(nobody, 1, "Nobody", metadataTimeoutMs = 3_000) }.exceptionOrNull()
        assertThat(opened).isInstanceOf(java.io.IOException::class.java)
        assertThat(opened!!.message).contains("no reachable peers")
        assertThat(download.await().isFailure).isTrue()
    }

    @Test
    fun `an add given up on before it lands in the session leaves it once it does`() = runBlocking {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable", nativeError == null)
        val e = engine()
        val nobody = StreamSource.Torrent("0123456789abcdef0123456789abcdef01234569")
        runCatching { e.open(nobody, 1, "Nobody", metadataTimeoutMs = 200) } // starts the session
        // Called off at once, many times: some of these land between asking libtorrent to add it and the add.
        repeat(40) { i ->
            val job = launch(Dispatchers.IO) { e.open(nobody, 1, "Nobody", metadataTimeoutMs = 30_000) }
            Thread.sleep(i % 4L)
            job.cancelAndJoin()
        }
        val deadline = System.currentTimeMillis() + 20_000
        while (inSession(e, nobody.infoHash) && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertThat(inSession(e, nobody.infoHash)).isFalse()
    }

    @Test
    fun `a background download of a torrent being streamed returns at once`() = runBlocking {
        val seeded = seedBatch()
        val e = engine(seeded)
        val source = StreamSource.Torrent(seeded.hash)
        val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(e.downloadBusy(source)).isTrue()
        assertThat(e.download(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)).isFalse()
        e.close(stream)
        assertThat(e.downloadBusy(source)).isFalse()
    }

    @Test
    fun `a downloaded episode can be deleted, but not while it streams`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        assertThat(e.download(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        assertThat(e.cachedBytes(source.infoHash)).isAtLeast(seeded.ep1.length())

        val stream = e.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(e.deleteCached(source.infoHash)).isFalse()
        assertThat(File(cache, source.infoHash).exists()).isTrue()
        e.close(stream)

        // Once the closed stream has left the session (kept files: it was downloaded whole), it goes.
        val deadline = System.currentTimeMillis() + 20_000
        while (!e.deleteCached(source.infoHash) && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertThat(File(cache, source.infoHash).exists()).isFalse()
        assertThat(cache.list().orEmpty().filter { it.endsWith(".deleting") }).isEmpty()
        assertThat(e.cachedBytes(source.infoHash)).isEqualTo(0)
    }

    /** Waits until [hash]'s torrent has left [e]'s session. */
    private fun awaitGone(e: TorrentEngine, hash: String) {
        val deadline = System.currentTimeMillis() + 20_000
        while (inSession(e, hash) && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertThat(inSession(e, hash)).isFalse()
    }

    @Test
    fun `a downloaded episode plays from disk alone, with the torrent paused`() = runBlocking {
        // Big, so that not all of the other episode is in before it's told apart; what is lands in the part file.
        val seeded = seedBatch(ep2Bytes = 40_000_000)
        val cache = tmp.newFolder("cache")
        val metadata = tmp.newFolder("metadata")
        val source = StreamSource.Torrent(seeded.hash)
        val first = engine(seeded, cache, metadata)
        assertThat(first.isOnDisk(source, 1)).isFalse()
        assertThat(first.download(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        first.stop()
        seeder?.stop()

        val second = engine(cache = cache, metadata = metadata)
        assertThat(second.isOnDisk(source, 1)).isTrue()
        assertThat(second.isOnDisk(source, 2)).isFalse()
        val stream = second.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 2_000, diskOnly = true)
        assertThat(stream.handle.status(org.libtorrent4j.TorrentHandle.QUERY_PIECES).flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).non_zero()).isTrue()
        assertSameBytes(readAll(stream.url), seeded.ep1.readBytes())
        second.close(stream)
        awaitGone(second, source.infoHash)

        // Not all there: said at once, instead of a stream that never starts.
        val failure = runCatching { second.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 2_000, diskOnly = true) }.exceptionOrNull()
        assertThat(failure).hasMessageThat().contains("isn't complete")
        assertThat(second.isOnDisk(source, 1)).isTrue()
    }

    @Test
    fun `one episode of a batch is deleted and the other stays whole`() = deletesOneEpisode(seedBatch(v1Only = true))

    @Test
    fun `one episode of a hybrid batch is deleted and the other stays whole`() = deletesOneEpisode(seedBatch())

    private fun deletesOneEpisode(seeded: Seeded) = runBlocking {
        val cache = tmp.newFolder("cache")
        val metadata = tmp.newFolder("metadata")
        val source = StreamSource.Torrent(seeded.hash)
        val e = engine(seeded, cache, metadata)
        for (ep in 1..2) assertThat(e.download(source, episode = ep, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        assertThat(e.isOnDisk(source, 1) && e.isOnDisk(source, 2)).isTrue()

        assertThat(e.deleteEpisode(source, 1)).isTrue()
        assertThat(e.isOnDisk(source, 1)).isFalse()
        assertThat(e.isOnDisk(source, 2)).isTrue()
        val kept = File(cache, "${source.infoHash}/Show/${seeded.ep1.name}").readBytes()
        assertThat(kept.take(1_000_000).all { it == 0.toByte() }).isTrue()

        // The other plays from disk alone, shared piece included, and the deleted one can be had again.
        val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 2_000, diskOnly = true)
        assertThat(e.deleteEpisode(source, 2)).isFalse()
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
        awaitGone(e, source.infoHash)
        assertThat(e.download(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        assertSameBytes(File(cache, "${source.infoHash}/Show/${seeded.ep1.name}").readBytes(), seeded.ep1.readBytes())
    }

    @Test
    fun `a download writes down its pieces while it runs`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 8_000_000)
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        e.savePiecesEveryMs = 0
        e.setNetworkLimits(1_000, null) // 8 seconds of downloading
        val source = StreamSource.Torrent(seeded.hash)
        val pieces = File(cache, "${source.infoHash}/${TorrentEngine.HAVE_FILE}")
        val download = launch(Dispatchers.IO) { e.download(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000) }
        withTimeout(20_000) { while (!pieces.isFile) delay(20) }
        // What a killed app leaves behind: the list is there although the torrent never left the session.
        assertThat(download.isActive).isTrue()
        assertThat(inSession(e, source.infoHash)).isTrue()
        download.cancelAndJoin()
    }

    @Test
    fun `a download asked for outlives the cache limit`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        val dir = File(cache, source.infoHash)
        assertThat(e.download(source, episode = 1, displayName = "Show", metadataTimeoutMs = 30_000, asked = true)).isTrue()
        // An automatic one of the same batch doesn't make it less so.
        assertThat(e.download(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        e.applySettings(TorrentSettings(cacheLimitBytes = 1))
        e.trimCache()
        assertThat(dir.isDirectory).isTrue()
    }

    @Test
    fun `until its start-up pieces are in, nothing else of the episode is asked for, and a jump moves the hold`() = runBlocking {
        // With 80+ peers each on another piece, the first one took 26 s at 2 MB/s (owner's debug log).
        val seeded = seedBatch(ep2Bytes = 8_000_000)
        val metadata = tmp.newFolder("metadata")
        val source = StreamSource.Torrent(seeded.hash)
        val first = engine(seeded, metadata = metadata)
        first.close(first.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000))
        val saved = File(metadata, "${source.infoHash}.torrent")
        val deadline = System.currentTimeMillis() + 10_000
        while (!saved.isFile && System.currentTimeMillis() < deadline) Thread.sleep(50)
        first.stop()

        // No peers this time: nothing arrives, so the hold lasts.
        val second = engine(cache = tmp.newFolder("cache2"), metadata = metadata)
        val stream = second.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 2_000)
        val r = stream.reader
        val between = r.firstPiece + (5_500_000 / (64 * 1024)) // past the first 4 MB, before the last pieces
        assertThat(stream.handle.piecePriority(between)).isEqualTo(org.libtorrent4j.Priority.IGNORE)
        assertThat(stream.handle.piecePriority(r.firstPiece)).isEqualTo(org.libtorrent4j.Priority.TOP_PRIORITY)

        // The player reads the start, then jumps to where it left off last time: the swarm goes there, and still not
        // to the rest (opening the whole file there made a seek's target take 12 s, owner's debug log).
        fun get(from: Long) = kotlin.concurrent.thread {
            runCatching { (URL(stream.url).openConnection() as HttpURLConnection).apply { setRequestProperty("Range", "bytes=$from-"); readTimeout = 30_000 }.inputStream.read() }
        }
        val start = get(0)
        Thread.sleep(300)
        val resume = get(7_000_000)
        val target = r.pieceAt(7_000_000)
        val until = System.currentTimeMillis() + 5_000
        while (stream.handle.piecePriority(target) != org.libtorrent4j.Priority.TOP_PRIORITY && System.currentTimeMillis() < until) Thread.sleep(50)
        assertThat(stream.handle.piecePriority(target)).isEqualTo(org.libtorrent4j.Priority.TOP_PRIORITY)
        assertThat(stream.handle.piecePriority(between)).isEqualTo(org.libtorrent4j.Priority.IGNORE)
        second.close(stream)
        start.join(5_000)
        resume.join(5_000)
    }

    @Test
    fun `a resumed episode fetches its resume point right after the first reads`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        seeder!!.find(seeded.info.infoHash())!!.setUploadLimit(1_000_000)
        val e = engine(seeded)
        val stream = e.open(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show", metadataTimeoutMs = 30_000, resumeAt = 0.8)
        val resume = stream.reader.pieceAt((stream.file.size * 0.8).toLong())
        val between = stream.reader.pieceAt(5_000_000) // past the start, before the resume point
        assertThat(stream.hold.isHeld(stream.reader.firstPiece)).isTrue()
        assertThat(stream.handle.piecePriority(resume)).isEqualTo(Priority.IGNORE)
        withTimeout(20_000) { while (!stream.hold.isHeld(resume)) delay(5) }
        assertThat(stream.handle.havePiece(stream.reader.firstPiece)).isTrue()
        assertThat(stream.handle.havePiece(stream.reader.lastPieceOfFile)).isTrue()
        assertThat(stream.handle.piecePriority(resume)).isNotEqualTo(Priority.IGNORE)
        assertThat(stream.handle.piecePriority(between)).isEqualTo(Priority.IGNORE)
        e.close(stream)
    }

    @Test
    fun `saved metadata opens a torrent without waiting for peers`() = runBlocking {
        val seeded = seedBatch()
        val metadata = tmp.newFolder("metadata")
        val source = StreamSource.Torrent(seeded.hash)
        val first = engine(seeded, metadata = metadata)
        val stream = first.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        val saved = File(metadata, "${source.infoHash}.torrent")
        val deadline = System.currentTimeMillis() + 10_000
        while (!saved.isFile && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertThat(saved.isFile).isTrue()
        first.stop()

        // No peers at all this time: only the saved metadata can tell the engine which files the torrent has.
        val second = engine(cache = tmp.newFolder("cache2"), metadata = metadata)
        val reopened = second.open(source, episode = 1, displayName = "Show", metadataTimeoutMs = 2_000)
        assertThat(reopened.file.name).isEqualTo(seeded.ep1.name)
        second.close(reopened)
    }

    @Test
    fun `a preloaded episode is taken over by open, even while its metadata is still coming`() = runBlocking {
        val seeded = seedBatch()
        val e = engine(seeded)
        val source = StreamSource.Torrent(seeded.hash)
        // Opened right away: the preload's add is still waiting for metadata, and open() joins it.
        e.preload(source, episode = 2, displayName = "Show")
        val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertThat(stream.file.name).isEqualTo(seeded.ep2.name)
        Thread.sleep(500) // the preload must not reset the priorities open() set, nor remove the torrent
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        assertThat(stream.handle.isValid).isTrue()
        e.close(stream)
    }

    @Test
    fun `a preload fetches the episode's start into its own file, and open then streams all of it`() = runBlocking<Unit> {
        // Pieces of a skipped file go to libtorrent's part file; moving a half-fetched one into the file when the
        // episode was played failed ("End of file"), and the stream read zeros (owner's debug log).
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show")
        val handle = withTimeout(15_000) {
            var h = e.handleFor(seeded.hash)
            while (h?.torrentFile() == null) { kotlinx.coroutines.delay(20); h = e.handleFor(seeded.hash) }
            h
        }
        val files = handle.torrentFile()!!.files()
        val ep2 = (0 until files.numFiles()).first { files.fileName(it) == seeded.ep2.name }
        val offset = files.fileOffset(ep2)
        val head = Swarm.startupPieces(offset, files.fileSize(ep2), files.pieceLength(), Swarm.PRELOAD_HEAD_BYTES)
        withTimeout(20_000) { while (!head.all(handle::havePiece)) kotlinx.coroutines.delay(50) }

        assertThat(handle.filePriority(ep2)).isNotEqualTo(Priority.IGNORE)
        val rest = Swarm.piecesFor(offset, offset + files.fileSize(ep2), files.pieceLength()).filterNot { it in head }
        assertThat(rest).isNotEmpty()
        assertThat(rest.map { handle.piecePriority(it) }.distinct()).containsExactly(Priority.IGNORE)
        val start = 1 shl 20
        assertSameBytes(File(cache, "${source.infoHash}/Show/${seeded.ep2.name}").readBytes().copyOf(start), seeded.ep2.readBytes().copyOf(start))

        val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
    }

    @Test
    fun `a preload fetches the start of the episode, and leaves if nobody plays it`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        e.preloadTtlMs = 3_000
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show")
        val episode = File(cache, "${source.infoHash}/Show/${seeded.ep2.name}")
        var deadline = System.currentTimeMillis() + 15_000
        while (!(episode.isFile && episode.length() > 0) && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertThat(episode.isFile).isTrue()

        deadline = System.currentTimeMillis() + 20_000
        while (File(cache, source.infoHash).exists() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertThat(File(cache, source.infoHash).exists()).isFalse()
    }

    @Test
    fun `a whole preload fetches all of the episode, takes over a head-only one, and keeps it when nobody plays it`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        e.preloadTtlMs = 2_000 // how long it waits to be played once complete
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show")
        e.preload(source, episode = 2, displayName = "Show", whole = true)
        val episode = File(cache, "${source.infoHash}/Show/${seeded.ep2.name}")
        withTimeout(15_000) { while (e.handleFor(seeded.hash) == null) kotlinx.coroutines.delay(50) }
        // Fetched whole before the TTL is up, then the torrent leaves the session and the file stays.
        withTimeout(30_000) { while (e.handleFor(seeded.hash) != null) kotlinx.coroutines.delay(100) }
        assertThat(e.handleFor(seeded.hash)).isNull()
        assertSameBytes(episode.readBytes(), seeded.ep2.readBytes())
    }

    @Test
    fun `a head-only preload that has its start becomes whole when asked for all of it`() = runBlocking<Unit> {
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        val e = engine(seeded)
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show")
        val handle = withTimeout(15_000) {
            var h = e.handleFor(seeded.hash)
            while (h?.torrentFile() == null) { delay(20); h = e.handleFor(seeded.hash) }
            h
        }
        val files = handle.torrentFile()!!.files()
        val ep2 = (0 until files.numFiles()).first { files.fileName(it) == seeded.ep2.name }
        val offset = files.fileOffset(ep2)
        val head = Swarm.startupPieces(offset, files.fileSize(ep2), files.pieceLength(), Swarm.PRELOAD_HEAD_BYTES)
        withTimeout(20_000) { while (!head.all(handle::havePiece)) delay(50) }
        val rest = Swarm.piecesFor(offset, offset + files.fileSize(ep2), files.pieceLength()).filterNot { it in head }
        assertThat(rest.map { handle.piecePriority(it) }.distinct()).containsExactly(Priority.IGNORE)

        // The torrent is in the session already: the whole preload takes it over and fetches the rest.
        e.preload(source, episode = 2, displayName = "Show", whole = true)
        withTimeout(30_000) {
            while ((handle.fileProgress(org.libtorrent4j.TorrentHandle.PIECE_GRANULARITY).getOrNull(ep2) ?: 0L) < files.fileSize(ep2)) delay(50)
        }
        assertThat(inSession(e, seeded.hash)).isTrue()
    }

    @Test
    fun `a whole preload holds back while not allowed, and its data goes when cancelled incomplete`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        val cache = tmp.newFolder("cache")
        val e = engine(seeded, cache)
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show", whole = true, allowed = { false })
        val limit = { e.handleFor(seeded.hash)?.downloadLimit }
        withTimeout(30_000) { while ((limit() ?: 0) <= 0) kotlinx.coroutines.delay(50) }
        assertThat(limit()).isAtMost(64 * 1024)

        e.cancelPreload(source)
        withTimeout(20_000) { while (File(cache, source.infoHash).exists()) kotlinx.coroutines.delay(100) }
        assertThat(inSession(e, seeded.hash)).isFalse()
    }

    @Test
    fun `a whole preload cancelled once complete keeps its file, which then plays without peers`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 12_000_000)
        val cache = tmp.newFolder("cache")
        val metadata = tmp.newFolder("metadata")
        val e = engine(seeded, cache, metadata)
        val source = StreamSource.Torrent(seeded.hash)
        e.preload(source, episode = 2, displayName = "Show", whole = true)
        val episode = File(cache, "${source.infoHash}/Show/${seeded.ep2.name}")
        withTimeout(30_000) {
            while (!(episode.isFile && episode.readBytes().contentEquals(seeded.ep2.readBytes()))) kotlinx.coroutines.delay(200)
        }
        kotlinx.coroutines.delay(2_500) // the preload's next completeness check
        e.cancelPreload(source)
        withTimeout(20_000) { while (inSession(e, seeded.hash)) kotlinx.coroutines.delay(100) }
        assertSameBytes(episode.readBytes(), seeded.ep2.readBytes())
        withTimeout(10_000) { while (!File(metadata, "${source.infoHash}.torrent").isFile) kotlinx.coroutines.delay(50) }

        seeder?.stop()
        val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 2_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
    }

    @Test
    fun `an episode opened while a preload of its batch is being removed still plays`() = runBlocking {
        val seeded = seedBatch()
        val e = engine(seeded)
        val source = StreamSource.Torrent(seeded.hash)
        // The removal takes a few milliseconds: opened as it starts, and part way.
        for (wait in listOf(0L, 2L, 5L)) {
            // Asked for again until it's taken: a torrent still leaving the session isn't preloaded.
            withTimeout(30_000) {
                while (e.handleFor(seeded.hash)?.torrentFile() == null) {
                    e.preload(source, episode = 1, displayName = "Show")
                    delay(10)
                }
            }
            e.cancelPreload(source)
            delay(wait)
            val stream = e.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 45_000)
            assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
            e.close(stream)
            withTimeout(20_000) { while (inSession(e, seeded.hash)) delay(20) }
        }
    }

    @Test
    fun `a preload is held back while another torrent opens, and goes on once it's gone`() = runBlocking {
        // A preload of an earlier episode took the bandwidth of the one being watched (owner's debug log).
        val seeded = seedBatch()
        val torrents = engine(seeded)
        torrents.start()
        // Nobody has this torrent: its open waits for metadata until cancelled.
        val other = launch(Dispatchers.IO) {
            runCatching { torrents.open(StreamSource.Torrent("ab".repeat(20)), episode = null, displayName = null, metadataTimeoutMs = 60_000) }
        }
        withTimeout(10_000) { torrents.stats.first { it?.state == StreamStats.State.FETCHING_METADATA } }

        torrents.preload(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show")
        val limit = { torrents.handleFor(seeded.hash)?.downloadLimit }
        withTimeout(30_000) { while ((limit() ?: 0) <= 0) kotlinx.coroutines.delay(50) }
        assertThat(limit()).isAtMost(64 * 1024)

        other.cancel()
        withTimeout(10_000) { while ((limit() ?: 1) > 0) kotlinx.coroutines.delay(50) }
    }

    @Test
    fun `a preloaded episode is taken over by a background download, even while its metadata is still coming`() = runBlocking {
        val seeded = seedBatch()
        val e = engine(seeded)
        val source = StreamSource.Torrent(seeded.hash)
        // Downloaded right away: the preload's add is still waiting for metadata, and download() joins it.
        e.preload(source, episode = 2, displayName = "Show")
        assertThat(e.download(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000)).isTrue()
        assertThat(e.downloadBusy(source)).isFalse()
    }

    @Test
    fun `a background download keeps the whole episode, which then plays without peers`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        val metadata = tmp.newFolder("metadata")
        val source = StreamSource.Torrent(seeded.hash)
        val first = engine(seeded, cache, metadata)
        var last: DownloadProgress? = null
        assertThat(first.download(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000) { last = it }).isTrue()
        assertThat(last!!.doneBytes).isEqualTo(seeded.ep2.length())
        val saved = File(metadata, "${source.infoHash}.torrent")
        val deadline = System.currentTimeMillis() + 10_000
        while (!saved.isFile && System.currentTimeMillis() < deadline) Thread.sleep(50)
        first.stop()
        assertSameBytes(File(cache, "${source.infoHash}/Show/${seeded.ep2.name}").readBytes(), seeded.ep2.readBytes())
        assertThat(File(cache, "${source.infoHash}/.nagare-pieces").isFile).isTrue()
        seeder?.stop()

        // The seeder is gone: everything has to come from the kept files.
        val second = engine(cache = cache, metadata = metadata)
        val stream = second.open(source, episode = 2, displayName = "Show", metadataTimeoutMs = 2_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        second.close(stream)

        // Kept from before: it stays after playing, although "keep files" is off (the default).
        val left = System.currentTimeMillis() + 20_000
        while (stream.handle.isValid && System.currentTimeMillis() < left) Thread.sleep(100)
        assertThat(stream.handle.isValid).isFalse()
        assertSameBytes(File(cache, "${source.infoHash}/Show/${seeded.ep2.name}").readBytes(), seeded.ep2.readBytes())
    }

    @Test
    fun `files a killed process left behind are not taken for kept ones`() = runBlocking {
        val seeded = seedBatch()
        val cache = tmp.newFolder("cache")
        // The start of the episode, as a stream cut off by the process dying leaves it: no piece list beside it.
        File(cache, "${seeded.hash}/Show/${seeded.ep2.name}").apply {
            parentFile.mkdirs()
            writeBytes(seeded.ep2.readBytes().copyOf(200_000))
        }
        val e = engine(seeded, cache)
        val stream = e.open(StreamSource.Torrent(seeded.hash), 2, "Show", metadataTimeoutMs = 30_000)
        assertSameBytes(readAll(stream.url), seeded.ep2.readBytes())
        e.close(stream)
        val deadline = System.currentTimeMillis() + 20_000
        while ((stream.handle.isValid || File(cache, stream.infoHash).exists()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        assertThat(File(cache, stream.infoHash).exists()).isFalse()
    }

    @Test
    fun `start-up pieces stay first in line once libtorrent has applied the file priorities`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 8_000_000) // longer than its start and end
        seeder?.stop() // no peers: nothing arrives, so the pieces asked for stay visible
        val metadata = tmp.newFolder("metadata").also { File(it, "${seeded.hash}.torrent").writeBytes(seeded.torrentFile) }
        val e = engine(metadata = metadata)
        val stream = e.open(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show", metadataTimeoutMs = 2_000)
        // Past the file priorities' disk job, which rewrites every piece's priority when it comes back.
        Thread.sleep(500)
        val info = stream.handle.torrentFile()!!
        val startup = Swarm.startupPieces(info.files().fileOffset(stream.file.index), stream.file.size, info.pieceLength())
        assertThat(startup).isNotEmpty()
        // The first piece and the end (what the player reads first) top priority; the rest of the start waits its turn.
        val firstReads = Swarm.firstReads(info.files().fileOffset(stream.file.index), stream.file.size, info.pieceLength())
        assertThat(firstReads.map { stream.handle.piecePriority(it) }.distinct()).containsExactly(Priority.TOP_PRIORITY)
        assertThat((startup - firstReads.toSet()).map { stream.handle.piecePriority(it) }.distinct()).containsExactly(Priority.IGNORE)

        // The player's reads move the turns on without losing a piece: in the end the whole file is wanted.
        val hold = stream.hold
        val rest = (stream.reader.firstPiece..stream.reader.lastPieceOfFile) - startup.toSet()
        hold.holdFirst(listOf(rest[2]), listOf(rest[3], rest[4]), "test")
        fun wanted() = (stream.reader.firstPiece..stream.reader.lastPieceOfFile).filter { stream.handle.piecePriority(it) != Priority.IGNORE }
        assertThat(wanted()).containsExactly(rest[2])
        hold.release("test")
        assertThat(wanted()).containsExactlyElementsIn(stream.reader.firstPiece..stream.reader.lastPieceOfFile)
        e.close(stream)
    }

    @Test
    fun `a preload's pieces stay wanted once libtorrent has applied the file priorities`() = runBlocking<Unit> {
        val seeded = seedBatch()
        seeder?.stop() // no peers: nothing arrives, so the pieces asked for stay visible
        val metadata = tmp.newFolder("metadata").also { File(it, "${seeded.hash}.torrent").writeBytes(seeded.torrentFile) }
        val e = engine(metadata = metadata)
        e.preload(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show")
        val handle = withTimeout(10_000) {
            var h = e.handleFor(seeded.hash)
            while (h == null) { kotlinx.coroutines.delay(20); h = e.handleFor(seeded.hash) }
            h
        }
        kotlinx.coroutines.delay(1_000) // the preload has asked for its pieces, and the file priorities' disk job is back
        val files = handle.torrentFile()!!.files()
        val ep2 = (0 until files.numFiles()).first { files.fileName(it) == seeded.ep2.name }
        val pieces = Swarm.startupPieces(files.fileOffset(ep2), files.fileSize(ep2), files.pieceLength(), Swarm.PRELOAD_HEAD_BYTES)
        assertThat(pieces.map { handle.piecePriority(it) }.distinct()).containsExactly(Priority.DEFAULT)
    }

    @Test
    fun `a network's own limits replace the settings' ones, at once in a running session`() {
        val nativeError = runCatching { org.libtorrent4j.LibTorrent.version() }.exceptionOrNull()
        assumeTrue("libtorrent native library unavailable", nativeError == null)
        val e = engine()
        e.start(TorrentSettings(uploadLimitKiBps = 200))
        assertThat(e.rateLimits()).isEqualTo(0 to 200 * 1024)
        e.setNetworkLimits(downloadKiBps = 1024, uploadKiBps = 64)
        assertThat(e.rateLimits()).isEqualTo(1024 * 1024 to 64 * 1024)
        // Settings changed later keep the network's limits.
        e.applySettings(TorrentSettings(uploadLimitKiBps = 500))
        assertThat(e.rateLimits()).isEqualTo(1024 * 1024 to 64 * 1024)
        e.setNetworkLimits(null, null)
        assertThat(e.rateLimits()).isEqualTo(0 to 500 * 1024)
    }

    @Test
    fun `a background download holds while another torrent opens and goes on once it's gone`() = runBlocking {
        val seeded = seedBatch()
        val torrents = engine(seeded)
        torrents.start()
        // Nobody has this torrent: its open waits for metadata until cancelled.
        val other = launch(Dispatchers.IO) {
            runCatching { torrents.open(StreamSource.Torrent("ab".repeat(20)), episode = null, displayName = null, metadataTimeoutMs = 60_000) }
        }
        withTimeout(10_000) { torrents.stats.first { it?.state == StreamStats.State.FETCHING_METADATA } }

        val reports = java.util.concurrent.CopyOnWriteArrayList<DownloadProgress>()
        val download = async { torrents.download(StreamSource.Torrent(seeded.hash), episode = 2, displayName = "Show", metadataTimeoutMs = 30_000) { reports += it } }
        withTimeout(30_000) { while (reports.none { it.paused }) kotlinx.coroutines.delay(20) }
        kotlinx.coroutines.delay(1_500)
        assertThat(download.isCompleted).isFalse()
        assertThat(reports.last().downloadRate).isEqualTo(0)

        other.cancel()
        assertThat(withTimeout(30_000) { download.await() }).isTrue()
        assertThat(reports.last().paused).isFalse()
        assertThat(reports.last().doneBytes).isEqualTo(seeded.ep2.length())
    }

    @Test
    fun `a download cut off half-way goes on later, however small the cache limit`() = runBlocking {
        val seeded = seedBatch(ep2Bytes = 40_000_000)
        val cache = tmp.newFolder("cache")
        val source = StreamSource.Torrent(seeded.hash)
        val e = engine(seeded, cache)
        e.setNetworkLimits(downloadKiBps = 4_000, uploadKiBps = null)
        val download = launch(Dispatchers.IO) {
            e.download(source, episode = 2, displayName = "Show", metadataTimeoutMs = 30_000, asked = true) { if (it.doneBytes > 1_000_000) this.coroutineContext.cancel() }
        }
        withTimeout(40_000) { download.join() }
        awaitGone(e, seeded.hash)
        e.tidy(TorrentSettings(cacheLimitBytes = 1))
        assertThat(File(cache, "${seeded.hash}/Show/${seeded.ep2.name}").isFile).isTrue()
        assertThat(File(cache, "${seeded.hash}/.nagare-pieces").isFile).isTrue()
    }
}
