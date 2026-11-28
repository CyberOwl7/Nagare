package io.github.cyberowl7.nagare.core.model

import kotlinx.serialization.Serializable
import kotlin.math.pow
import kotlin.math.roundToInt

enum class NetworkKind { WIFI, MOBILE, ETHERNET, VPN, OTHER }

/** One measurement of a network's speed, in bytes per second. */
@Serializable
data class SpeedSample(
    val atMs: Long,
    val source: Source,
    val downBytesPerSec: Long,
    /** 0 = not measured. */
    val upBytesPerSec: Long = 0,
    /** For a stream: the swarm's seeders and leechers as the trackers report them, when known. */
    val seeders: Int? = null,
    val leechers: Int? = null,
    /** The download reached this network's own limit, so the line may be faster. */
    val capped: Boolean = false,
) {
    /**
     * TEST: a speed test against a CDN, which measures the line itself. STREAM: the best a torrent stream reached,
     * which also depends on its swarm, so it's a lower bound for the line.
     */
    enum class Source { TEST, STREAM }
}

/** What Nagare knows about one network (a Wi-Fi network, a carrier's mobile data), and its own rate limits. */
@Serializable
data class NetworkProfile(
    val id: String,
    val kind: NetworkKind,
    val name: String,
    /** The user named it; a new automatic name doesn't replace theirs. */
    val named: Boolean = false,
    val metered: Boolean = false,
    /** Newest last, at most [NetworkSpeeds.MAX_SAMPLES]. */
    val samples: List<SpeedSample> = emptyList(),
    /** KiB/s for torrents on this network; null = no limit of its own (the global upload limit applies). */
    val downloadLimitKiBps: Int? = null,
    val uploadLimitKiBps: Int? = null,
    val lastSeenMs: Long = 0,
)

/** A network's speed as far as it's known, in bytes per second. */
data class Capacity(val downBytesPerSec: Long?, val upBytesPerSec: Long?, val basis: Basis) {
    /**
     * TEST: from speed tests. STREAMS: the best streams reached (the line is at least this fast). SYSTEM: Android's
     * rough estimate for the link. NONE: nothing known.
     */
    enum class Basis { TEST, STREAMS, SYSTEM, NONE }
}

/** How a torrent stream is expected to play on the current network. */
data class StreamOutlook(
    val verdict: Verdict,
    /** Expected download rate, bytes per second; null when the swarm's size is unknown. */
    val expectedBytesPerSec: Long?,
    /** The rate playback needs, bytes per second. */
    val neededBytesPerSec: Long,
) {
    enum class Verdict(val label: String) {
        SMOOTH("Smooth"),
        GOOD("Should play"),
        MAY_BUFFER("May buffer"),
        TOO_SLOW("Too slow"),
        DEAD("No seeders"),
        UNKNOWN("Unknown"),
    }
}

/** Download and upload limits suggested for a network (KiB/s, 0 = unlimited), and why. */
data class LimitSuggestion(val downloadKiBps: Int, val uploadKiBps: Int, val reasons: List<String>)

/**
 * Estimates from measured network speeds: the network's capacity, how fast a swarm of a given size delivers, how a
 * stream will play, and which rate limits suit the network.
 */
object NetworkSpeeds {
    const val MAX_SAMPLES = 30

    /** Speed tests older than this no longer describe the line (a new plan, a moved router). */
    const val TEST_MAX_AGE_MS = 60L * 24 * 60 * 60 * 1000

    /**
     * Swarm model: a swarm with s seeders delivers about k × s^[SWARM_EXPONENT] bytes per second, with diminishing
     * returns (each seeder also serves others). [DEFAULT_SEED_FACTOR] (k) gives about 0.3 MB/s from one seeder,
     * 1.5 MB/s from 10, 7.5 MB/s from 100 and 37 MB/s from 1000; it's replaced by what streams reached on the network.
     */
    const val SWARM_EXPONENT = 0.7
    const val DEFAULT_SEED_FACTOR = 300L * 1024

    /** Leechers upload too, though less than seeders: each counts as this fraction of a seeder. */
    const val LEECHER_WEIGHT = 0.25

    /** Adds [sample] to [profile], keeping the newest [MAX_SAMPLES]. */
    fun record(profile: NetworkProfile, sample: SpeedSample): NetworkProfile =
        profile.copy(samples = (profile.samples + sample).takeLast(MAX_SAMPLES))

