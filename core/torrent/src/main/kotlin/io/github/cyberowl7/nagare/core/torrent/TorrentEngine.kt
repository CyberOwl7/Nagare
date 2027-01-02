package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.TorrentFile
import io.github.cyberowl7.nagare.core.model.TorrentFileSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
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
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.FileErrorAlert
import org.libtorrent4j.alerts.HashFailedAlert
import org.libtorrent4j.alerts.PieceFinishedAlert
import org.libtorrent4j.alerts.TorrentDeleteFailedAlert
import org.libtorrent4j.alerts.TorrentDeletedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentRemovedAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.alert as SwigAlert
import org.libtorrent4j.swig.bitfield
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.partial_piece_info_vector
import org.libtorrent4j.swig.session_handle
import org.libtorrent4j.swig.write_torrent_flags_t
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class TorrentSettings(
    /** Enough for a Gigabit line: a fast swarm needs a few hundred peers to fill it. */
    val maxConnections: Int = 400,
    /** KiB/s; 0 = unlimited. */
    val uploadLimitKiBps: Int = 0,
    /** Keep finished files on disk after playback instead of deleting them. */
    val keepFiles: Boolean = false,
    /** Total size of kept torrent data before the oldest is deleted. */
    val cacheLimitBytes: Long = 4L shl 30,
    /** Also announce to [Swarm.PUBLIC_TRACKERS], to find more peers sooner. */
    val publicTrackers: Boolean = true,
    /**
     * Fetch episodes the user is likely to play next ([TorrentEngine.preload]): the start of a show page's next one,
     * and all of the next episode once the current one is half-way through.
     */
    val preload: Boolean = true,
    /**
     * libtorrent's threaded disk back-end instead of the POSIX one (Settings → Debug; applies when the session next
     * starts): disk writes and hash checks run on their own threads, not on the one serving the peers. With
     * upstream's libtorrent4j it crashed: its OpenSSL is built without thread support, and hashing on several threads
     * corrupted OpenSSL's shared digests. Nagare's own build (scripts/build-libtorrent4j.sh) has thread-safe OpenSSL.
     * An experiment until it has held up on a phone.
     */
    val threadedDiskIo: Boolean = false,
)

/** Live numbers for the player overlay. */
data class StreamStats(
    val state: State,
    val downloadRate: Long = 0,
    val peers: Int = 0,
    val bufferedAheadBytes: Long = 0,
    val error: String? = null,
    /** Peers the trackers and DHT know of, connected or not (-1 = unknown). */
    val swarmPeers: Int = -1,
    /** Milliseconds since the stream was opened. */
    val elapsedMs: Long = 0,
    /** Bytes of the selected file on disk. */
    val fileDoneBytes: Long = 0,
    val fileSizeBytes: Long = 0,
    val uploadRate: Long = 0,
    /** Connected peers that have the whole torrent. */
    val seeds: Int = 0,
    /** Seeders and leechers the trackers report for the whole swarm (-1 = unknown). */
    val swarmSeeders: Int = -1,
    val swarmLeechers: Int = -1,
) {
    /** Downloaded fraction of the selected file. */
    val fileProgress: Float get() = if (fileSizeBytes > 0) fileDoneBytes.toFloat() / fileSizeBytes else 0f

    enum class State { FETCHING_METADATA, BUFFERING, STREAMING, FINISHED, ERROR }
}

/** How far a background [TorrentEngine.download] has got. */
data class DownloadProgress(
    val doneBytes: Long,
    val totalBytes: Long,
    val downloadRate: Long,
    val peers: Int,
    /** Held back while another torrent opens or streams. */
    val paused: Boolean = false,
) {
    val fraction: Float get() = if (totalBytes > 0) doneBytes.toFloat() / totalBytes else 0f
}

/** A torrent file being streamed; play [url] with any HTTP player. */
class TorrentStream internal constructor(
    val infoHash: String,
    val file: TorrentFile,
    val url: String,
    internal val reader: PieceReader,
    internal val handle: TorrentHandle,
    /** The hash libtorrent's alerts carry for this torrent; differs from [infoHash] for hybrid v1/v2 torrents. */
    internal val alertKey: String,
    /** Keeps the swarm on the pieces the player waits for: the start-up pieces, a seek's target, a stuck piece. */
    internal val hold: PieceHold,
    /** Data that was on disk before this stream (a background download, a kept episode): stays when it closes. */
    internal val keptBefore: Boolean,
) {
    /** The whole file is downloaded, so it needs no more bandwidth (a preload may have it then). */
    @Volatile
    internal var fileComplete: Boolean = false

    /** The torrent error libtorrent reported, if any; the stats keep showing it. */
    @Volatile
    internal var error: String? = null
}

/**
 * Streams video files out of torrents with libtorrent: adds the magnet, waits for metadata, downloads only the
 * chosen file, and serves it over [LocalStreamServer] while prioritizing the pieces around the play position.
 *
 * Each torrent is stored under `saveDir/<infohash>/` so it can be deleted or trimmed as a unit.
 *
 * To start fast, the engine also keeps torrents' metadata (`metadataDir/<infohash>.torrent`), so reopening one
 * skips the metadata exchange, and can [preload] the start of an episode before it's played.
 */
