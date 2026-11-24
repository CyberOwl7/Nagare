package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.TorrentFile
import io.github.cyberowl7.nagare.core.model.TorrentFileSelector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.PieceFinishedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.swig.session_handle
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class TorrentSettings(
    val maxConnections: Int = 200,
    /** KiB/s; 0 = unlimited. */
    val uploadLimitKiBps: Int = 0,
    val downloadLimitKiBps: Int = 0,
    /** Keep finished files on disk after playback instead of deleting them. */
    val keepFiles: Boolean = false,
    /** Total size of kept torrent data before the oldest is deleted. */
    val cacheLimitBytes: Long = 4L shl 30,
)

/** Live numbers for the player overlay. */
data class StreamStats(
    val state: State,
    val downloadRate: Long = 0,
    val uploadRate: Long = 0,
    val peers: Int = 0,
    val seeds: Int = 0,
    /** Downloaded fraction of the selected file. */
    val fileProgress: Float = 0f,
    val bufferedAheadBytes: Long = 0,
    val error: String? = null,
) {
    enum class State { FETCHING_METADATA, BUFFERING, STREAMING, FINISHED, ERROR }
}

/** A torrent file being streamed; play [url] with any HTTP player. */
class TorrentStream internal constructor(
    val infoHash: String,
    val file: TorrentFile,
    val url: String,
    internal val reader: PieceReader,
    internal val handle: TorrentHandle,
)

/**
 * Streams video files out of torrents with libtorrent: adds the magnet, waits for metadata, downloads only the
 * chosen file, and serves it over [LocalStreamServer] while prioritizing the pieces around the play position.
 *
 * Each torrent is stored under `saveDir/<infohash>/` so it can be deleted or trimmed as a unit.
 */