    /**
     * The network's capacity: the median of the last three speed tests (younger than [TEST_MAX_AGE_MS]); else the
     * best uncapped stream; else [systemDownBytesPerSec], Android's estimate for the link.
     */
    fun capacity(profile: NetworkProfile, nowMs: Long, systemDownBytesPerSec: Long? = null, systemUpBytesPerSec: Long? = null): Capacity {
        val tests = profile.samples.filter { it.source == SpeedSample.Source.TEST && nowMs - it.atMs <= TEST_MAX_AGE_MS }.takeLast(3)
        val streams = profile.samples.filter { it.source == SpeedSample.Source.STREAM }
        val bestStreamDown = streams.maxOfOrNull { it.downBytesPerSec }?.takeIf { it > 0 }
        val bestStreamUp = streams.maxOfOrNull { it.upBytesPerSec }?.takeIf { it > 0 }
        if (tests.isNotEmpty()) {
            // A stream that beat the tests shows the line is faster than they measured.
            val down = maxOf(median(tests.map { it.downBytesPerSec }), bestStreamDown ?: 0)
            val up = median(tests.map { it.upBytesPerSec }).takeIf { it > 0 } ?: bestStreamUp
            return Capacity(down, up, Capacity.Basis.TEST)
        }
        if (bestStreamDown != null) return Capacity(bestStreamDown, bestStreamUp, Capacity.Basis.STREAMS)
        if (systemDownBytesPerSec != null && systemDownBytesPerSec > 0) {
            return Capacity(systemDownBytesPerSec, systemUpBytesPerSec?.takeIf { it > 0 }, Capacity.Basis.SYSTEM)
        }
        return Capacity(null, null, Capacity.Basis.NONE)
    }

    /** Seeders plus leechers weighted by [LEECHER_WEIGHT]. */
    fun effectiveSeeders(seeders: Int, leechers: Int?): Double = seeders + LEECHER_WEIGHT * (leechers ?: 0)

    /**
     * k of the swarm model, learned from the streams played on this network: streams that reached the network's own
     * limit, or most of its capacity, tell more about the line than the swarm and are left out. Blended with
     * [DEFAULT_SEED_FACTOR] while there are fewer than three streams to go by.
     */
    fun seedFactor(profile: NetworkProfile, capacityDown: Long?): Long {
        val learned = profile.samples
            .filter { it.source == SpeedSample.Source.STREAM && !it.capped && (it.seeders ?: 0) > 0 && it.downBytesPerSec > 0 }
            .filter { capacityDown == null || it.downBytesPerSec < capacityDown * 0.8 }
            .map { it.downBytesPerSec / effectiveSeeders(it.seeders!!, it.leechers).pow(SWARM_EXPONENT) }
        if (learned.isEmpty()) return DEFAULT_SEED_FACTOR
        val median = median(learned.map { it.toLong() })
        val n = learned.size.coerceAtMost(3)
        val blended = (median * n + DEFAULT_SEED_FACTOR * (3 - n)) / 3
        return blended.coerceIn(MIN_SEED_FACTOR, MAX_SEED_FACTOR)
    }

    /** What a swarm of [seeders] (and [leechers]) is expected to deliver, bytes per second. */
    fun swarmRate(seeders: Int, leechers: Int?, seedFactor: Long): Long =
        (seedFactor * effectiveSeeders(seeders, leechers).pow(SWARM_EXPONENT)).toLong()

    /**
     * The rate playback needs: the file's size over the episode's length when both are known, else a typical bitrate
     * for [quality] (anime encodes: about 6 Mbit/s at 1080p).
     */
    fun neededRate(sizeBytes: Long?, durationSec: Int?, quality: Quality): Long {
        if (sizeBytes != null && sizeBytes > 0 && durationSec != null && durationSec > 0) return sizeBytes / durationSec
        return when {
            quality.height >= 2160 -> 3_000_000L
            quality.height >= 1440 -> 1_500_000L
            quality.height >= 1080 -> 750_000L
            quality.height >= 720 -> 400_000L
            quality.height > 0 -> 200_000L
            else -> 750_000L
        }
    }

    /**
     * How a torrent with [seeders] (and [leechers], when known) of [sizeBytes] for a [durationSec] episode will play:
     * the expected rate is the swarm's, capped by the network's capacity and its download limit, against the rate
     * playback needs. Twice the need or more is smooth (seeks fill quickly too), 1.25× plays, from 0.9× it may buffer.
     */
    fun outlook(
        seeders: Int?,
        leechers: Int?,
        sizeBytes: Long?,
        durationSec: Int?,
        quality: Quality,
        capacity: Capacity,
        seedFactor: Long,
        downloadLimitKiBps: Int? = null,
    ): StreamOutlook {
        val needed = neededRate(sizeBytes, durationSec, quality)
        if (seeders == 0 && (leechers ?: 0) == 0) return StreamOutlook(StreamOutlook.Verdict.DEAD, 0, needed)
        val swarm = seeders?.let { swarmRate(it, leechers, seedFactor) }
        // Some of the line goes to protocol overhead and other traffic.
        val line = capacity.downBytesPerSec?.let { (it * 0.9).toLong() }
        val limit = downloadLimitKiBps?.takeIf { it > 0 }?.let { it * 1024L }
        val expected = listOfNotNull(swarm, line, limit).minOrNull()
            ?: return StreamOutlook(StreamOutlook.Verdict.UNKNOWN, null, needed)
        if (swarm == null && limit == null) {
            // Only the line is known: it can rule a stream out, not in.
            val verdict = if (expected < needed * 0.9) StreamOutlook.Verdict.TOO_SLOW else StreamOutlook.Verdict.UNKNOWN
            return StreamOutlook(verdict, null, needed)
        }
        return StreamOutlook(verdictFor(expected.toDouble() / needed), expected, needed)
    }

