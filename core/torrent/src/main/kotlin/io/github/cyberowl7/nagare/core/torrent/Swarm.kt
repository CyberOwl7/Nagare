package io.github.cyberowl7.nagare.core.torrent

/**
 * How Nagare finds and feeds from peers. Kept apart from [TorrentEngine] so the numbers are unit-tested and
 * documented in one place.
 */
object Swarm {
    /**
     * Open trackers announced to alongside the ones the addon sent. Addons often send only one or two; more
     * trackers find more of the swarm in the first seconds, before DHT and peer exchange catch up. The anime
     * trackers (nyaa, moeking) are included: most anime releases start there.
     */
    val PUBLIC_TRACKERS = listOf(
        "http://nyaa.tracker.wf:7777/announce",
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

    /** DHT routers to bootstrap from; several, so one being down doesn't delay the first peers. */
    const val DHT_BOOTSTRAP_NODES =
        "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881," +
            "dht.transmissionbt.com:6881,router.bitcomet.com:6881,dht.aelitis.com:6881"

    /** Read-ahead floor: about 20 s of a high-bitrate 1080p episode, enough to start at once on a slow swarm. */
    const val MIN_READ_AHEAD_BYTES = 24L shl 20

    /** Ceiling: past this the extra deadlines only cost CPU; sequential download fetches the rest anyway. */
    const val MAX_READ_AHEAD_BYTES = 192L shl 20

    /** How many seconds of the current download rate to request urgently ahead of the read position. */
    const val READ_AHEAD_SECONDS = 15

    /**
     * Bytes to request with deadlines ahead of the read position: [READ_AHEAD_SECONDS] of the current rate, between
     * [MIN_READ_AHEAD_BYTES] and [MAX_READ_AHEAD_BYTES]. On a fast connection (Gigabit fibre fills 100+ MB/s) the
     * window grows so that the swarm is always busy with pieces playback will need soon.
     */
    fun readAheadBytes(downloadRateBytesPerSec: Long): Long =
        (downloadRateBytesPerSec * READ_AHEAD_SECONDS).coerceIn(MIN_READ_AHEAD_BYTES, MAX_READ_AHEAD_BYTES)

    /**
     * Pieces fetched first when a file opens: the first few megabytes (container header and the first seconds of
     * video, so playback starts at once) and the last two pieces (MKV cues and MP4 indexes often sit at the end,
     * and players read them before the first frame).
     */
    fun startupPieces(firstPiece: Int, lastPiece: Int, pieceLength: Int, headBytes: Long = 4L shl 20): List<Int> {
        if (lastPiece < firstPiece) return emptyList()
        val headCount = (headBytes / pieceLength.coerceAtLeast(1)).toInt().coerceIn(2, 32)
        val head = (firstPiece until firstPiece + headCount).filter { it <= lastPiece }
        val tail = listOf(lastPiece - 1, lastPiece).filter { it >= firstPiece }
        return (head + tail).distinct()
    }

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
