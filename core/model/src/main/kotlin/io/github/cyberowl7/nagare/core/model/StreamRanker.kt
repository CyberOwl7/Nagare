package io.github.cyberowl7.nagare.core.model

/** User preferences that steer which streams are listed first. */
data class StreamPreferences(
    /** Streams above this resolution are ranked after the rest (saves data and battery on phones). */
    val maxQuality: Quality = Quality.P1080,
    val preferDualAudio: Boolean = false,
    val avoidHevc: Boolean = false,
    /** Release groups to rank first, in order (e.g. "SubsPlease", "Erai-raws"). */
    val preferredGroups: List<String> = emptyList(),
)

/**
 * Orders streams best-first: cached/direct links (instant start), then quality at or below the preferred maximum
 * (closest first), then torrent health. Streams with no seeders go last. Duplicates (same torrent file, or same
 * URL) from several addons are collapsed.
 */
object StreamRanker {
    fun rank(streams: List<Stream>, prefs: StreamPreferences = StreamPreferences()): List<Stream> =
        streams
            .distinctBy { it.key }
            .sortedWith(
                compareByDescending<Stream> { it.isInstant() }
                    .thenBy { if (it.isDead()) 1 else 0 }
                    .thenBy { groupRank(it, prefs) }
                    .thenBy { qualityRank(it.quality, prefs.maxQuality) }
                    .thenBy { if (prefs.preferDualAudio && StreamTag.DUAL_AUDIO !in it.tags) 1 else 0 }
                    .thenBy { if (prefs.avoidHevc && StreamTag.HEVC in it.tags) 1 else 0 }
                    .thenByDescending { it.seeders ?: -1 }
                    .thenBy { it.sizeBytes ?: Long.MAX_VALUE },
            )

    /**
     * The stream to start without asking: the one used last time for this episode when it's still listed, else the
     * best-ranked one that isn't a dead torrent. With [bingeGroup], a live stream of that release (the one the
     * episode before played from) goes before both. [ranked] must already be in [rank] order.
     */
    fun pickBest(
        ranked: List<Stream>, lastKey: String? = null, exclude: Set<String> = emptySet(), bingeGroup: String? = null,
    ): Stream? {
        val candidates = ranked.filter { it.key !in exclude }
        return candidates.firstOrNull { bingeGroup != null && it.bingeGroup == bingeGroup && !it.isDead() }
            ?: candidates.firstOrNull { lastKey != null && it.key == lastKey }
            ?: candidates.firstOrNull { !it.isDead() }
            ?: candidates.firstOrNull()
    }

    /**
     * Whether [streams] already hold the one [pickBest] prefers to any other (the release of [bingeGroup], else the one
     * played last time), so that more streams wouldn't change its pick.
     */
    fun hasFavourite(streams: List<Stream>, lastKey: String?, bingeGroup: String?): Boolean =
        if (bingeGroup != null) streams.any { it.bingeGroup == bingeGroup && !it.isDead() } else lastKey != null && streams.any { it.key == lastKey }

    private fun Stream.isDead() = source is StreamSource.Torrent && seeders == 0

    private fun groupRank(stream: Stream, prefs: StreamPreferences): Int {
        if (prefs.preferredGroups.isEmpty()) return 0
        val group = stream.releaseGroup ?: return prefs.preferredGroups.size
        val i = prefs.preferredGroups.indexOfFirst { it.equals(group, ignoreCase = true) }
        return if (i >= 0) i else prefs.preferredGroups.size
    }

    /** 0 is best: the highest resolution not above [max]; anything above [max] ranks after; unknown last. */
    internal fun qualityRank(quality: Quality, max: Quality): Int = when {
        quality == Quality.UNKNOWN -> UNKNOWN_RANK
        quality.height <= max.height -> max.height - quality.height
        // Past every in-range height (at most 2160 apart), so a 1440p stream never beats a 480p one under a 1080p cap.
        else -> ABOVE_MAX_RANK + (quality.height - max.height)
    }

    private const val ABOVE_MAX_RANK = 10_000
    private const val UNKNOWN_RANK = 20_000
}

/** Whether it plays without waiting for peers: a direct link, or a torrent its addon has cached. */
internal fun Stream.isInstant() = source is StreamSource.Http || StreamTag.CACHED in tags
