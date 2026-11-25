package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.TorrentFile
import io.github.cyberowl7.nagare.core.model.TorrentFileSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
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
import org.libtorrent4j.alerts.TorrentDeleteFailedAlert
import org.libtorrent4j.alerts.TorrentDeletedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentRemovedAlert
import org.libtorrent4j.swig.session_handle
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class TorrentSettings(
    /** Enough for a Gigabit line: a fast swarm needs a few hundred peers to fill it. */
    val maxConnections: Int = 400,
    /** KiB/s; 0 = unlimited. */
    val uploadLimitKiBps: Int = 0,
    val downloadLimitKiBps: Int = 0,
    /** Keep finished files on disk after playback instead of deleting them. */
    val keepFiles: Boolean = false,
    /** Total size of kept torrent data before the oldest is deleted. */
    val cacheLimitBytes: Long = 4L shl 30,
    /** Also announce to [Swarm.PUBLIC_TRACKERS], to find more peers sooner. */
    val publicTrackers: Boolean = true,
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
    /** Peers and seeds the trackers and DHT know of, connected or not (-1 = unknown). */
    val swarmPeers: Int = -1,
    val swarmSeeds: Int = -1,
    /** Milliseconds since the stream was opened. */
    val elapsedMs: Long = 0,
    /** Bytes of the selected file on disk. */
    val fileDoneBytes: Long = 0,
    val fileSizeBytes: Long = 0,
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
    /** Where the DHT routing table is kept between runs, so peers are found in seconds instead of a minute. */
    private val stateFile: File? = null,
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
    private val removalWaiters = ConcurrentHashMap<String, RemovalWaiter>()
    private val teardowns = ConcurrentHashMap<String, Teardown>()
    private var settings = TorrentSettings()
    private var statsJob: Job? = null

    private val _stats = MutableStateFlow<StreamStats?>(null)
    val stats: StateFlow<StreamStats?> = _stats.asStateFlow()

    @Volatile
    private var active: TorrentStream? = null

    /** The active stream's download rate, which sizes the read-ahead window. */
    @Volatile
    private var currentRate = 0L

    /** Peers ("host:port") added to every magnet; lets tests connect to a local seeder. */
    internal var extraPeers: List<String> = emptyList()

    private val listener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.PIECE_FINISHED.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.ADD_TORRENT.swig(),
            AlertType.TORRENT_REMOVED.swig(),
            AlertType.TORRENT_DELETED.swig(),
            AlertType.TORRENT_DELETE_FAILED.swig(),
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
                // InfoHash.getV1() points into freed alert memory (garbage); getBest() copies, and matches what
                // TorrentHandle.infoHash() returns.
                is TorrentRemovedAlert -> {
                    val hash = alert.infoHashes.best.toHex()
                    removalWaiters[hash]?.takeUnless { it.deletingFiles }?.let { removalWaiters.remove(hash, it); it.done.complete(Unit) }
                }
                // With delete_files, the torrent is only fully gone once its files are (or couldn't be) deleted.
                is TorrentDeletedAlert -> removalWaiters.remove(alert.infoHashes.best.toHex())?.done?.complete(Unit)
                is TorrentDeleteFailedAlert -> removalWaiters.remove(alert.infoHashes.best.toHex())?.done?.complete(Unit)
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
        // A saved DHT routing table means the first peers come from nodes we already know, not a fresh bootstrap.
        val saved = stateFile?.takeIf { it.isFile && it.length() > 0 }?.let { f -> runCatching { SessionParams(f.readBytes()) }.getOrNull() }
        val params = saved?.apply { setSettings(buildSettings(settings)) } ?: SessionParams(buildSettings(settings))
        // POSIX file I/O instead of mmap: safer on 32-bit devices and with large files.
        params.setPosixDiskIO()
        session.start(params)
        server.start()
    }

    fun applySettings(settings: TorrentSettings) {
        this.settings = settings
        sessionOrNull?.takeIf { it.isRunning }?.applySettings(buildSettings(settings))
    }

    /** Starts the session ahead of time (e.g. when a show page opens) so DHT has peers ready when playback starts. */
    fun warmUp(settings: TorrentSettings = this.settings) {
        scope.launch { runCatching { start(settings) } }
    }

    private fun buildSettings(s: TorrentSettings) = SettingsPack()
        .connectionsLimit(s.maxConnections)
        .uploadRateLimit(s.uploadLimitKiBps * 1024)
        .downloadRateLimit(s.downloadLimitKiBps * 1024)
        .activeDownloads(4)
        .activeSeeds(4)
        .alertQueueSize(5000)
        // Once the one wanted file is done, libtorrent would drop seeds as "redundant" and wait about a minute
        // before reconnecting. Keep them, so the next episode of a batch (same torrent, reused) starts at once.
        .setBoolean(settings_pack.bool_types.close_redundant_connections.swigValue(), false)
        // Find the swarm fast: ask every tracker at once, connect to many peers right after adding the torrent
        // and don't spread connection attempts out.
        .setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
        .setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        .setBoolean(settings_pack.bool_types.smooth_connects.swigValue(), false)
        .setInteger(settings_pack.int_types.connection_speed.swigValue(), 200)
        .setInteger(settings_pack.int_types.torrent_connect_boost.swigValue(), 200)
        .setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 7)
        .setInteger(settings_pack.int_types.min_reconnect_time.swigValue(), 20)
        // Keep fast peers busy: deep request pipelines and a disk queue big enough for 100+ MB/s. The defaults
        // (500 requests, 1 MiB queued for disk) cap a single torrent well below Gigabit.
        .setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), 1500)
        .setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), 2000)
        .setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), 32 shl 20)
        .setInteger(settings_pack.int_types.send_buffer_watermark.swigValue(), 2 shl 20)
        .setInteger(settings_pack.int_types.hashing_threads.swigValue(), Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        .setInteger(settings_pack.int_types.max_peerlist_size.swigValue(), 8000)
        .setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), Swarm.DHT_BOOTSTRAP_NODES)
        .apply { setEnableDht(true); setEnableLsd(true) }

    /** Saves the DHT routing table in the background; called once a swarm was found, when it's well filled. */
    private fun saveState() {
        val file = stateFile ?: return
        scope.launch {
            runCatching {
                val bytes = sessionOrNull?.takeIf { it.isRunning }?.saveState() ?: return@runCatching
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        }
    }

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
        val openedAt = System.currentTimeMillis()
        start()
        active?.let { close(it) }
        val hash = source.infoHash.lowercase()
        _stats.value = StreamStats(StreamStats.State.FETCHING_METADATA)
        // Reopening a torrent that was just closed (Retry, the next episode of a batch) takes over its handle, or
        // waits until libtorrent has finished removing it, so the two never share files mid-removal.
        reclaimOrAwaitTeardown(hash)
        val dir = File(saveDir, hash).apply { mkdirs() }
        dir.setLastModified(System.currentTimeMillis())

        val handle = existingHandle(hash) ?: run {
            val waiter = CompletableDeferred<Unit>()
            metadataWaiters[hash] = waiter
            val trackers = if (settings.publicTrackers) Swarm.PUBLIC_TRACKERS.filter { it !in source.trackers } else emptyList()
            val magnet = source.copy(trackers = source.trackers + trackers).magnetUri(displayName) +
                extraPeers.joinToString("") { "&x.pe=$it" }
            val params = AddTorrentParams.parseMagnetUri(magnet)
            params.setSavePath(dir.absolutePath)
            // Not DEFAULT_DONT_DOWNLOAD: a torrent that wants nothing counts as finished and drops its seeds.
            // Files are prioritized right after metadata arrives instead.
            session.swig().async_add_torrent(params.swig())
            try {
                withTimeout(metadataTimeoutMs) { waiter.await() }
                saveState()
                findHandle(hash) ?: throw IOException("Torrent vanished from the session")
            } catch (e: Exception) {
                metadataWaiters.remove(hash)
                withContext(NonCancellable) { removeTorrent(hash, keepFiles = false) }
                // Only a timeout means nobody could send the metadata; report anything else as what it is.
                when (e) {
                    is TimeoutCancellationException -> {
                        _stats.value = StreamStats(StreamStats.State.ERROR, error = "Couldn't find peers for this torrent")
                        throw IOException("No metadata after ${metadataTimeoutMs / 1000}s: torrent has no reachable peers", e)
                    }
                    is CancellationException -> {
                        _stats.value = null
                        throw e
                    }
                    else -> {
                        val message = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't open this torrent"
                        _stats.value = StreamStats(StreamStats.State.ERROR, error = message)
                        throw e as? IOException ?: IOException(message, e)
                    }
                }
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
        handle.clearPieceDeadlines() // a reclaimed handle still has the previous reader's deadlines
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
            readAhead = { Swarm.readAheadBytes(currentRate) },
        )
        Swarm.startupPieces(reader.firstPiece, reader.lastPieceOfFile, info.pieceLength()).forEachIndexed { i, p ->
            handle.piecePriority(p, Priority.TOP_PRIORITY)
            handle.setPieceDeadline(p, i * 50)
        }
        readers[hash] = reader
        val url = server.register(reader)
        val stream = TorrentStream(hash, file, url, reader, handle)
        active = stream
        currentRate = 0
        startStats(stream, openedAt)
        stream
    }

    /**
     * Stops streaming [stream]; deletes its data unless files are kept. The torrent leaves the session after a short
     * grace period, so reopening it right away (Retry, the next episode of a batch) reuses it instead of racing its
     * removal.
     */
    fun close(stream: TorrentStream) {
        if (active === stream) {
            active = null
            statsJob?.cancel()
            _stats.value = null
        }
        server.unregister(stream.url)
        stream.reader.close()
        readers.remove(stream.infoHash, stream.reader)
        val teardown = Teardown(stream.infoHash, settings.keepFiles)
        teardowns.put(stream.infoHash, teardown)?.reclaim() // superseded; the new one removes the torrent
        teardown.start()
    }

    fun stop() {
        active?.let { close(it) }
        // Finish pending removals now, while the session can still carry them out.
        val pending = teardowns.values.toList()
        pending.forEach { it.now.complete(Unit) }
        runBlocking { pending.forEach { it.job?.join() } }
        server.stop()
        sessionOrNull?.takeIf { it.isRunning }?.let { session ->
            stateFile?.let { file -> runCatching { session.saveState()?.let(file::writeBytes) } }
            session.stop()
        }
    }

    /**
     * A closed torrent waiting to leave the session. [reclaim] and the removal race for [claimed]: whoever takes it
     * first wins, so a reopened torrent is either reused whole or fully removed first, never half of each.
     */
    private inner class Teardown(val hash: String, val keepFiles: Boolean) {
        private val claimed = AtomicBoolean(false)
        val now = CompletableDeferred<Unit>()
        var job: Job? = null
            private set

        fun start() {
            job = scope.launch {
                withTimeoutOrNull(REOPEN_GRACE_MS) { now.await() }
                if (claimed.compareAndSet(false, true)) {
                    withContext(NonCancellable) { removeTorrent(hash, keepFiles) }
                    teardowns.remove(hash, this@Teardown)
                }
            }
        }

        /** Takes the torrent back before its removal starts. False when the removal already began. */
        fun reclaim(): Boolean = claimed.compareAndSet(false, true).also { if (it) job?.cancel() }
    }

    private suspend fun reclaimOrAwaitTeardown(hash: String) {
        val teardown = teardowns.remove(hash) ?: return
        if (!teardown.reclaim()) teardown.job?.join()
    }

    /** Removes [hash] from the session and waits until libtorrent is done with it (and its files, unless kept). */
    private suspend fun removeTorrent(hash: String, keepFiles: Boolean) {
        val session = sessionOrNull?.takeIf { it.isRunning }
        val handle = session?.let { findHandle(hash) }
        if (session != null && handle != null) {
            val waiter = RemovalWaiter(deletingFiles = !keepFiles)
            val key = handle.infoHash().toHex() // the key the alerts will carry
            removalWaiters[key] = waiter
            if (keepFiles) {
                handle.pause()
                session.remove(handle)
            } else {
                session.remove(handle, session_handle.delete_files)
            }
            // The alerts normally arrive within milliseconds; don't hang forever if one is missed.
            withTimeoutOrNull(REMOVAL_TIMEOUT_MS) { waiter.done.await() }
            removalWaiters.remove(key, waiter)
        }
        if (keepFiles) trimCache() else File(saveDir, hash).deleteRecursively()
    }

    private class RemovalWaiter(val deletingFiles: Boolean) {
        val done = CompletableDeferred<Unit>()
    }

    /** Deletes the oldest kept torrents until the cache fits [TorrentSettings.cacheLimitBytes]. */
    fun trimCache() {
        val inUse = inUseHashes()
        val dirs = saveDir.listFiles()?.filter { it.isDirectory && it.name !in inUse } ?: return
        var total = dirs.sumOf { it.walkBottomUp().filter(File::isFile).sumOf(File::length) }
        for (dir in dirs.sortedBy { it.lastModified() }) {
            if (total <= settings.cacheLimitBytes) break
            val size = dir.walkBottomUp().filter(File::isFile).sumOf(File::length)
            if (dir.deleteRecursively()) total -= size
        }
    }

    /** Deletes everything except the active stream and torrents still leaving the session. */
    fun clearCache() {
        val inUse = inUseHashes()
        saveDir.listFiles()?.filter { it.name !in inUse }?.forEach { it.deleteRecursively() }
    }

    /** The active torrent and closed ones still waiting to leave the session. */
    private fun inUseHashes(): Set<String> = teardowns.keys + setOfNotNull(active?.infoHash)

    fun cacheSizeBytes(): Long = saveDir.walkBottomUp().filter(File::isFile).sumOf(File::length)

    private fun existingHandle(hash: String): TorrentHandle? =
        findHandle(hash)?.takeIf { it.isValid && it.torrentFile() != null }

    private fun findHandle(hash: String): TorrentHandle? =
        session.find(Sha1Hash.parseHex(hash))?.takeIf { it.isValid }

    private fun startStats(stream: TorrentStream, openedAt: Long) {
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
                    val rate = st.downloadPayloadRate().toLong()
                    currentRate = rate
                    _stats.value = StreamStats(
                        state = state,
                        downloadRate = rate,
                        uploadRate = st.uploadPayloadRate().toLong(),
                        peers = st.numPeers(),
                        seeds = st.numSeeds(),
                        fileProgress = if (stream.file.size > 0) fileDone.toFloat() / stream.file.size else 0f,
                        bufferedAheadBytes = buffered,
                        swarmPeers = maxOf(st.listPeers(), st.numIncomplete() + st.numComplete()).takeIf { it > 0 } ?: -1,
                        swarmSeeds = maxOf(st.listSeeds(), st.numComplete()).takeIf { it > 0 } ?: -1,
                        elapsedMs = System.currentTimeMillis() - openedAt,
                        fileDoneBytes = fileDone,
                        fileSizeBytes = stream.file.size,
                    )
                }
                delay(1_000)
            }
        }
    }

    private companion object {
        /** How long a closed torrent stays in the session in case it's reopened at once. */
        const val REOPEN_GRACE_MS = 3_000L
        const val REMOVAL_TIMEOUT_MS = 15_000L
    }

    private class HandlePieceAccess(private val handle: TorrentHandle) : PieceAccess {
        override fun havePiece(piece: Int): Boolean = handle.isValid && handle.havePiece(piece)

        override fun prioritize(pieces: IntRange, seek: Boolean, urgentFrom: Int) {
            if (!handle.isValid) return
            if (seek) handle.clearPieceDeadlines()
            for (p in pieces) {
                if (!handle.havePiece(p)) {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    // Tight deadlines for the next few pieces, looser for read-ahead.
                    val i = (p - urgentFrom).coerceAtLeast(0)
                    handle.setPieceDeadline(p, if (i < 3) i * 100 else 1_000 + i * 150)
                }
            }
        }
    }
}
