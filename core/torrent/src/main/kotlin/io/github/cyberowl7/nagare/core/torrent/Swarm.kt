package io.github.cyberowl7.nagare.core.torrent

/**
 * How Nagare finds and feeds from peers. Kept apart from [TorrentEngine] so the numbers are unit-tested and
 * documented in one place.
 */
object Swarm {
    /**
     * Open trackers announced to alongside the ones the addon sent. Addons often send only one or two; more
     * trackers find more of the swarm in the first seconds, before DHT and peer exchange catch up. General
     * trackers, not a torrent site's own (owner): an addon or magnet link that names one still gets it.
     */
    val PUBLIC_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "http://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://tracker.moeking.me:6969/announce",
    )

    /**
     * The trackers to announce to: the addon's [own], and [PUBLIC_TRACKERS] if [withPublic]. Only udp:// and http(s)://
     * ones: with a WebTorrent tracker (ws://, wss://) libtorrent also talks to browsers over WebRTC, whose encryption
     * (DTLS, in the OpenSSL it's built with) has holes a peer could use (CVE-2026-84782). Video torrents hardly have
     * such peers, and without such a tracker none of that code runs.
     */
    fun trackers(own: List<String>, withPublic: Boolean): List<String> =
        (own.filter { url -> TRACKER_SCHEMES.any { url.startsWith(it, ignoreCase = true) } } + if (withPublic) PUBLIC_TRACKERS else emptyList()).distinct()

    private val TRACKER_SCHEMES = listOf("udp://", "http://", "https://")

    /** DHT routers to bootstrap from; several, so one being down doesn't delay the first peers. */
    const val DHT_BOOTSTRAP_NODES =
        "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881," +
            "dht.transmissionbt.com:6881,router.bitcomet.com:6881,dht.aelitis.com:6881"

    /** Read-ahead floor: about 20 s of a high-bitrate 1080p episode, enough to start at once on a slow swarm. */
    const val MIN_READ_AHEAD_BYTES = 24L shl 20

    /** Ceiling: past this, sequential download fetches the rest in time anyway. */
    const val MAX_READ_AHEAD_BYTES = 192L shl 20

    /** How many seconds of the current download rate to request urgently ahead of the read position. */
    const val READ_AHEAD_SECONDS = 15

    /**
     * Bytes fetched ahead of the read position before the rest of the file: [READ_AHEAD_SECONDS] of the current rate,
     * between [MIN_READ_AHEAD_BYTES] and [MAX_READ_AHEAD_BYTES]. On a fast connection (Gigabit fibre fills 100+ MB/s)
     * the window grows so that the swarm is always busy with pieces playback will need soon. Sequential download
     * fetches it in order by itself; it's only raised while pieces before it are missing (after a jump forward).
     */
    fun readAheadBytes(downloadRateBytesPerSec: Long): Long =
        (downloadRateBytesPerSec * READ_AHEAD_SECONDS).coerceIn(MIN_READ_AHEAD_BYTES, MAX_READ_AHEAD_BYTES)

    /** Bytes of a file's start fetched before playback: the container header and the first seconds of video. */
    const val STARTUP_HEAD_BYTES = 4L shl 20

    /** Bytes of a file's end fetched before playback: MKV cues and MP4 indexes sit there in many releases. */
    const val STARTUP_TAIL_BYTES = 1L shl 20

    /** Bytes after a jump's first pieces fetched before start-up pieces still missing: a player needs a few seconds to start. */
    const val READ_NEXT_BYTES = 2L shl 20

    /**
     * Bytes preloaded of an episode the user is likely to play next on a show page, so that it starts as soon as it's
     * tapped. A whole preload (the player's next episode) fetches these first.
     */
    const val PRELOAD_HEAD_BYTES = 8L shl 20

    /** The pieces holding bytes [from, to) of a torrent's concatenated data. */
    fun piecesFor(from: Long, to: Long, pieceLength: Int): IntRange {
        if (to <= from || pieceLength <= 0) return IntRange.EMPTY
        return (from / pieceLength).toInt()..((to - 1) / pieceLength).toInt()
    }

    /**
     * Pieces fetched first when a file opens, in the order a player reads them: the first piece (the container
     * header), then the file's end (the player seeks there for MKV cues or an MP4 index before the first frame),
     * then the rest of the first [headBytes]. Sized in bytes, so a torrent with 16 MiB pieces doesn't wait for 64 MiB,
     * and one with 128 KiB pieces gets all of its end: an MP4 index 600 KB before the end was missed when only the last
     * two pieces counted, and took 9 s more (phone test, 2027-01-01).
     */
    fun startupPieces(
        fileOffset: Long,
        fileLength: Long,
        pieceLength: Int,
        headBytes: Long = STARTUP_HEAD_BYTES,
        tailBytes: Long = STARTUP_TAIL_BYTES,
    ): List<Int> {
        if (fileLength <= 0 || pieceLength <= 0) return emptyList()
        val end = fileOffset + fileLength
        val head = piecesFor(fileOffset, minOf(end, fileOffset + headBytes), pieceLength).toList().take(MAX_STARTUP_PIECES)
        val tail = tailPieces(fileOffset, fileLength, pieceLength, tailBytes)
        return (head.take(1) + tail + head.drop(1)).distinct()
    }

    /** The pieces with the last [tailBytes] of a file, where the player looks for an index. */
    private fun tailPieces(fileOffset: Long, fileLength: Long, pieceLength: Int, tailBytes: Long): List<Int> {
        val end = fileOffset + fileLength
        return piecesFor(maxOf(fileOffset, end - tailBytes), end, pieceLength).toList().takeLast(MAX_STARTUP_PIECES)
    }

    /** The [startupPieces] a player needs before any other: the file's first piece and its end. */
    fun firstReads(fileOffset: Long, fileLength: Long, pieceLength: Int): List<Int> {
        if (fileLength <= 0 || pieceLength <= 0) return emptyList()
        return (listOf((fileOffset / pieceLength).toInt()) + tailPieces(fileOffset, fileLength, pieceLength, STARTUP_TAIL_BYTES)).distinct()
    }

    /**
     * The pieces where an episode resumed at [fraction] of its play time starts, fetched with the start-up pieces:
     * the player reads there right after the container's index. The byte offset is a guess from the fraction, and
     * the player landed later in both of the owner's logs (1 MB, and 5 MB with fonts attached before the video), so
     * the window reaches [RESUME_BEFORE_BYTES] before it and [RESUME_AFTER_BYTES] after. Empty from the start.
     */
    fun resumePieces(fileOffset: Long, fileLength: Long, pieceLength: Int, fraction: Double?): List<Int> {
        if (fraction == null || fraction.isNaN() || fraction <= 0 || fraction >= 1 || fileLength <= 0 || pieceLength <= 0) return emptyList()
        val at = fileOffset + (fileLength * fraction).toLong()
        val end = fileOffset + fileLength
        return piecesFor(maxOf(fileOffset, at - RESUME_BEFORE_BYTES), minOf(end, at + RESUME_AFTER_BYTES), pieceLength).toList()
    }

    const val RESUME_BEFORE_BYTES = 2L shl 20
    const val RESUME_AFTER_BYTES = 6L shl 20

    /** A file's first pieces can be tiny (16 KiB); don't hand libtorrent hundreds of deadlines. */
    private const val MAX_STARTUP_PIECES = 64

    /**
     * Bytes right after the read position requested with deadlines, about 8 s of a high-bitrate 1080p episode.
     * Kept small: libtorrent fetches deadline pieces in a once-a-second "time-critical" pass, and sequential download
     * skips them (they're top priority), so a large deadline window starves; the rest comes from sequential download.
     */
    const val URGENT_BYTES = 8L shl 20

    /**
     * How many pieces are requested with deadlines: about [URGENT_SECONDS] of the download rate, up to [URGENT_BYTES];
     * at least 2, so the next piece is always on its way; at most 16. While a stream starts the rate is low, so the
     * first piece doesn't share the swarm with 8 MB of others (it took 5.6 s in the owner's log).
     */
    fun urgentPieces(pieceLength: Int, downloadRateBytesPerSec: Long = Long.MAX_VALUE / URGENT_SECONDS): Int {
        if (pieceLength <= 0) return MIN_URGENT_PIECES
        val bytes = (downloadRateBytesPerSec * URGENT_SECONDS).coerceAtMost(URGENT_BYTES)
        return (bytes / pieceLength).toInt().coerceIn(MIN_URGENT_PIECES, MAX_URGENT_PIECES)
    }

    const val URGENT_SECONDS = 2L

    private const val MIN_URGENT_PIECES = 2
    private const val MAX_URGENT_PIECES = 16

    /**
     * Deadline (ms) for the [index]th piece of a list the player waits for (start-up pieces, or the next pieces after
     * the read position). The first ones are wanted at once; libtorrent then asks several peers for the blocks of the
     * same piece in parallel ("time-critical" mode), which is what gets the first frame on screen quickly.
     */
    fun deadlineMs(index: Int): Int = index * 40

    /**
     * Whether the swarm looks too slow to play [bitrate] smoothly: after a short grace period, the download rate
     * stays under the rate playback needs (or, without a known bitrate, under 300 KB/s, which is too slow for
     * any 720p release).
     */
    fun looksSlow(elapsedMs: Long, downloadRateBytesPerSec: Long, bitrateBytesPerSec: Long?, graceMs: Long = 12_000): Boolean {
        if (elapsedMs < graceMs) return false
        val needed = bitrateBytesPerSec?.takeIf { it > 0 } ?: (300L shl 10)
        return downloadRateBytesPerSec < needed
    }
}