class TorrentEngine(
    private val saveDir: File,
    private val server: LocalStreamServer = LocalStreamServer(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Created on first use so that merely injecting the engine (e.g. for cache size) loads no native code.
    private var sessionOrNull: SessionManager? = null
    private val session: SessionManager
        @Synchronized get() = sessionOrNull ?: SessionManager(false).also { sessionOrNull = it }
    // Alerts' handles point into alert memory that libtorrent frees after dispatch, so waiters only get a signal
    // and the handle is looked up from the session.
    private val metadataWaiters = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val readers = ConcurrentHashMap<String, PieceReader>()
    private var settings = TorrentSettings()
    private var statsJob: Job? = null

    private val _stats = MutableStateFlow<StreamStats?>(null)
    val stats: StateFlow<StreamStats?> = _stats.asStateFlow()

    @Volatile
    private var active: TorrentStream? = null

    /** Peers ("host:port") added to every magnet; lets tests connect to a local seeder. */
    internal var extraPeers: List<String> = emptyList()

    private val listener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.PIECE_FINISHED.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.ADD_TORRENT.swig(),
        )

        override fun alert(alert: Alert<*>) {
            when (alert) {
                is MetadataReceivedAlert -> {
                    val hash = alert.handle().infoHash().toHex()
                    metadataWaiters.remove(hash)?.complete(Unit)
                }
                is PieceFinishedAlert -> readers[alert.handle().infoHash().toHex()]?.onPieceFinished()
                is TorrentErrorAlert -> {
                    val hash = alert.handle().infoHash().toHex()
                    metadataWaiters.remove(hash)?.completeExceptionally(IOException(alert.message()))
                    if (active?.infoHash == hash) _stats.value = StreamStats(StreamStats.State.ERROR, error = alert.message())
                }
                else -> Unit
            }
        }
    }

    @Synchronized
    fun start(settings: TorrentSettings = this.settings) {
        this.settings = settings
        if (session.isRunning) return applySettings(settings)
        saveDir.mkdirs()
        session.addListener(listener)
        val params = SessionParams(buildSettings(settings))
        // POSIX file I/O instead of mmap: safer on 32-bit devices and with large files.
        params.setPosixDiskIO()
        session.start(params)
        server.start()
    }

    fun applySettings(settings: TorrentSettings) {
        this.settings = settings
        sessionOrNull?.takeIf { it.isRunning }?.applySettings(buildSettings(settings))
    }

    private fun buildSettings(s: TorrentSettings) = SettingsPack()
        .connectionsLimit(s.maxConnections)
        .uploadRateLimit(s.uploadLimitKiBps * 1024)
        .downloadRateLimit(s.downloadLimitKiBps * 1024)
        .activeDownloads(4)
        .activeSeeds(4)
        .alertQueueSize(5000)
        .apply { setEnableDht(true); setEnableLsd(true) }

    /**
     * Opens [source] for streaming [episode] and returns once the file is known and served.
     * Only one torrent streams at a time; opening another closes the previous one.
     */
    suspend fun open(
        source: StreamSource.Torrent,
        episode: Int?,
        displayName: String?,
        metadataTimeoutMs: Long = 90_000,
    ): TorrentStream = withContext(Dispatchers.IO) {
        start()
        active?.let { close(it) }
        val hash = source.infoHash.lowercase()
        _stats.value = StreamStats(StreamStats.State.FETCHING_METADATA)
        val dir = File(saveDir, hash).apply { mkdirs() }
        dir.setLastModified(System.currentTimeMillis())

        val handle = existingHandle(hash) ?: run {
            val waiter = CompletableDeferred<Unit>()
            metadataWaiters[hash] = waiter
            val magnet = source.magnetUri(displayName) + extraPeers.joinToString("") { "&x.pe=$it" }
            val params = AddTorrentParams.parseMagnetUri(magnet)
            params.setSavePath(dir.absolutePath)
            // Not DEFAULT_DONT_DOWNLOAD: a torrent that wants nothing counts as finished and drops its seeds.
            // Files are prioritized right after metadata arrives instead.
            session.swig().async_add_torrent(params.swig())
            try {
                withTimeout(metadataTimeoutMs) { waiter.await() }
                findHandle(hash) ?: throw IOException("Torrent vanished from the session")
            } catch (e: Exception) {
                metadataWaiters.remove(hash)
                findHandle(hash)?.let { session.remove(it, session_handle.delete_files) }
                _stats.value = StreamStats(StreamStats.State.ERROR, error = "Couldn't find peers for this torrent")
                throw IOException("No metadata after ${metadataTimeoutMs / 1000}s: torrent has no reachable peers", e)
            }
        }

        val info = handle.torrentFile() ?: throw IOException("Torrent metadata missing")
        val storage = info.files()
        val files = (0 until storage.numFiles())
            .filterNot { storage.padFileAt(it) }
            // libtorrent joins paths with the platform separator (a backslash on Windows); the model expects '/'.
            .map { TorrentFile(it, storage.filePath(it).replace(File.separatorChar, '/'), storage.fileSize(it)) }
        val file = TorrentFileSelector.select(files, source.fileIdx, source.fileNameHint, episode)
            ?: throw IOException("Torrent has no playable file")

        // Only the chosen file is downloaded; its first and last pieces first (container headers and indexes).
        val priorities = Array(storage.numFiles()) { if (it == file.index) Priority.DEFAULT else Priority.IGNORE }
        handle.prioritizeFiles(priorities)
        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        handle.resume()

        val reader = PieceReader(
            file = File(dir, storage.filePath(file.index)),
            fileOffset = storage.fileOffset(file.index),
            length = file.size,
            pieceLength = info.pieceLength(),
            numPieces = info.numPieces(),
            access = HandlePieceAccess(handle),
            fileName = file.name,
        )
        val head = reader.firstPiece
        val tail = reader.lastPieceOfFile
        listOf(head, head + 1, tail - 1, tail).filter { it in head..tail }.distinct().forEachIndexed { i, p ->
            handle.piecePriority(p, Priority.TOP_PRIORITY)
            handle.setPieceDeadline(p, i * 200)
        }
        readers[hash] = reader
        val url = server.register(reader)
        val stream = TorrentStream(hash, file, url, reader, handle)
        active = stream
        startStats(stream)
        stream
    }

    /** Stops streaming [stream]; deletes its data unless files are kept. */
    fun close(stream: TorrentStream) {
        if (active === stream) {
            active = null
            statsJob?.cancel()
            _stats.value = null
        }
        server.unregister(stream.url)
        stream.reader.close()
        readers.remove(stream.infoHash)
        if (stream.handle.isValid) {
            if (settings.keepFiles) {
                stream.handle.pause()
                session.remove(stream.handle)
                scope.launch { trimCache() }
            } else {
                session.remove(stream.handle, session_handle.delete_files)
                scope.launch {
                    delay(2_000)
                    File(saveDir, stream.infoHash).deleteRecursively()
                }
            }
        }
    }

    fun stop() {
        active?.let { close(it) }
        server.stop()
        sessionOrNull?.takeIf { it.isRunning }?.stop()
    }

    /** Deletes the oldest kept torrents until the cache fits [TorrentSettings.cacheLimitBytes]. */
    fun trimCache() {
        val activeHash = active?.infoHash
        val dirs = saveDir.listFiles()?.filter { it.isDirectory && it.name != activeHash } ?: return
        var total = dirs.sumOf { it.walkBottomUp().filter(File::isFile).sumOf(File::length) }
        for (dir in dirs.sortedBy { it.lastModified() }) {
            if (total <= settings.cacheLimitBytes) break
            val size = dir.walkBottomUp().filter(File::isFile).sumOf(File::length)
            if (dir.deleteRecursively()) total -= size
        }
    }

    /** Deletes everything except the active stream. */
    fun clearCache() {
        val activeHash = active?.infoHash
        saveDir.listFiles()?.filter { it.name != activeHash }?.forEach { it.deleteRecursively() }
    }

    fun cacheSizeBytes(): Long = saveDir.walkBottomUp().filter(File::isFile).sumOf(File::length)

    private fun existingHandle(hash: String): TorrentHandle? =
        findHandle(hash)?.takeIf { it.isValid && it.torrentFile() != null }

    private fun findHandle(hash: String): TorrentHandle? =
        session.find(Sha1Hash.parseHex(hash))?.takeIf { it.isValid }

    private fun startStats(stream: TorrentStream) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && active === stream) {
                runCatching {
                    val st = stream.handle.status()
                    val progress = stream.handle.fileProgress()
                    val fileDone = progress.getOrNull(stream.file.index) ?: 0L
                    val buffered = stream.reader.bufferedAheadBytes()
                    val state = when {
                        fileDone >= stream.file.size -> StreamStats.State.FINISHED
                        buffered >= 2L shl 20 -> StreamStats.State.STREAMING
                        else -> StreamStats.State.BUFFERING
                    }
                    _stats.value = StreamStats(
                        state = state,
                        downloadRate = st.downloadPayloadRate().toLong(),
                        uploadRate = st.uploadPayloadRate().toLong(),
                        peers = st.numPeers(),
                        seeds = st.numSeeds(),
                        fileProgress = if (stream.file.size > 0) fileDone.toFloat() / stream.file.size else 0f,
                        bufferedAheadBytes = buffered,
                    )
                }
                delay(1_000)
            }
        }
    }

    private class HandlePieceAccess(private val handle: TorrentHandle) : PieceAccess {
        override fun havePiece(piece: Int): Boolean = handle.isValid && handle.havePiece(piece)

        override fun prioritize(pieces: IntRange, seek: Boolean) {
            if (!handle.isValid) return
            if (seek) handle.clearPieceDeadlines()
            pieces.forEachIndexed { i, p ->
                if (!handle.havePiece(p)) {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    // Tight deadlines for the next few pieces, looser for read-ahead.
                    handle.setPieceDeadline(p, if (i < 3) i * 100 else 1_000 + i * 250)
                }
            }
        }
    }
}