    private fun verdictFor(ratio: Double) = when {
        ratio >= 2.0 -> StreamOutlook.Verdict.SMOOTH
        ratio >= 1.25 -> StreamOutlook.Verdict.GOOD
        ratio >= 0.9 -> StreamOutlook.Verdict.MAY_BUFFER
        else -> StreamOutlook.Verdict.TOO_SLOW
    }

    /**
     * Fewest seeders for a smooth stream of [quality] on this network (twice the rate it needs), or null when the
     * network itself is too slow for that (or its download limit is).
     */
    fun seedersForSmooth(quality: Quality, capacity: Capacity, seedFactor: Long, downloadLimitKiBps: Int? = null): Int? {
        val target = 2.0 * neededRate(null, null, quality)
        val line = capacity.downBytesPerSec?.let { it * 0.9 }
        val limit = downloadLimitKiBps?.takeIf { it > 0 }?.let { it * 1024.0 }
        if ((line != null && line < target) || (limit != null && limit < target)) return null
        return (target / seedFactor).pow(1 / SWARM_EXPONENT).let { kotlin.math.ceil(it).toInt() }.coerceAtLeast(1)
    }

    /**
     * Rate limits that suit a network:
     * - Upload: on mobile data a small cap (peers still trade with us, but upload counts towards the data plan);
     *   elsewhere 80% of the measured upload, which leaves room for the acknowledgements downloads need (a saturated
     *   upload slows downloads, most on asymmetric lines and busy Wi-Fi). Unlimited when upload is fast or unknown.
     * - Download: on metered networks twice what [maxQuality] needs, so stopping early wastes little prefetched data;
     *   elsewhere 85% of the measured capacity, so other devices and apps keep working, unless that's plenty anyway.
     */
    fun suggestLimits(profile: NetworkProfile, capacity: Capacity, maxQuality: Quality): LimitSuggestion {
        val reasons = mutableListOf<String>()
        val measured = capacity.basis == Capacity.Basis.TEST || capacity.basis == Capacity.Basis.STREAMS
        val up = when {
            profile.metered -> METERED_UPLOAD_KIBPS.also { reasons += "Upload kept low: it counts towards your data plan" }
            capacity.upBytesPerSec != null && measured && capacity.upBytesPerSec < FAST_BYTES_PER_SEC ->
                roundKiB(capacity.upBytesPerSec * 0.8).also {
                    reasons += "Upload at 80% of the measured ${formatRate(capacity.upBytesPerSec)}, so downloads aren't held back"
                }
            else -> 0
        }
        val down = when {
            profile.metered -> roundKiB(2.0 * neededRate(null, null, maxQuality)).also {
                reasons += "Download at twice what ${maxQuality.label} needs, so stopping early wastes little data"
            }
            capacity.downBytesPerSec != null && measured && capacity.downBytesPerSec < FAST_BYTES_PER_SEC ->
                roundKiB(capacity.downBytesPerSec * 0.85).also {
                    reasons += "Download at 85% of the measured ${formatRate(capacity.downBytesPerSec)}, leaving room for other devices"
                }
            else -> 0
        }
        if (reasons.isEmpty()) {
            reasons += if (measured) "Fast enough that limits wouldn't help" else "Test the speed for a suggestion"
        }
        return LimitSuggestion(down, up, reasons)
    }

    /** "12.3 MB/s", "850 KB/s". */
    fun formatRate(bytesPerSec: Long): String = when {
        bytesPerSec >= 1_000_000 -> "%.1f MB/s".format(bytesPerSec / 1_000_000.0)
        else -> "${(bytesPerSec / 1000.0).roundToInt()} KB/s"
    }

    private fun roundKiB(bytesPerSec: Double): Int {
        val kib = bytesPerSec / 1024
        val step = if (kib >= 1024) 256 else 16
        return ((kib / step).roundToInt() * step).coerceAtLeast(step)
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** Past this (about 400 Mbit/s) a limit only costs speed. */
    private const val FAST_BYTES_PER_SEC = 50_000_000L
    private const val METERED_UPLOAD_KIBPS = 64
    private const val MIN_SEED_FACTOR = 50L * 1024
    private const val MAX_SEED_FACTOR = 3L * 1024 * 1024
}

/** The list of known networks, as stored: at most [MAX_NETWORKS], the least recently seen dropped first. */
object NetworkProfiles {
    const val MAX_NETWORKS = 50