class TorrentEngine(
    private val saveDir: File,
    private val server: LocalStreamServer = LocalStreamServer(),
    /** Where the DHT routing table is kept between runs, so peers are found in seconds instead of a minute. */
    private val stateFile: File? = null,
    /** Where torrents' metadata is kept, so a torrent opened before starts without waiting for peers to send it. */
    private val metadataDir: File? = null,
    /**
     * Told true when the session gets its first torrent and false once its last one has left: other devices on the
     * network are only worth listening for in between. Called under a lock, so it mustn't call the engine or throw.
     */
    private val onTorrentsPresent: (Boolean) -> Unit = {},
    /** What a file takes on disk. A half-fetched one is as long as the whole episode, with holes that take nothing. */
    private val sizeOnDisk: (File) -> Long = File::length,
) {
    // A failure in background work (a removal or preload hitting an invalid handle or a full disk) is logged: with
    // no handler, an uncaught exception here would crash the app in the middle of an episode.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> DebugLog.error("torrent", "background work failed", e) },
    )
    // Created on first use so that merely injecting the engine (e.g. for cache size) loads no native code.
    private var sessionOrNull: SessionManager? = null
    private val session: SessionManager
        @Synchronized get() = sessionOrNull ?: SessionManager(false).also { sessionOrNull = it }

    /** The session while it runs: a stopped one can't be asked anything. */
    private val running: SessionManager? get() = sessionOrNull?.takeIf { it.isRunning }
    // Alerts' handles point into alert memory that libtorrent frees after dispatch, so waiters only get a signal
    // and the handle is looked up from the session.
    private val metadataWaiters = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val readers = ConcurrentHashMap<String, PieceReader>()
    private val removalWaiters = ConcurrentHashMap<String, RemovalWaiter>()
    /**
     * Who has each torrent in the session: at most one [Owner] per torrent, so an owner that has been displaced
     * (a preload or download that [open] took over, a teardown called off) knows it and leaves the torrent alone.
     * Guarded by [claimLock]; changed only through [claim] and [release].
     */
    private val owners = HashMap<String, Owner>()
    /** Bumped on every change of [owners], so a [download] yields to a stream (and resumes) at once. */
    private val streamChanges = MutableStateFlow(0L)
    private val claimLock = Any()
    /** Set from the main thread or the scope, read on whichever thread opens, downloads or trims. */
    @Volatile private var settings = TorrentSettings()
    private var statsJob: Job? = null

    private val _stats = MutableStateFlow<StreamStats?>(null)
    val stats: StateFlow<StreamStats?> = _stats.asStateFlow()

    /** The torrent streaming now, if any. */
    private val active: TorrentStream?
        get() = synchronized(claimLock) { owners.values.firstNotNullOfOrNull { (it as? Owner.Streaming)?.stream } }

    /** Rate limits (KiB/s) of the network in use, over [TorrentSettings]' own; null keeps the setting's. */
    @Volatile
    private var networkLimits: Pair<Int?, Int?> = null to null

    /** The active stream's download rate, which sizes the read-ahead window. */
    @Volatile
    private var currentRate = 0L

    /** Peers ("host:port") added to every magnet; lets tests connect to a local seeder. */
    internal var extraPeers: List<String> = emptyList()

    /** How long a preloaded torrent waits to be played; shorter in tests. */
    internal var preloadTtlMs: Long = PRELOAD_TTL_MS
    /** How long a whole preload may take to complete; shorter in tests. */
    internal var wholePreloadMaxMs: Long = WHOLE_PRELOAD_MAX_MS
    /** How often a download writes down which pieces it has; shorter in tests. */
    internal var savePiecesEveryMs: Long = SAVE_PIECES_MS

    /** The running session's download and upload limits in bytes per second, for tests. */
    internal fun rateLimits(): Pair<Int, Int>? =
        running?.settings()?.let { it.downloadRateLimit() to it.uploadRateLimit() }

    /** The session's handle for [hash] (a preload's, say), for tests. */
    internal fun handleFor(hash: String): TorrentHandle? = findHandle(hash)

    private val listener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.PIECE_FINISHED.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.ADD_TORRENT.swig(),
            AlertType.TORRENT_REMOVED.swig(),
            AlertType.TORRENT_DELETED.swig(),
            AlertType.TORRENT_DELETE_FAILED.swig(),
            AlertType.HASH_FAILED.swig(),
            AlertType.FILE_ERROR.swig(),
        )

        override fun alert(alert: Alert<*>) {
            when (alert) {
                is MetadataReceivedAlert -> {
                    val handle = alert.handle()
                    // Waiters are keyed by the magnet's v1 hash, but once a hybrid v1/v2 torrent has its metadata the
                    // handle reports the (truncated) v2 hash. Wake the waiter under every hash the torrent goes by.
                    val hashes = handle.torrentFile()?.let(::hashesOf).orEmpty() + handle.infoHash().toHex()
                    hashes.forEach { metadataWaiters.remove(it)?.complete(Unit) }
                }
                is PieceFinishedAlert -> {
                    val reader = readers[alert.handle().infoHash().toHex()]
                    DebugLog.log("torrent") { "piece ${alert.pieceIndex()} finished${if (reader == null) " (no reader)" else ""}" }
                    reader?.onPieceFinished(alert.pieceIndex())
                }
                is HashFailedAlert -> DebugLog.log("torrent") { "piece ${alert.pieceIndex()} failed its hash check (bad data from a peer)" }
                is FileErrorAlert -> DebugLog.log("torrent") { "file error: ${alert.message()}" }
                is TorrentErrorAlert -> {
                    DebugLog.log("torrent") { "torrent error: ${alert.message()}" }
                    val hash = alert.handle().infoHash().toHex()
                    metadataWaiters.remove(hash)?.completeExceptionally(IOException(alert.message()))
                    val stream = active
                    if (stream != null && (stream.alertKey == hash || stream.infoHash == hash)) {
                        stream.error = alert.message()
                        _stats.value = StreamStats(StreamStats.State.ERROR, error = alert.message())
                    }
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
        // POSIX file I/O by default. The threaded back-end (a pool of disk and hashing threads; POSIX does all disk work
        // on the network thread that serves the peers) keeps up with a big swarm, but is still an experiment (see
        // TorrentSettings.threadedDiskIo). Its pieces can be reported before they're in the file: PieceReader waits
        // until they are (PieceState).
        if (settings.threadedDiskIo) params.setDefaultDiskIO() else params.setPosixDiskIO()
        DebugLog.log("torrent") { "session start: ${if (settings.threadedDiskIo) "threaded" else "POSIX"} disk I/O, $settings" }
        session.start(params)
        // SessionManager.start enables every alert category; keep only the ones the engine listens to.
        session.applySettings(SettingsPack().setInteger(settings_pack.int_types.alert_mask.swigValue(), alertMask()))
        server.start()
    }

    /**
     * Sets the download and upload limits (KiB/s, 0 = unlimited) of the network in use; null leaves a limit to
     * [TorrentSettings] (unlimited download, its upload limit). Applies at once to a running session.
     */
    fun setNetworkLimits(downloadKiBps: Int?, uploadKiBps: Int?) {
        networkLimits = downloadKiBps to uploadKiBps
        applySettings(settings)
    }

    /**
     * The device's addresses changed (another network, or a new address on this one): listen on the new ones. On Android
     * libtorrent doesn't notice by itself (its build there has no way to watch the network), and DHT, UDP trackers, uTP
     * and local peer discovery would stay tied to the old address. Addresses that are still there keep their sockets.
     */
    fun networkChanged() {
        running?.reopenNetworkSockets()
    }

    fun applySettings(settings: TorrentSettings) {
        this.settings = settings
        running?.applySettings(buildSettings(settings))
    }

    /** Starts the session ahead of time (e.g. when a show page opens) so DHT has peers ready when playback starts. */
    fun warmUp(settings: TorrentSettings = this.settings) {
        scope.launch { runCatching { start(settings) } }
    }

    private fun buildSettings(s: TorrentSettings) = SettingsPack()
        .connectionsLimit(s.maxConnections)
        .downloadRateLimit((networkLimits.first ?: 0) * 1024)
        .uploadRateLimit((networkLimits.second ?: s.uploadLimitKiBps) * 1024)
        .activeDownloads(4)
        .activeSeeds(4)
        .alertQueueSize(5000)
        .setInteger(settings_pack.int_types.alert_mask.swigValue(), alertMask())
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
        // Streaming waits on specific pieces: give up on a peer that sits on a request after 8 s (default 20) and
        // ask another, and drop peers that went silent after a minute (default 2).
        .setInteger(settings_pack.int_types.piece_timeout.swigValue(), 8)
        .setInteger(settings_pack.int_types.request_timeout.swigValue(), 10)
        .setInteger(settings_pack.int_types.peer_timeout.swigValue(), 60)
        .setInteger(settings_pack.int_types.max_failcount.swigValue(), 2)
        // Queue about 1 s of each peer's rate (default 3 s), plenty to keep it busy: libtorrent sends deadline requests
        // only to peers with under 2 s queued, and a new priority takes effect once a queue drains, so short queues make
        // the next pieces and seeks arrive sooner.
        .setInteger(settings_pack.int_types.request_queue_time.swigValue(), 1)
        // Peers finish pieces already started before starting new ones. Sequential download otherwise starts a
        // different piece on each of 80+ peers, and at a few dozen KB/s each none was whole for half a minute at
        // 2 MB/s (owner's debug log): the player can only read whole pieces.
        .setBoolean(settings_pack.bool_types.prioritize_partial_pieces.swigValue(), true)
        // When every block is requested, request the missing ones from other peers too, so the piece playback
        // waits on doesn't hang on the slowest peer.
        .setBoolean(settings_pack.bool_types.strict_end_game_mode.swigValue(), false)
        // Keep fast peers busy: deep request pipelines and a disk queue big enough for 100+ MB/s. The defaults
        // (500 requests, 1 MiB queued for disk) cap a single torrent well below Gigabit.
        .setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), 1500)
        .setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), 2000)
        .setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), 32 shl 20)
        .setInteger(settings_pack.int_types.send_buffer_watermark.swigValue(), 2 shl 20)
        .setInteger(settings_pack.int_types.hashing_threads.swigValue(), Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        // The threaded back-end memory-maps every file bigger than this many 16 KiB blocks; with the most there is, it
        // maps none and reads and writes with pread/pwrite. To catch faults in mapped memory libtorrent installs its
        // own SIGSEGV handler, and Android then records no backtrace for any native crash. No effect on POSIX.
        .setInteger(settings_pack.int_types.mmap_file_size_cutoff.swigValue(), Int.MAX_VALUE)
        .setInteger(settings_pack.int_types.disk_write_mode.swigValue(), settings_pack.mmap_write_mode_t.always_pwrite.swigValue())
        .setInteger(settings_pack.int_types.max_peerlist_size.swigValue(), 8000)
        // Upload as fast as peers take it, and unchoke as many as the upload rate allows: peers reciprocate with
        // faster downloads (tit-for-tat). Fixed slots (8) cap both on fast lines.
        .setInteger(settings_pack.int_types.choking_algorithm.swigValue(), settings_pack.choking_algorithm_t.rate_based_choker.swigValue())
        .setInteger(settings_pack.int_types.seed_choking_algorithm.swigValue(), settings_pack.seed_choking_algorithm_t.fastest_upload.swigValue())
        .setInteger(settings_pack.int_types.send_buffer_watermark_factor.swigValue(), 150)
        // Don't throttle uTP peers whenever a TCP peer is connected (prefer_tcp): many fast seeders are uTP-only.
        .setInteger(settings_pack.int_types.mixed_mode_algorithm.swigValue(), MIXED_MODE_PEER_PROPORTIONAL)
        // A fast peer fills a 2 MiB receive buffer in milliseconds; a bigger one keeps it sending between reads.
        .setInteger(settings_pack.int_types.max_peer_recv_buffer_size.swigValue(), 8 shl 20)
        // Faster DHT lookups (the default allows 8 KB/s), so peers are found sooner.
        .setInteger(settings_pack.int_types.dht_upload_rate_limit.swigValue(), 64_000)
        .setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
        .setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), Swarm.DHT_BOOTSTRAP_NODES)
        .apply { setEnableDht(true); setEnableLsd(true) }

    /**
     * The alert categories the engine listens to. The rest (every block requested, received and uploaded, peer
     * events) come by the thousand per second on a fast download: libtorrent builds each one on its network thread,
     * and they can overflow the alert queue, dropping finished-piece alerts.
     */
    private fun alertMask(): Int = SwigAlert.error_notification
        .or_(SwigAlert.status_notification)
        .or_(SwigAlert.storage_notification)
        .or_(SwigAlert.piece_progress_notification)
        .or_(SwigAlert.port_mapping_notification) // SessionManager tracks whether the port is reachable
        .to_int()

    /** Saves the DHT routing table in the background; called once a swarm was found, when it's well filled. */
    private fun saveState() {
        val file = stateFile ?: return
        scope.launch {
            runCatching {
                val bytes = running?.saveState() ?: return@runCatching
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        }
    }

    /**
     * Opens [source] for streaming [episode] and returns once the file is known and served.
     * Only one torrent streams at a time; opening another closes the previous one.
     * [resumeAt] is the share of the play time where playback will start (0 to 1), when it resumes partway.
     * With [diskOnly] the torrent stays paused and nothing is sent or fetched for it: for an episode that's whole on
     * disk ([isOnDisk]) on a network torrents mustn't use. It fails if something of it is missing after all.
     */
    suspend fun open(
        source: StreamSource.Torrent,
        episode: Int?,
        displayName: String?,
        metadataTimeoutMs: Long = 90_000,
        resumeAt: Double? = null,
        diskOnly: Boolean = false,
    ): TorrentStream {
        var opened: TorrentStream? = null
        try {
            return withContext(Dispatchers.IO) {
                openOnIo(source, episode, displayName, metadataTimeoutMs, resumeAt, diskOnly).also { opened = it }
            }
        } catch (e: CancellationException) {
            // Cancelled just as the stream became ready: nobody will play or close it, so don't leave it streaming.
            opened?.let(::close)
            throw e
        }
    }

    private suspend fun openOnIo(
        source: StreamSource.Torrent,
        episode: Int?,
        displayName: String?,
        metadataTimeoutMs: Long,
        resumeAt: Double?,
        diskOnly: Boolean,
    ): TorrentStream {
        val openedAt = System.currentTimeMillis()
        val hash = source.validHash ?: throw failOpen(IOException("Not a torrent info hash: ${source.infoHash}"), "")
        start()
        active?.let { close(it) }
        // Takes the torrent over from whoever has it: a preload or background download of it stops touching it,
        // and no new one starts on it until the stream is gone.
        val opening = Owner.Opening()
        val displaced = claim(hash, opening)
        try {
            _stats.value = StreamStats(StreamStats.State.FETCHING_METADATA)
            // Reopening a torrent that was just closed (Retry, the next episode of a batch) takes over its handle, or
            // waits until libtorrent has finished removing it, so the two never share files mid-removal.
            if (displaced is Teardown) displaced.reclaimOrAwait()
            // Data kept from before (a background download, a kept episode) stays, whatever "keep files" says: if this
            // open fails or is called off, and when the stream closes. Kept data has its piece list beside it, written
            // whenever a torrent leaves with its files kept; what a killed process left behind has none.
            val dir = File(saveDir, hash)
            val keptBefore = when (displaced) {
                is Download -> true
                is Teardown -> displaced.keepFiles
                else -> haveFile(hash).isFile || downloadMark(dir) != null
            }
            val keepOnFailure = settings.keepFiles || keptBefore
            dir.mkdirs()
            dir.setLastModified(System.currentTimeMillis())

            // A preloaded torrent is taken over as it is: metadata known, the first pieces maybe already on disk.
            val preloaded = displaced as? Preload

            val handle = existingHandle(hash) ?: try {
                addTorrent(source, displayName, metadataTimeoutMs)
            } catch (e: Exception) {
                // A preload's add that this joined goes too; nobody else may wait on it.
                metadataWaiters.remove(hash)?.cancel()
                leaveSession(hash, opening, keepFiles = keepOnFailure)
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
                    else -> throw failOpen(e, "Couldn't open this torrent")
                }
            }
            preloaded?.job?.cancel()

            return try {
                stream(handle, dir, hash, source, episode, openedAt, resumeAt, keptBefore, diskOnly)
            } catch (e: Exception) {
                // Metadata arrived, but there's nothing to play in it: don't leave the whole torrent downloading.
                leaveSession(hash, opening, keepFiles = keepOnFailure)
                if (e is CancellationException) {
                    _stats.value = null
                    throw e
                }
                throw failOpen(e, "Torrent has no playable file")
            }
        } finally {
            release(hash, opening)
        }
    }

    /** Shows [e] as the stream's error and returns it as an [IOException] to throw. */
    private fun failOpen(e: Exception, fallback: String): IOException {
        val message = e.message?.takeIf { it.isNotBlank() } ?: fallback
        _stats.value = StreamStats(StreamStats.State.ERROR, error = message)
        return e as? IOException ?: IOException(message, e)
    }

    /** Sets [handle] up to stream the episode's file and serves it; the new stream becomes [active]. */
    private suspend fun stream(
        handle: TorrentHandle,
        dir: File,
        hash: String,
        source: StreamSource.Torrent,
        episode: Int?,
        openedAt: Long,
        resumeAt: Double?,
        keptBefore: Boolean,
        diskOnly: Boolean,
    ): TorrentStream {
        val info = handle.torrentFile() ?: throw IOException("Torrent metadata missing")
        val storage = info.files()
        val file = selectFile(info, source, episode) ?: throw IOException("Torrent has no playable file")

        if (diskOnly) {
            // Not auto-managed: the queue would resume it.
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
        }

        // Only the chosen file is downloaded, in order; its first and last pieces first (container headers and indexes).
        val priorities = onlyFile(storage.numFiles(), file.index)
        handle.clearPieceDeadlines() // a reclaimed handle still has the previous reader's deadlines
        wantFiles(handle, dir, priorities)
        awaitFilePriorities(handle, priorities)
        // Every piece of it: libtorrent rewrites piece priorities only when file priorities change, and a preload of
        // this file wanted only its start.
        handle.prioritizePieces(wholeFile(info, file.index))
        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        handle.setDownloadLimit(0) // a preload held back while another torrent played keeps its limit otherwise
        if (diskOnly) {
            // Just added, libtorrent is still looking over the files.
            val whole = withTimeoutOrNull(DISK_CHECK_TIMEOUT_MS) { while (handle.doneBytes(file.index) < file.size) delay(20) }
            if (whole == null) throw IOException("This episode isn't complete on this device, and torrents are set to Wi-Fi only")
        } else {
            handle.resume()
        }

        // The pieces the player reads before the first frame, in the order it reads them: resuming, also the resume point's.
        val offset = storage.fileOffset(file.index)
        val startup = (Swarm.startupPieces(offset, file.size, info.pieceLength()) +
            Swarm.resumePieces(offset, file.size, info.pieceLength(), resumeAt)).distinct()
        // What it reads first, whatever it does next.
        val firstReads = Swarm.firstReads(offset, file.size, info.pieceLength())
        val access = HandlePieceAccess(handle, info.numPieces()) { done -> scope.launch { runCatching(done) } }
        val reader = PieceReader(
            file = File(dir, storage.filePath(file.index)),
            fileOffset = storage.fileOffset(file.index),
            length = file.size,
            pieceLength = info.pieceLength(),
            numPieces = info.numPieces(),
            access = access,
            fileName = file.name,
            readAhead = { Swarm.readAheadBytes(currentRate) },
            urgentPieces = { Swarm.urgentPieces(info.pieceLength(), currentRate) },
            startupPieces = startup,
            firstReads = firstReads,
        )
        // Keyed by the hash alerts carry, so every finished piece reaches the reader at once. Registered before the
        // pieces already on disk are read in, so that none finishing in between is missed.
        val alertKey = handle.infoHash().toHex()
        readers[alertKey] = reader
        val (hold, url) = try {
            access.load()
            // A preloaded episode already has them. A deadline also raises the piece to top priority.
            val missingStartup = startup.filterNot(access::havePiece)
            val pieceHold = PieceHold(handle, reader.firstPiece..reader.lastPieceOfFile, access::havePiece)
            pieceHold.hold(missingStartup.filter { it in firstReads }, "start-up")
            pieceHold.queue(missingStartup, "start-up")
            access.hold = pieceHold
            // Deadlines (top priority) only on what the player reads first, the file's first piece and its end: the
            // rest of the hold follows in file order. With all of them top priority, the first piece shared the swarm
            // with a dozen others and took 5.6 s (owner's log).
            missingStartup.filter { it in firstReads }.forEachIndexed { i, p -> handle.setPieceDeadline(p, Swarm.deadlineMs(i)) }
            pieceHold to server.register(reader)
        } catch (e: Throwable) {
            // The caller removes the torrent; nothing may keep serving or reporting pieces to this reader.
            readers.remove(alertKey, reader)
            reader.close()
            throw e
        }
        DebugLog.log("torrent") {
            "open $hash: file ${file.index} \"${file.name}\", ${file.size} bytes at offset ${storage.fileOffset(file.index)}; " +
                "${info.numPieces()} pieces of ${info.pieceLength()} bytes, this file's ${reader.firstPiece}..${reader.lastPieceOfFile}, " +
                "${(reader.firstPiece..reader.lastPieceOfFile).count(access::havePiece)} already on disk; start-up pieces $startup; " +
                "${System.currentTimeMillis() - openedAt} ms since asked"
        }
        val stream = TorrentStream(hash, file, url, reader, handle, alertKey, hold, keptBefore)
        claim(hash, Owner.Streaming(stream))
        currentRate = 0
        startStats(stream, openedAt)
        return stream
    }

    private fun selectFile(info: TorrentInfo, source: StreamSource.Torrent, episode: Int?): TorrentFile? {
        val storage = info.files()
        val files = (0 until storage.numFiles())
            .filterNot { storage.padFileAt(it) }
            // libtorrent joins paths with the platform separator (a backslash on Windows); the model expects '/'.
            .map { TorrentFile(it, storage.filePath(it).replace(File.separatorChar, '/'), storage.fileSize(it)) }
        return TorrentFileSelector.select(files, source.fileIdx, source.fileNameHint, episode)
    }

    private fun magnetFor(source: StreamSource.Torrent, displayName: String?): String =
        source.copy(trackers = Swarm.trackers(source.trackers, settings.publicTrackers)).magnetUri(displayName) +
            extraPeers.joinToString("") { "&x.pe=$it" }

    /**
     * Adds [source] to the session and returns its handle once the metadata is known. With metadata saved from an
     * earlier run that's immediate; otherwise peers send it. Joins an add already in progress (a preload) instead of
     * adding the torrent twice. The caller removes the torrent if this fails.
     */
    private suspend fun addTorrent(source: StreamSource.Torrent, displayName: String?, timeoutMs: Long): TorrentHandle =
        withTimeout(timeoutMs) { joinOrAdd(source, displayName) }

    private suspend fun joinOrAdd(source: StreamSource.Torrent, displayName: String?): TorrentHandle {
        val hash = source.infoHash.lowercase()
        while (true) {
            val waiter = CompletableDeferred<Unit>()
            val pending = metadataWaiters.putIfAbsent(hash, waiter) ?: return addAndAwait(hash, source, displayName, waiter)
            try {
                pending.await()
                return findHandle(hash) ?: throw IOException("Torrent vanished from the session")
            } catch (e: CancellationException) {
                // The add this joined gave up (a cancelled preload, or out of time) while this one still has time:
                // take the wait over, as long as the torrent is still in the session.
                currentCoroutineContext().ensureActive()
                if (findHandle(hash) == null) throw IOException("Torrent vanished from the session", e)
            }
        }
    }

    private suspend fun addAndAwait(
        hash: String,
        source: StreamSource.Torrent,
        displayName: String?,
        waiter: CompletableDeferred<Unit>,
    ): TorrentHandle {
        var addPending = false
        try {
            // Already in the session (its metadata may have arrived since the caller looked): don't add it twice.
            val present = findHandle(hash)
            if (present?.torrentFile() != null) return present.also { settle(hash, waiter) }
            if (present == null) {
                val dir = File(saveDir, hash).apply { mkdirs() }
                loadMetadata(hash)?.let { info ->
                    val params = AddTorrentParams.parseMagnetUri(magnetFor(source, displayName))
                    params.setSavePath(dir.absolutePath)
                    params.setTorrentInfo(info)
                    // A hybrid v1/v2 torrent's metadata carries both hashes; the magnet only the v1 one.
                    params.swig().setInfo_hashes(info.swig().info_hashes())
                    // Pieces kept from an earlier run: libtorrent only checks the files' sizes instead of hashing them all.
                    loadHavePieces(hash, info.numPieces())?.let { have ->
                        params.swig().set_have_pieces(have)
                        // Pieces of an episode that isn't wanted are in the part file, and its own file is missing. Unless
                        // told so, libtorrent takes that for damage and hashes the whole torrent before it starts.
                        val files = info.files()
                        params.filePriorities(Array(files.numFiles()) { if (File(dir, files.filePath(it)).isFile) Priority.DEFAULT else Priority.IGNORE })
                    }
                    val error = error_code()
                    val added = session.swig().add_torrent(params.swig(), error)
                    if (!error.failed() && added.is_valid) return TorrentHandle(added).also { settle(hash, waiter) }
                    // Otherwise fetch the metadata from peers, as without a saved copy.
                }
                val params = AddTorrentParams.parseMagnetUri(magnetFor(source, displayName))
                params.setSavePath(dir.absolutePath)
                // Not DEFAULT_DONT_DOWNLOAD: a torrent that wants nothing counts as finished and drops its seeds.
                // Files are prioritized right after metadata arrives instead.
                session.swig().async_add_torrent(params.swig())
                addPending = true
            }
            waiter.await()
        } catch (e: Exception) {
            if (addPending && findHandle(hash) == null) dropLateAdd(hash)
            metadataWaiters.remove(hash, waiter)
            // Anyone who joined this add hears at once: they take the wait over, or fail with the same error.
            if (e is CancellationException) waiter.cancel(e) else waiter.completeExceptionally(e)
            throw e
        }
        saveState()
        val handle = findHandle(hash) ?: throw IOException("Torrent vanished from the session")
        saveMetadata(hash, handle)
        return handle
    }

    /**
     * An add of [hash] given up on before libtorrent finished it: the owner's clean-up found nothing to remove. Once
     * the torrent lands, it leaves the session like a closed one, unless someone owns it by then.
     */
    private fun dropLateAdd(hash: String) {
        scope.launch {
            withTimeoutOrNull(LATE_ADD_TIMEOUT_MS) { while (findHandle(hash) == null) delay(50) } ?: return@launch
            val teardown = Teardown(hash, settings.keepFiles || haveFile(hash).isFile)
            synchronized(claimLock) {
                if (owners.containsKey(hash)) return@launch
                claim(hash, teardown)
            }
            DebugLog.log("torrent") { "late add $hash leaves the session" }
            teardown.start()
        }
    }

    /** The metadata is known without waiting: release [waiter], and anyone who joined it. */
    private fun settle(hash: String, waiter: CompletableDeferred<Unit>) {
        metadataWaiters.remove(hash, waiter)
        waiter.complete(Unit)
    }

    private fun metadataFile(hash: String): File? = metadataDir?.let { File(it, "$hash.torrent") }

    /** Which pieces a kept torrent has, next to its files (deleted with them). */
    private fun haveFile(hash: String) = File(File(saveDir, hash), HAVE_FILE)

    private fun saveHavePieces(hash: String, handle: TorrentHandle) {
        runCatching {
            val n = handle.torrentFile()?.numPieces() ?: return
            val bits = ByteArray((n + 7) / 8)
            var any = false
            // A piece that isn't in the file yet must not be listed: it would be trusted unchecked when it's added again.
            val passed = (0 until n).filter(handle::havePiece)
            val unwritten = unwrittenPieces(handle)
            for (p in passed) if (p !in unwritten) {
                bits[p / 8] = (bits[p / 8].toInt() or (0x80 ushr (p % 8))).toByte()
                any = true
            }
            val file = haveFile(hash)
            if (any) writeHavePieces(file, n, bits) else file.delete()
        }
    }

    /** Written aside and moved into place: cut short (the app killed), the list would be lost, and the pieces with it. */
    private fun writeHavePieces(file: File, numPieces: Int, bits: ByteArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(intBytes(numPieces) + bits)
        if (!tmp.renameTo(file)) throw IOException("Couldn't save which pieces are on disk")
    }

    /** The saved piece list of [hash], a bit per piece from the first byte's highest; null if there's none that fits. */
    private fun readHavePieces(hash: String, numPieces: Int): ByteArray? = runCatching {
        haveFile(hash).takeIf { it.isFile }?.readBytes()
            ?.takeIf { it.size == 4 + (numPieces + 7) / 8 && readInt(it) == numPieces }
            ?.copyOfRange(4, 4 + (numPieces + 7) / 8)
    }.getOrNull()

    private fun ByteArray.hasPiece(p: Int) = (this[p / 8].toInt() and (0x80 ushr (p % 8))) != 0

    private fun loadHavePieces(hash: String, numPieces: Int): bitfield? = readHavePieces(hash, numPieces)?.let { bits ->
        runCatching { bitfield(numPieces, false).apply { for (p in 0 until numPieces) if (bits.hasPiece(p)) set_bit(p) } }.getOrNull()
    }

    private fun intBytes(v: Int): ByteArray = ByteBuffer.allocate(4).putInt(v).array()
    private fun readInt(b: ByteArray) = ByteBuffer.wrap(b).int

    private fun loadMetadata(hash: String): TorrentInfo? {
        val file = metadataFile(hash)?.takeIf { it.isFile } ?: return null
        return runCatching { TorrentInfo(file.readBytes()) }.getOrNull()
            ?.takeIf { it.isValid && hash in hashesOf(it) }
            .also { if (it == null) file.delete() else file.setLastModified(System.currentTimeMillis()) }
    }

    /**
     * The hashes [info]'s torrent goes by: its v1 hash, which magnets carry, and for a hybrid v1/v2 torrent also the
     * truncated v2 hash, which [TorrentInfo.infoHash] and [TorrentHandle.infoHash] return for it.
     */
    private fun hashesOf(info: TorrentInfo): Set<String> {
        // A view into info's native memory: read it while info is still in use (the isValid call keeps it alive).
        val hashes = info.infoHashes()
        val result = setOfNotNull(hashes.best.toHex(), hashes.takeIf { it.hasV1() }?.v1?.toHex())
        return if (info.isValid) result else emptySet()
    }

    /** Keeps the torrent's metadata (a few hundred KB at most), so opening it again doesn't wait for peers. */
    private fun saveMetadata(hash: String, handle: TorrentHandle) {
        val file = metadataFile(hash) ?: return
        scope.launch {
            runCatching {
                val info = handle.torrentFile() ?: return@runCatching
                val params = add_torrent_params().apply { set_ti(info.swig()) }
                // v2 and hybrid torrents fetched from a magnet lack the piece layers; peers send those when needed.
                val entry = libtorrent.write_torrent_file(params, write_torrent_flags_t.from_int(ALLOW_MISSING_PIECE_LAYER))
                val bytes = Vectors.byte_vector2bytes(entry.bencode())
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
                // Keep the most recent ones only.
                // Those of torrents on disk stay whatever their age: without it an episode doesn't play offline.
                file.parentFile?.listFiles { f -> f.name.endsWith(".torrent") && !haveFile(f.name.removeSuffix(".torrent")).isFile }
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(MAX_SAVED_METADATA)
                    ?.forEach { it.delete() }
            }
        }
    }

    /**
     * Downloads [source]'s file for [episode] whole, in the background, and keeps it on disk (within the cache
     * limit, unless [asked]), so playing it later starts at once and needs no peers. Pieces are fetched rarest first, which fills a
     * whole file fastest. From the moment another torrent starts opening until its stream closes, the download
     * pauses so the stream gets the bandwidth, and it resumes as soon as the stream is gone.
     *
     * [asked]: the user asked for this one, so once complete it stays until they delete it. The others go by the cache
     * limit, after everything that isn't a download.
     *
     * Returns true once the file is complete, false when it can't go on now: the torrent is streaming or already
     * downloading, or the user started watching it meanwhile ([open] takes the torrent over); try again later.
     * Throws when no peers send the metadata in time.
     */
    suspend fun download(
        source: StreamSource.Torrent,
        episode: Int?,
        displayName: String?,
        metadataTimeoutMs: Long = DOWNLOAD_METADATA_TIMEOUT_MS,
        asked: Boolean = false,
        onProgress: (DownloadProgress) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        val hash = source.validHash ?: throw IOException("Not a torrent info hash: ${source.infoHash}")
        start()
        val download = Download()
        val displaced = synchronized(claimLock) {
            if (downloadBusy(source)) return@withContext false
            claim(hash, download) // a preload of it is taken over, a closed one called back
        }
        try {
            if (displaced is Teardown) displaced.reclaimOrAwait()
            val dir = File(saveDir, hash).apply { mkdirs() }
            // A preload's add still under way is joined, not cancelled: cancelled, the torrent lands in the session
            // after this gave up on it, with nobody to remove it.
            val handle = existingHandle(hash) ?: try {
                addTorrent(source, displayName, metadataTimeoutMs)
            } catch (e: Exception) {
                // A preload's add that this joined goes too; nobody else may wait on it. Unless a stream took the
                // torrent over meanwhile: the wait is its own then.
                synchronized(claimLock) { if (owns(hash, download)) metadataWaiters.remove(hash) else null }?.cancel()
                // A timeout is a failure, not a cancellation: the caller retries later.
                if (e is TimeoutCancellationException) {
                    throw IOException("No metadata after ${metadataTimeoutMs / 1000}s: torrent has no reachable peers", e)
                }
                throw e
            }
            (displaced as? Preload)?.job?.cancel()
            val info = handle.torrentFile() ?: throw IOException("Torrent metadata missing")
            val file = selectFile(info, source, episode) ?: throw IOException("Torrent has no playable file")
            // Checked before fetching: a full disk would otherwise stop libtorrent with a file error part way.
            // What was merely kept from streaming makes way for it.
            if (!reserveSpace(hash, download, handle, file.index, file.size)) {
                makeRoom(MIN_FREE_BYTES + file.size - handle.doneBytes(file.index) + reservedElsewhere(hash) - dir.usableSpace)
            }
            if (!reserveSpace(hash, download, handle, file.index, file.size)) {
                throw NotEnoughSpaceException("Not enough free space for ${file.size / (1L shl 20)} MB (keeping ${MIN_FREE_BYTES shr 30} GB free)")
            }
            synchronized(claimLock) {
                if (!owns(hash, download)) return@withContext false
                // From the start, not only once it's whole: cut off half-way (Wi-Fi lost, say), it was taken for what
                // streaming left behind, and a file bigger than the cache limit was deleted before it could go on.
                markDownload(dir, if (asked) Mark.STARTED else Mark.AUTOMATIC)
                wantFiles(handle, dir, onlyFile(info.files().numFiles(), file.index))
                handle.prioritizePieces(wholeFile(info, file.index)) // a preload of this file wanted only its start
                handle.setDownloadLimit(0) // a held-back preload's
                handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                // Paused and resumed by hand below; the queue would otherwise resume it, or hold a stream back for it.
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            }
            var paused: Boolean? = null
            val watch = DownloadWatch(DOWNLOAD_STALL_MS, System.currentTimeMillis())
            var savedAt = System.nanoTime()
            var savedBytes = -1L
            while (owns(hash, download)) {
                val seen = streamChanges.value
                val yielding = yieldsToStream(hash)
                if (yielding != paused) {
                    if (yielding) handle.pause() else handle.resume()
                    paused = yielding
                }
                val done = handle.doneBytes(file.index)
                val st = handle.status()
                onProgress(DownloadProgress(done, file.size, if (yielding) 0 else st.downloadPayloadRate().toLong(), st.numPeers(), yielding))
                download.reserved = (file.size - done).coerceAtLeast(0)
                if (done >= file.size) {
                    markDownload(dir, if (asked) Mark.ASKED else Mark.AUTOMATIC)
                    dir.setLastModified(System.currentTimeMillis())
                    return@withContext true
                }
                // The pieces so far are also written down now and then: what a run got before the app was killed was
                // downloaded again, as only a torrent that left the session had its list saved.
                if (done != savedBytes && System.nanoTime() - savedAt >= savePiecesEveryMs * 1_000_000) {
                    saveHavePieces(hash, handle)
                    savedAt = System.nanoTime()
                    savedBytes = done
                }
                // libtorrent stops a torrent on a disk or file error and waits; so would this loop, until the worker
                // was stopped. The pieces so far stay for the next attempt.
                val error = st.errorCode()
                if (error.isError) {
                    val message = error.message.orEmpty()
                    if (error.value == ENOSPC || message.contains("space", ignoreCase = true)) throw NotEnoughSpaceException("The disk is full: $message")
                    throw IOException("Download stopped: $message")
                }
                // Bytes arriving, not pieces finished: a slow download spread over big pieces can finish none for long.
                if (watch.stalled(st.totalPayloadDownload(), yielding, System.currentTimeMillis())) {
                    throw IOException("No progress for ${DOWNLOAD_STALL_MS / 60_000} minutes (${st.numPeers()} peers)")
                }
                // Wakes early when a stream starts or ends, so the download never holds back a starting stream.
                withTimeoutOrNull(DOWNLOAD_POLL_MS) { streamChanges.first { it != seen } }
            }
            false
        } finally {
            // Kept either way: an unfinished download resumes from its pieces next time.
            leaveSession(hash, download, keepFiles = true)
        }
    }

    /** Whether [download] of [source] would return at once: the torrent is opening, streaming or downloading. */
    fun downloadBusy(source: StreamSource.Torrent): Boolean {
        val hash = source.validHash ?: return false
        return synchronized(claimLock) { owners[hash].let { it is Owner.Opening || it is Owner.Streaming || it is Download } }
    }

    /** True while a torrent other than [hash] is opening or streaming. */
    private fun yieldsToStream(hash: String): Boolean = synchronized(claimLock) {
        owners.any { (h, o) -> h != hash && (o is Owner.Opening || o is Owner.Streaming) }
    }

    /** A torrent [download] is fetching whole. [open] takes it over when the user starts watching it. */
    private class Download : Owner {
        /** What it still has to write: other downloads can't count on that space. */
        @Volatile var reserved = 0L
    }

    /**
     * Fetches an episode the user is likely to play next (the next episode on a show page, or the one after the
     * episode playing), so that [open] finds its metadata and pieces ready and playback starts at once.
     *
     * By default only the first few megabytes and the file's end are fetched, and nothing is kept: a preload nobody
     * opens leaves the session after 10 minutes, and only [MAX_PRELOADS] are kept at a time.
     *
     * With [whole], the whole file is fetched (the next episode, from half-way through the current one), in order,
     * its start and end first, so it plays from disk, and even a half-fetched one plays from its start. It goes on
     * only while [allowed] (an unmetered network) and stays a head-only preload when the disk can't hold it with
     * [MIN_FREE_BYTES] to spare. It stays in the session until the file is complete (at most [WHOLE_PRELOAD_MAX_MS])
     * and then as long as a plain preload; once complete it's kept like a [download]. Only [MAX_WHOLE_PRELOADS] run at
     * a time, on top of the plain ones, and one takes a plain preload of the same torrent over. [cancelPreload] gives
     * it up sooner.
     */
    fun preload(
        source: StreamSource.Torrent,
        episode: Int?,
        displayName: String?,
        whole: Boolean = false,
        allowed: () -> Boolean = { true },
    ) {
        if (!settings.preload) return
        val hash = source.validHash ?: return
        val preload = Preload(whole)
        val displaced = synchronized(claimLock) {
            // The episode after the current one in the same batch: nothing to preload. Its file is skipped while another
            // file streams, so its pieces would go to the part file, which failed to move into the file when it was
            // played (see below). Opening it reuses the torrent, metadata and peers already there.
            // Being opened, preloading or downloading already, or leaving the session: it would fight over the torrent.
            // Only a plain preload is taken over, by a whole one, which wants more of it.
            val owner = owners[hash]
            if (owner != null && !(whole && owner is Preload && !owner.whole)) return
            claim(hash, preload) as? Preload
        }
        // Make room: the oldest preload of the same kind goes, so a show page's preload never stops a whole one.
        val keep = if (whole) MAX_WHOLE_PRELOADS else MAX_PRELOADS
        synchronized(claimLock) { owners.values.filterIsInstance<Preload>() }
            .filter { it !== preload && it.whole == whole }
            .sortedBy { it.createdAt }
            .dropLast(keep - 1)
            .forEach { it.job?.cancel() }
        preload.job = scope.launch {
            var complete = false
            try {
                start()
                // A head-only preload's add still under way is joined, then that preload stops (as in download()).
                val handle = existingHandle(hash) ?: addTorrent(source, displayName, PRELOAD_METADATA_TIMEOUT_MS)
                displaced?.job?.cancel()
                val info = handle.torrentFile() ?: return@launch
                val file = selectFile(info, source, episode) ?: return@launch
                val storage = info.files()
                val head = Swarm.startupPieces(storage.fileOffset(file.index), file.size, info.pieceLength(), Swarm.PRELOAD_HEAD_BYTES).toSet()
                // A whole file that doesn't fit stays a head-only preload.
                val all = whole && fitsOnDisk(hash, handle, file.index, file.size).also { fits ->
                    if (!fits) DebugLog.log("torrent") { "preload $hash: ${file.size} bytes don't fit on disk, fetching the start only" }
                }
                // The file stays wanted and only its other pieces are skipped. Pieces of a skipped file go to
                // libtorrent's part file, and when the episode was played, moving a half-fetched one from there into
                // the file failed ("End of file"): the file stayed skipped and the stream read zeros (owner's log).
                val files = onlyFile(storage.numFiles(), file.index)
                synchronized(claimLock) {
                    if (!owns(hash, preload)) return@launch
                    wantFiles(handle, File(saveDir, hash), files)
                }
                awaitFilePriorities(handle, files)
                synchronized(claimLock) {
                    if (!owns(hash, preload)) return@launch
                    handle.prioritizePieces(
                        // In order, start and end first: if it's played before it's complete, it plays from its start.
                        if (all) wholeFile(info, file.index).also { p -> head.forEach { p[it] = Priority.TOP_PRIORITY } }
                        else Array(info.numPieces()) { if (it in head) Priority.DEFAULT else Priority.IGNORE },
                    )
                    if (all) handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                    handle.resume()
                }
                // While another torrent opens or plays, the preload is held to a trickle: it took bandwidth from the
                // episode being watched. A limit, not a pause: its peers stay connected, so it goes on at once.
                // A whole one is also held while not [allowed]: the network turned metered.
                var until = System.nanoTime() + (if (all) wholePreloadMaxMs else preloadTtlMs) * 1_000_000
                var holding: Boolean? = null
                while (System.nanoTime() < until) {
                    synchronized(claimLock) {
                        if (!owns(hash, preload)) return@launch
                        val hold = preloadYields(hash) || (all && !allowed())
                        if (hold != holding) {
                            handle.setDownloadLimit(if (hold) PRELOAD_HELD_BYTES_PER_SEC else 0)
                            holding = hold
                            DebugLog.log("torrent") { "preload $hash ${if (hold) "held back: another torrent is playing, or the network is metered" else "goes on"}" }
                        }
                    }
                    if (all && !complete) {
                        complete = handle.doneBytes(file.index) >= file.size
                        if (complete) {
                            // Waits to be played from now on as long as a plain preload; its file is kept after that.
                            until = minOf(until, System.nanoTime() + preloadTtlMs * 1_000_000)
                            DebugLog.log("torrent") { "preload $hash: whole episode fetched" }
                        }
                    }
                    delay(PRELOAD_YIELD_CHECK_MS)
                }
            } catch (_: Exception) {
                // A preload that fails (no peers, cancelled) just isn't there; open() starts from scratch.
            } finally {
                // The displaced preload no longer owns the torrent, so it leaves it alone; it only has to stop.
                displaced?.job?.cancel()
                // A whole episode fetched is kept like a download's.
                leaveSession(hash, preload, keepFiles = complete || settings.keepFiles || haveFile(hash).isFile)
            }
        }
    }

    /**
     * Gives up a preload of [source] that nobody played (another episode plays instead, or the player closed): it
     * leaves the session, and an incomplete one's data goes unless files are kept. A complete whole one is kept. A
     * torrent that's been taken over (opened, downloaded) is left alone.
     */
    fun cancelPreload(source: StreamSource.Torrent) {
        val hash = source.validHash ?: return
        synchronized(claimLock) { owners[hash] as? Preload }?.job?.cancel()
    }

    /**
     * Whether the disk has room for the rest of file [fileIndex] ([bytes] long) of [hash] and still [MIN_FREE_BYTES] to
     * spare. What's had is that file's own verified pieces: the folder's size counts a batch's other episodes, and
     * files libtorrent sized ahead, as if they were this file's.
     */
    private fun fitsOnDisk(hash: String, handle: TorrentHandle, fileIndex: Int, bytes: Long): Boolean {
        val dir = File(saveDir, hash).apply { mkdirs() }
        val have = runCatching { handle.doneBytes(fileIndex) }.getOrDefault(0L)
        return dir.usableSpace - reservedElsewhere(hash) - (bytes - have).coerceAtLeast(0) >= MIN_FREE_BYTES
    }

    /** What downloads of other torrents than [hash] still have to write. */
    private fun reservedElsewhere(hash: String): Long =
        synchronized(claimLock) { owners.entries.sumOf { (h, o) -> if (h != hash && o is Download) o.reserved else 0L } }

    /**
     * Whether the file fits ([fitsOnDisk]); then [download] has the space it still needs set aside. In one step: episodes
     * queued together each saw the same free space, and filled the disk between them.
     */
    private fun reserveSpace(hash: String, download: Download, handle: TorrentHandle, fileIndex: Int, bytes: Long): Boolean =
        synchronized(claimLock) {
            fitsOnDisk(hash, handle, fileIndex, bytes).also { if (it) download.reserved = bytes }
        }

    /** Whether a preload of [hash] should hold back: another torrent is opening, or playing and still downloading. */
    private fun preloadYields(hash: String): Boolean = synchronized(claimLock) {
        owners.any { (h, o) -> h != hash && (o is Owner.Opening || o is Owner.Streaming && !o.stream.fileComplete) }
    }

    /**
     * A torrent added by [preload], of the whole file when [whole]. Once [open] or [download] (or a whole preload)
     * takes it over, the preload leaves it alone.
     */
    private class Preload(val whole: Boolean) : Owner {
        val createdAt = System.nanoTime()
        @Volatile var job: Job? = null
    }

    /** What has a torrent in the session; see [owners]. */
    private sealed interface Owner {
        /** [open] is opening it. */
        class Opening : Owner
        class Streaming(val stream: TorrentStream) : Owner
    }

    /** Makes [owner] the owner of [hash] and returns the one it displaced, which from now on leaves it alone. */
    private fun claim(hash: String, owner: Owner): Owner? = synchronized(claimLock) {
        if (owners.isEmpty()) onTorrentsPresent(true)
        owners.put(hash, owner).also { streamChanges.update { it + 1 } }
    }

    /** Gives up [hash] if [owner] still has it; false when another owner has taken it over. */
    private fun release(hash: String, owner: Owner): Boolean = synchronized(claimLock) {
        owners.remove(hash, owner).also { removed ->
            if (!removed) return@also
            streamChanges.update { it + 1 }
            if (owners.isEmpty()) onTorrentsPresent(false)
        }
    }

    private fun owns(hash: String, owner: Owner): Boolean = synchronized(claimLock) { owners[hash] === owner }

    /**
     * Stops streaming [stream]; deletes its data unless files are kept. The torrent leaves the session after a short
     * grace period, so reopening it right away (Retry, the next episode of a batch) reuses it instead of racing its
     * removal.
     */
    fun close(stream: TorrentStream) {
        DebugLog.log("torrent") { "close ${stream.infoHash}" }
        val teardown = Teardown(stream.infoHash, settings.keepFiles || stream.keptBefore)
        // In one step, so a preload never finds the torrent neither streaming nor leaving, and takes it over. A
        // stream closed again after its torrent was reopened (or taken over) leaves the torrent to its new owner.
        val (owned, wasActive) = synchronized(claimLock) {
            val owner = owners[stream.infoHash]
            val streaming = owner is Owner.Streaming && owner.stream === stream
            // An earlier close's teardown is superseded, and this one removes the torrent; one already at it goes on.
            val owned = streaming || owner == null || owner is Teardown && owner.reclaim()
            if (owned) claim(stream.infoHash, teardown)
            owned to streaming
        }
        if (wasActive) {
            statsJob?.cancel()
            _stats.value = null
        }
        server.unregister(stream.url)
        stream.reader.close()
        readers.remove(stream.alertKey, stream.reader)
        if (owned) teardown.start()
    }

    /**
     * Takes [hash] out of the session at once, unless [owner] has lost it by now, and waits until it's gone. A
     * [Teardown] owns it meanwhile: an [open] or [download] that comes along then waits for the removal too, instead
     * of taking a torrent that's on its way out, or adding it again while its files are being deleted. Owned, it's also
     * spared by the cache trim the removal ends with: a file bigger than the cache limit would go as soon as it's done.
     */
    private suspend fun leaveSession(hash: String, owner: Owner, keepFiles: Boolean) {
        val teardown = Teardown(hash, keepFiles)
        synchronized(claimLock) {
            if (!owns(hash, owner)) return
            claim(hash, teardown)
        }
        teardown.now.complete(Unit)
        teardown.start()
        withContext(NonCancellable) { teardown.job?.join() }
    }

    fun stop() {
        active?.let { close(it) }
        val preloads = synchronized(claimLock) { owners.values.filterIsInstance<Preload>() }
        preloads.forEach { it.job?.cancel() }
        runBlocking { preloads.forEach { it.job?.join() } }
        // Finish pending removals now, while the session can still carry them out.
        val pending = synchronized(claimLock) { owners.values.filterIsInstance<Teardown>() }
        pending.forEach { it.now.complete(Unit) }
        runBlocking { pending.forEach { it.job?.join() } }
        // Whatever else still runs (a preload another owner took over, an add being watched for) mustn't touch the
        // session once it's stopped: libtorrent crashes the process then.
        runBlocking { scope.coroutineContext.job.children.toList().forEach { it.cancelAndJoin() } }
        server.stop()
        running?.let { session ->
            stateFile?.let { file -> runCatching { session.saveState()?.let(file::writeBytes) } }
            session.stop()
        }
    }

    /**
     * A closed torrent waiting to leave the session. [reclaim] and the removal race for [claimed]: whoever takes it
     * first wins, so a reopened torrent is either reused whole or fully removed first, never half of each.
     */
    private inner class Teardown(val hash: String, val keepFiles: Boolean) : Owner {
        private val claimed = AtomicBoolean(false)
        val now = CompletableDeferred<Unit>()
        private val removed = CompletableDeferred<Unit>()
        @Volatile var job: Job? = null
            private set

        fun start() {
            job = scope.launch {
                withTimeoutOrNull(REOPEN_GRACE_MS) { now.await() }
                if (claimed.compareAndSet(false, true)) {
                    try {
                        withContext(NonCancellable) { removeTorrent(hash, keepFiles) }
                    } finally {
                        // Also when the removal fails, or its files would count as in use until the app restarts.
                        release(hash, this@Teardown)
                        removed.complete(Unit)
                    }
                }
            }
        }

        /** Takes the torrent back before its removal starts. False when the removal already began. */
        fun reclaim(): Boolean = claimed.compareAndSet(false, true).also { if (it) job?.cancel() }

        /** Takes the torrent back, or waits until its removal, already begun, is done. */
        suspend fun reclaimOrAwait() {
            if (!reclaim()) removed.await()
        }
    }

    /** Removes [hash] from the session and waits until libtorrent is done with it (and its files, unless kept). */
    private suspend fun removeTorrent(hash: String, keepFiles: Boolean) {
        val session = running
        val handle = session?.let { findHandle(hash) }
        if (session != null && handle != null) {
            val waiter = RemovalWaiter(deletingFiles = !keepFiles)
            val key = handle.infoHash().toHex() // the key the alerts will carry
            removalWaiters[key] = waiter
            try {
                if (keepFiles) {
                    handle.pause()
                    saveHavePieces(hash, handle)
                    session.remove(handle)
                } else {
                    session.remove(handle, session_handle.delete_files)
                }
                // The alerts normally arrive within milliseconds; don't hang forever if one is missed.
                withTimeoutOrNull(REMOVAL_TIMEOUT_MS) { waiter.done.await() }
            } finally {
                removalWaiters.remove(key, waiter)
            }
        }
        if (keepFiles) trimCache() else File(saveDir, hash).deleteRecursively()
    }

    private class RemovalWaiter(val deletingFiles: Boolean) {
        val done = CompletableDeferred<Unit>()
    }

    /**
     * Deletes kept torrents until they fit [TorrentSettings.cacheLimitBytes], the oldest first: what streaming left
     * behind before downloads. Not those in use, nor downloads the user asked for (finished or still to go on), which
     * don't count towards the limit either: the episodes of a season deleted each other once it was past the limit.
     */
    fun trimCache() {
        // Each read once: sorting would read them from disk again at every comparison.
        val kept = unusedDirs().mapNotNull { dir -> downloadMark(dir).let { if (it == null || it == Mark.AUTOMATIC) Kept(dir, it) else null } }
        var total = kept.sumOf { it.bytes }
        for (k in kept.sortedWith(compareBy({ it.mark != null }, { it.usedAt }))) {
            if (total <= settings.cacheLimitBytes) break
            if (deleteUnclaimed(k.dir)) total -= k.bytes
        }
    }

    /** A torrent's folder that nothing uses, as it was when looked at. */
    private inner class Kept(val dir: File, val mark: Mark?) {
        val usedAt = dir.lastModified()
        val bytes = dir.treeSize()
    }

    /** Deletes what isn't a download, oldest first, until [bytes] are freed; nothing if all of it wouldn't be enough. */
    private fun makeRoom(bytes: Long) {
        val kept = unusedDirs().filter { downloadMark(it) == null }.map { Kept(it, mark = null) }
        if (kept.sumOf { it.bytes } < bytes) return
        var left = bytes
        for (k in kept.sortedBy { it.usedAt }) {
            if (left <= 0) return
            if (deleteUnclaimed(k.dir)) left -= k.bytes
        }
    }

    /**
     * Once, as the app starts: deletes what a killed process left behind, which nothing else would. That's folders
     * being deleted, and those without a piece list (streams that were never closed) after a day; then trims.
     */
    fun tidy(settings: TorrentSettings) {
        applySettings(settings)
        val before = System.currentTimeMillis() - LEFTOVER_MS
        unusedDirs(deleting = true).forEach { dir ->
            if (dir.name.endsWith(DELETING_SUFFIX) || leftover(dir, before)) deleteUnclaimed(dir)
        }
        trimCache()
    }

    /** Without a piece list and unused since [before]. Never what the user asked for, which is theirs to delete. */
    private fun leftover(dir: File, before: Long) =
        !haveFile(dir.name).isFile && dir.lastModified() < before && downloadMark(dir) != Mark.ASKED

    private fun unusedDirs(deleting: Boolean = false): List<File> {
        val inUse = inUseHashes()
        return saveDir.listFiles().orEmpty().filter { it.isDirectory && it.name !in inUse && (deleting || !it.name.endsWith(DELETING_SUFFIX)) }
    }

    /** What kind of download a torrent's folder holds. [STARTED]: one the user asked for that isn't whole yet. */
    private enum class Mark { AUTOMATIC, STARTED, ASKED }

    /**
     * A started download that hasn't gone on for [STARTED_KEPT_MS] was called off, or gave up: nothing lists it, so it
     * goes by the cache limit, like an automatic one.
     */
    private fun downloadMark(dir: File): Mark? {
        val mark = runCatching { File(dir, MARK_FILE).takeIf { it.isFile }?.readText()?.let { t -> Mark.entries.firstOrNull { it.name == t } } }.getOrNull()
        val calledOff = mark == Mark.STARTED && dir.lastModified() < System.currentTimeMillis() - STARTED_KEPT_MS
        return if (calledOff) Mark.AUTOMATIC else mark
    }

    /** A batch with one episode the user asked for stays, whatever else is in it. */
    private fun markDownload(dir: File, mark: Mark) {
        if (downloadMark(dir) == Mark.ASKED) return
        runCatching { File(dir, MARK_FILE).writeText(mark.name) }.onFailure { DebugLog.error("torrent", "couldn't mark a download", it) }
    }

    /** Keeps what's on disk of torrent [hash] as a download the user asked for: one from before they were told apart. */
    fun keepDownload(hash: String) {
        cacheDir(hash)?.let { markDownload(it, Mark.ASKED) }
    }

    /** Torrent [hash] is no download any more (its episode was downloaded from another one): the cache limit may take it. */
    fun forgetDownload(hash: String) {
        cacheDir(hash)?.let { File(it, MARK_FILE).delete() }
    }

    /** Deletes everything except torrents in use: opening, streaming, preloading, downloading or leaving the session. */
    fun clearCache() {
        val inUse = inUseHashes()
        saveDir.listFiles()?.filter { it.name !in inUse }?.forEach(::deleteUnclaimed)
    }

    /** Torrents whose files stay: owned, or still in the session (an owner that just let go is removing it). */
    private fun inUseHashes(): Set<String> {
        val owned = synchronized(claimLock) { owners.keys.toSet() }
        if (running == null) return owned
        return owned + saveDir.list().orEmpty().filter { findHandle(it) != null }
    }

    fun cacheSizeBytes(): Long = saveDir.treeSize()

    /** Bytes kept on disk for torrent [hash] (a downloaded episode); 0 when nothing is. */
    fun cachedBytes(hash: String): Long = cacheDir(hash)?.treeSize() ?: 0

    /**
     * Deletes what's kept of torrent [hash] (the Downloads screen). False when it's in use (opening, streaming,
     * preloading, downloading or leaving the session) and stays.
     */
    fun deleteCached(hash: String): Boolean {
        val dir = cacheDir(hash) ?: return true
        return dir.name !in inUseHashes() && deleteUnclaimed(dir)
    }

    /** Whether [source]'s file for [episode] is on disk whole, by the pieces written down when it was last let go. */
    fun isOnDisk(source: StreamSource.Torrent, episode: Int?): Boolean {
        val hash = source.validHash ?: return false
        if (!haveFile(hash).isFile) return false // before any native code
        val info = loadMetadata(hash) ?: return false
        val file = selectFile(info, source, episode) ?: return false
        val bits = readHavePieces(hash, info.numPieces()) ?: return false
        return File(File(saveDir, hash), info.files().filePath(file.index)).length() == file.size &&
            piecesOf(info, file).all { bits.hasPiece(it) }
    }

    private fun piecesOf(info: TorrentInfo, file: TorrentFile): IntRange {
        val offset = info.files().fileOffset(file.index)
        return (offset / info.pieceLength()).toInt()..((offset + file.size - 1) / info.pieceLength()).toInt()
    }

    /**
     * Deletes [source]'s file for [episode] and leaves the torrent's other episodes as they are. False when the torrent
     * is in use, or isn't known well enough to tell its files apart, and all of it stays.
     *
     * The pieces the file shares with the ones next to it hold those files' first or last bytes too, and count only
     * whole: they stay, in a file as long as the old one that is otherwise a hole. Shorter, libtorrent would distrust
     * the whole torrent and hash all of it.
     */
    fun deleteEpisode(source: StreamSource.Torrent, episode: Int?): Boolean {
        val hash = source.validHash ?: return false
        val dir = cacheDir(hash) ?: return true
        if (hash in inUseHashes()) return false
        val info = loadMetadata(hash) ?: return false
        val file = selectFile(info, source, episode) ?: return false
        val pieces = piecesOf(info, file)
        val offset = info.files().fileOffset(file.index)
        val length = info.pieceLength().toLong()
        val shared = buildList {
            if (offset % length != 0L) add(pieces.first)
            if ((offset + file.size) % length != 0L && offset + file.size < info.totalSize()) add(pieces.last)
        }.distinct()
        // Under the lock, so nothing opens the torrent meanwhile; it copies two pieces at most.
        return synchronized(claimLock) {
            if (owners.containsKey(hash)) return false
            val bits = readHavePieces(hash, info.numPieces()) ?: return false
            val old = File(dir, info.files().filePath(file.index))
            val new = File(old.path + DELETING_SUFFIX)
            try {
                if (old.isFile) {
                    RandomAccessFile(old, "r").use { from ->
                        RandomAccessFile(new, "rw").use { to ->
                            to.setLength(file.size)
                            for (p in shared) if (bits.hasPiece(p)) {
                                val start = (p * length - offset).coerceAtLeast(0)
                                val part = ByteArray((((p + 1) * length - offset).coerceAtMost(file.size) - start).toInt())
                                from.seek(start)
                                from.readFully(part)
                                to.seek(start)
                                to.write(part)
                            }
                        }
                    }
                }
                // The list first: killed in between, the episode is only fetched again, not taken for whole.
                for (p in pieces) if (p !in shared) bits[p / 8] = (bits[p / 8].toInt() and (0x80 ushr (p % 8)).inv()).toByte()
                writeHavePieces(haveFile(hash), info.numPieces(), bits)
                !old.isFile || new.renameTo(old)
            } catch (e: IOException) {
                new.delete()
                DebugLog.error("torrent", "couldn't delete one episode of $hash", e)
                false
            }
        }
    }

    /**
     * Deletes [dir] in [saveDir], a torrent's that wasn't in use a moment ago; false when it has been claimed since.
     * Checked again and moved aside under the claim lock, so a download or stream claiming the torrent now either
     * counts as in use or starts afresh in a new folder (a torrent only joins the session once claimed). The slow
     * delete runs outside it.
     */
    private fun deleteUnclaimed(dir: File): Boolean {
        if (dir.name.endsWith(DELETING_SUFFIX)) return dir.deleteRecursively() // left behind by a killed process
        val doomed = File(saveDir, "${dir.name}$DELETING_SUFFIX")
        synchronized(claimLock) {
            if (owners.containsKey(dir.name)) return false
            doomed.deleteRecursively()
            if (!dir.renameTo(doomed)) return false
        }
        doomed.deleteRecursively()
        return true
    }

    private fun File.treeSize(): Long = walkBottomUp().filter(File::isFile).sumOf { sizeOnDisk(it) }

    /** Bytes of file [file] on disk, in whole verified pieces. */
    private fun TorrentHandle.doneBytes(file: Int): Long = fileProgress(TorrentHandle.PIECE_GRANULARITY).getOrNull(file) ?: 0L

    /** The directory of torrent [hash], if it's a valid hash and something is kept there. */
    private fun cacheDir(hash: String): File? {
        val h = hash.lowercase().takeIf { StreamSource.isInfoHash(it) } ?: return null
        return File(saveDir, h).takeIf { it.isDirectory }
    }

    private fun existingHandle(hash: String): TorrentHandle? =
        findHandle(hash)?.takeIf { it.torrentFile() != null }

    private fun findHandle(hash: String): TorrentHandle? {
        val session = running ?: return null
        return runCatching { Sha1Hash.parseHex(hash) }.getOrNull()?.let { session.find(it) }?.takeIf { it.isValid }
    }

    /**
     * Downloads only the files that [priorities] want of the torrent in [dir]. What was fetched of a file while it was
     * skipped (a batch's next episode) is in libtorrent's part file, and moves into the file now, by whole pieces. With
     * the last one in there only half fetched, that read past the part file's end and failed: the file stayed skipped,
     * the torrent stopped, and the stream read zeros or nothing. So the part file is made to end a few pieces later,
     * which takes no space. What's missing of a half-fetched piece is still fetched, into the file.
     */
    private fun wantFiles(handle: TorrentHandle, dir: File, priorities: Array<Priority>) {
        val margin = 4L * (handle.torrentFile()?.pieceLength() ?: 0)
        dir.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".parts") }?.forEach { parts ->
            runCatching {
                RandomAccessFile(parts, "rw").use { f ->
                    // Written, not setLength: libtorrent may be adding to it, and that could cut off what it adds.
                    f.seek(f.length() + margin)
                    f.write(0)
                }
            }.onFailure { DebugLog.log("torrent") { "couldn't extend the part file: ${it.message}" } }
        }
        handle.prioritizeFiles(priorities)
    }

    /**
     * Waits until libtorrent has applied file [priorities] set on [handle]. It applies them when a disk job comes back
     * and then rewrites every piece's priority, so piece priorities and deadlines set before that are lost; the pieces
     * of a skipped file kept aside (a preloaded next episode) are also moved into the file then.
     */
    private suspend fun awaitFilePriorities(handle: TorrentHandle, priorities: Array<Priority>) {
        withTimeoutOrNull(FILE_PRIORITY_TIMEOUT_MS) {
            while (handle.isValid && !handle.filePriorities().contentEquals(priorities)) delay(5)
        }
    }

    /** File priorities that download only file [index] of [count]. */
    private fun onlyFile(count: Int, index: Int) = Array(count) { if (it == index) Priority.DEFAULT else Priority.IGNORE }

    /** Piece priorities that download all of file [index] of [info] and nothing else. */
    private fun wholeFile(info: TorrentInfo, index: Int): Array<Priority> {
        val offset = info.files().fileOffset(index)
        val pieces = Swarm.piecesFor(offset, offset + info.files().fileSize(index), info.pieceLength())
        return Array(info.numPieces()) { if (it in pieces) Priority.DEFAULT else Priority.IGNORE }
    }

    /** Debug mode: how many pieces are downloading at once, and how far along the next ones the player needs are. */
    private fun logPiecesInFlight(stream: TorrentStream) {
        val queue = stream.handle.downloadQueue
        val from = maxOf(stream.reader.currentPiece, stream.reader.firstPiece)
        val next = queue.filter { it.pieceIndex() >= from }.sortedBy { it.pieceIndex() }.take(3)
            .joinToString { "${it.pieceIndex()}: ${it.finished()}+${it.writing()} of ${it.blocksInPiece()} blocks in, ${it.requested()} asked" }
        DebugLog.log("torrent") { "${queue.size} pieces downloading at once; next after the read position: ${next.ifEmpty { "none" }}" }
    }

    private fun startStats(stream: TorrentStream, openedAt: Long) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var tick = 0
            while (isActive && active === stream) {
                runCatching {
                    // A reported error stays on screen instead of being replaced by the next tick's state.
                    stream.error?.let { report(stream, StreamStats(StreamStats.State.ERROR, error = it)); return@runCatching }
                    val st = stream.handle.status()
                    // Whole verified pieces only: cheaper than byte-accurate progress, and all a player can read.
                    // Mostly skipped once the file is complete (the call covers every file in the torrent), but
                    // re-checked now and then in case pieces were lost.
                    val fileDone = if (!readsFileProgress(stream.fileComplete, tick++)) stream.file.size
                    else stream.handle.doneBytes(stream.file.index)
                    stream.fileComplete = fileDone >= stream.file.size
                    stream.hold.releaseIfDone()
                    if (DebugLog.enabled) logPiecesInFlight(stream)
                    val buffered = stream.reader.bufferedAheadBytes()
                    val state = when {
                        fileDone >= stream.file.size -> StreamStats.State.FINISHED
                        buffered >= 2L shl 20 -> StreamStats.State.STREAMING
                        else -> StreamStats.State.BUFFERING
                    }
                    val rate = st.downloadPayloadRate().toLong()
                    currentRate = rate
                    report(stream, StreamStats(
                        state = state,
                        downloadRate = rate,
                        peers = st.numPeers(),
                        bufferedAheadBytes = buffered,
                        swarmPeers = maxOf(st.listPeers(), st.numIncomplete() + st.numComplete()).takeIf { it > 0 } ?: -1,
                        elapsedMs = System.currentTimeMillis() - openedAt,
                        fileDoneBytes = fileDone,
                        fileSizeBytes = stream.file.size,
                        uploadRate = st.uploadPayloadRate().toLong(),
                        seeds = st.numSeeds(),
                        swarmSeeders = st.numComplete(),
                        swarmLeechers = st.numIncomplete(),
                    ))
                }
                delay(1_000)
            }
        }
    }

    /** Shows [stats], unless [stream] was closed while they were gathered: they'd stay after it, as if it still played. */
    private fun report(stream: TorrentStream, stats: StreamStats) = synchronized(claimLock) {
        if (active === stream) _stats.value = stats
    }

    internal companion object {
        /** A deleted download's folder while its files go ([deleteCached]); not a hash, so nothing else takes it for one. */
        private const val DELETING_SUFFIX = ".deleting"
        /** Seconds between progress re-checks of a complete file. */
        const val COMPLETE_RECHECK_TICKS = 10

        /** Whether the stats tick [tick] reads the file's progress: always until complete, then every [COMPLETE_RECHECK_TICKS]. */
        fun readsFileProgress(complete: Boolean, tick: Int): Boolean = !complete || tick % COMPLETE_RECHECK_TICKS == 0

        /** How long a closed torrent stays in the session in case it's reopened at once. */
        const val REOPEN_GRACE_MS = 3_000L
        /** How long an add given up on may take to land in the session before it's no longer watched for. */
        const val LATE_ADD_TIMEOUT_MS = 10_000L
        const val REMOVAL_TIMEOUT_MS = 15_000L
        /** How long a preloaded torrent waits to be played before it leaves the session. */
        const val PRELOAD_TTL_MS = 10 * 60_000L
        const val PRELOAD_METADATA_TIMEOUT_MS = 120_000L
        const val MAX_PRELOADS = 2
        /** Whole-file preloads at a time; on top of [MAX_PRELOADS]. */
        const val MAX_WHOLE_PRELOADS = 1
        /** How long a whole preload may take to complete before it gives up (a stalled swarm, say). */
        const val WHOLE_PRELOAD_MAX_MS = 2 * 60 * 60_000L
        /** Free space a whole preload leaves on the disk. */
        const val MIN_FREE_BYTES = 1L shl 30
        /** The system's "no space left on device" (errno 28 on Linux and Android). */
        private const val ENOSPC = 28
        /** What a preload may download while another torrent plays: next to nothing, but its peers stay connected. */
        const val PRELOAD_HELD_BYTES_PER_SEC = 4 * 1024
        const val PRELOAD_YIELD_CHECK_MS = 1_000L
        const val DOWNLOAD_METADATA_TIMEOUT_MS = 5 * 60_000L
        const val DOWNLOAD_POLL_MS = 1_000L
        /** A background download with no new bytes for this long (while not paused for a stream) gives up for now. */
        const val DOWNLOAD_STALL_MS = 10 * 60_000L
        /** File priorities normally apply within milliseconds; don't hold a stream back if that's never seen. */
        const val FILE_PRIORITY_TIMEOUT_MS = 1_000L
        const val HAVE_FILE = ".nagare-pieces"
        /** Marks a folder as a finished download, and whose idea it was ([Mark]). */
        const val MARK_FILE = ".nagare-download"
        const val SAVE_PIECES_MS = 30_000L
        /** How long an unfinished download the user asked for is spared by the cache limit after it last went on. */
        const val STARTED_KEPT_MS = 7 * 24 * 60 * 60_000L
        /** How old a stream's leftovers are before [tidy] deletes them. */
        const val LEFTOVER_MS = 24 * 60 * 60_000L
        const val DISK_CHECK_TIMEOUT_MS = 5_000L
        const val MAX_SAVED_METADATA = 300
        /** libtorrent's `write_flags::allow_missing_piece_layer`. */
        const val ALLOW_MISSING_PIECE_LAYER = 1
        /** libtorrent's `settings_pack::peer_proportional`. */
        const val MIXED_MODE_PEER_PROPORTIONAL = 1
    }

    /**
     * A stream's view of its torrent, kept from libtorrent's finished-piece alerts ([PieceState]): asking the handle
     * blocks until libtorrent's network thread answers, which is slow on a busy swarm, and the reader asks often. The
     * handle is asked only whether a reported piece is in the file yet, once per piece.
     */
    private class HandlePieceAccess(
        private val handle: TorrentHandle,
        numPieces: Int,
        /** Runs something that may ask libtorrent, off the thread that reports its pieces. */
        private val later: (() -> Unit) -> Unit,
    ) : PieceAccess {
        private val state = PieceState(numPieces)

        /** The stream's [PieceHold], set before the reader is served. */
        @Volatile
        var hold: PieceHold? = null
        private val info by lazy { runCatching { handle.torrentFile() }.getOrNull() }

        /** v2-only torrents have no SHA-1 piece hashes. */
        override fun pieceSha1(piece: Int): String? =
            runCatching { info?.takeIf { it.infoHashes().hasV1() }?.hashForPiece(piece)?.toHex() }.getOrNull()

        /** Takes in the pieces already on disk (a preloaded or kept episode). */
        fun load() {
            runCatching {
                val status = handle.status(TorrentHandle.QUERY_PIECES)
                val pieces = status.pieces()
                val unwritten = unwrittenPieces(handle)
                (0 until pieces.size()).filter(pieces::getBit).forEach { if (it in unwritten) state.markReported(it) else state.markWritten(it) }
            }
        }

        override fun havePiece(piece: Int): Boolean = state.isReported(piece)

        override fun readable(piece: Int): Boolean = state.isWritten(piece)

        // have_piece() alone isn't enough: see unwrittenPieces.
        override fun recheckPiece(piece: Int): Boolean {
            if (readable(piece)) return true
            val inFile = handle.isValid && handle.havePiece(piece) && piece !in unwrittenPieces(handle)
            if (inFile) state.markWritten(piece) else state.noteNotWritten(piece)
            return inFile
        }

        override fun onPieceFinished(piece: Int) {
            state.markReported(piece)
            // At once, not with the next second's stats: until then the swarm would have nothing to fetch.
            hold?.let { if (it.isDone()) later(it::releaseIfDone) }
        }

        override fun deprioritize(pieces: List<Int>) {
            if (!handle.isValid) return
            // During a hold, pieces left behind go back to not wanted, or the first jump (to the file's end, for its
            // index) would open the whole file again.
            val hold = hold
            val holding = hold?.isHolding == true
            for (p in pieces) handle.piecePriority(p, if (holding && hold?.isHeld(p) != true) Priority.IGNORE else Priority.DEFAULT)
        }

        override fun prioritize(urgent: List<Int>, ahead: List<Int>, jump: Boolean) {
            if (!handle.isValid) return
            // Once no deadline is left, setting one makes libtorrent cancel the requests still outstanding, so the
            // position jumped to gets the bandwidth at once.
            if (jump) handle.clearPieceDeadlines()
            // A deadline also raises the piece to top priority.
            urgent.forEachIndexed { i, p -> handle.setPieceDeadline(p, Swarm.deadlineMs(i)) }
            // During a hold the read-ahead waits, or it would take the held pieces' bandwidth.
            if (hold?.raiseLater(ahead) != true) for (p in ahead) handle.piecePriority(p, Priority.TOP_PRIORITY)
        }

        override fun focus(pieces: List<Int>, then: List<Int>, reason: String) {
            hold?.holdFirst(pieces, then, reason)
        }

        override fun settle() {
            hold?.releaseIfDone()
        }
    }
}

/**
 * Pieces of [handle] still on their way to the file, among others that passed their check already. libtorrent's
 * have_piece() and its status' pieces turn true at the check, whatever their documentation says: the threaded disk engine
 * checks a piece from memory, maybe before its last blocks are written, and the file has zeros there until then. A piece
 * leaves the download queue once all of it is written, so ask this after have_piece().
 */
private fun unwrittenPieces(handle: TorrentHandle): Set<Int> {
    // Not TorrentHandle.getDownloadQueue(): its entries point into a list that may be freed already.
    val queue = partial_piece_info_vector()
    try {
        handle.swig().get_download_queue(queue)
        return queue.indices.mapTo(HashSet()) { queue[it].piece_index }
    } finally {
        queue.delete()
    }
}