    /**
     * Notes that network [id] is in use: adds it, or refreshes its metered flag and its automatic name (a name the
     * user gave stays).
     */
    fun seen(list: List<NetworkProfile>, id: String, kind: NetworkKind, autoName: String, metered: Boolean, nowMs: Long): List<NetworkProfile> {
        val old = list.firstOrNull { it.id == id }
        val updated = old?.copy(name = if (old.named) old.name else autoName, metered = metered, lastSeenMs = nowMs)
            ?: NetworkProfile(id, kind, autoName, metered = metered, lastSeenMs = nowMs)
        return (list.filter { it.id != id } + updated).sortedByDescending { it.lastSeenMs }.take(MAX_NETWORKS)
    }

    /** Applies [change] to network [id], if it's known. */
    fun update(list: List<NetworkProfile>, id: String, change: (NetworkProfile) -> NetworkProfile): List<NetworkProfile> =
        list.map { if (it.id == id) change(it) else it }
}

/**
 * Network ids that need no permission. Android shows Wi-Fi names only to apps with precise location, so a Wi-Fi (or
 * Ethernet, or VPN) network is told apart by what its router hands out: the gateway, the IPv4 subnet, the DNS servers
 * and the search domain. Two networks with identical router defaults would share an id. Mobile data goes by the
 * carrier's network code (MCC+MNC).
 */
object NetworkIds {
    fun local(kind: NetworkKind, gateway: String?, subnet: String?, dns: List<String>, domains: String?): String {
        val key = listOf(gateway.orEmpty(), subnet.orEmpty(), dns.sorted().joinToString(","), domains.orEmpty().lowercase()).joinToString("|")
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return kind.name.lowercase() + ":" + digest.take(6).joinToString("") { "%02x".format(it) }
    }

    fun mobile(operatorCode: String?): String = "mobile:" + operatorCode?.takeIf { it.isNotBlank() }.orEmpty().ifEmpty { "unknown" }

    /** "Wi-Fi · fritz.box", "Wi-Fi · 192.168.1.1", "Mobile data · Vodafone". */
    fun defaultName(kind: NetworkKind, detail: String?): String {
        val base = when (kind) {
            NetworkKind.WIFI -> "Wi-Fi"
            NetworkKind.MOBILE -> "Mobile data"
            NetworkKind.ETHERNET -> "Ethernet"
            NetworkKind.VPN -> "VPN"
            NetworkKind.OTHER -> "Network"
        }
        return detail?.takeIf { it.isNotBlank() }?.let { "$base · ${it.trim()}" } ?: base
    }
}

/** The best average over any [windowSeconds] consecutive one-second readings of a rate: what a stream sustained. */
class SustainedRate(private val windowSeconds: Int = 10) {
    private val window = ArrayDeque<Long>()
    private var sum = 0L

    /** Readings taken so far. */
    var count = 0
        private set

    /** Bytes per second; 0 until a full window was seen. */
    var best = 0L
        private set

    fun add(bytesPerSec: Long) {
        count++
        window.addLast(bytesPerSec)
        sum += bytesPerSec
        if (window.size > windowSeconds) sum -= window.removeFirst()
        if (window.size == windowSeconds) best = maxOf(best, sum / windowSeconds)
    }
}

/** What's known about the network in use, to judge streams by. */
data class NetworkOutlook(val profile: NetworkProfile?, val capacity: Capacity, val seedFactor: Long) {
    /** How [stream] would play on this network, for an episode of [durationSec]; null for direct links. */
    fun of(stream: Stream, durationSec: Int?): StreamOutlook? {
        if (stream.source !is StreamSource.Torrent) return null
        return NetworkSpeeds.outlook(stream.seeders, null, stream.sizeBytes, durationSec, stream.quality, capacity, seedFactor, profile?.downloadLimitKiBps)
    }

    companion object {
        /** For [profile] (null: an unknown network) at [nowMs], with Android's estimate for the link. */
        fun of(profile: NetworkProfile?, nowMs: Long, systemDownBytesPerSec: Long? = null, systemUpBytesPerSec: Long? = null): NetworkOutlook {
            val p = profile ?: NetworkProfile("", NetworkKind.OTHER, "")
            val capacity = NetworkSpeeds.capacity(p, nowMs, systemDownBytesPerSec, systemUpBytesPerSec)
            return NetworkOutlook(profile, capacity, NetworkSpeeds.seedFactor(p, capacity.downBytesPerSec))
        }
    }
}
