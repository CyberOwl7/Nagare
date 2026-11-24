package io.github.cyberowl7.nagare.core.model

/**
 * Extracts structured info from the free-form `name`/`title`/`description` texts addons return.
 *
 * Torrentio, Comet, MediaFusion and most forks use the same conventions: the resolution in `name`
 * ("Torrentio\n1080p"), and in `title` the torrent name, the file name, then a stats line like
 * "👤 54 💾 1.45 GB ⚙️ NyaaSi".
 */
object StreamParser {
    private val seedersRegex = Regex("""👤\s*(\d+)""")
    private val sizeRegex = Regex("""💾\s*([\d.,]+)\s*([KMGT]i?B)""", RegexOption.IGNORE_CASE)
    private val providerRegex = Regex("""⚙️?\s*([^\n👤💾]+)""")
    private val groupRegex = Regex("""^\s*\[([^\]]{1,40})]""")
    private val trailingGroupRegex = Regex("""-([A-Za-z0-9]{2,20})(?:\.[a-z0-9]{2,4})?$""")
    private val statsLineMarkers = listOf("👤", "💾", "⚙")

    data class Parsed(
        val quality: Quality,
        val seeders: Int?,
        val sizeBytes: Long?,
        val provider: String?,
        val releaseGroup: String?,
        val torrentName: String?,
        val fileName: String?,
        val tags: Set<StreamTag>,
    )

    fun parse(name: String, title: String, filenameHint: String? = null): Parsed {
        val text = "$name\n$title"
        val lines = title.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val contentLines = lines.takeWhile { line -> statsLineMarkers.none { line.contains(it) } }
        val torrentName = contentLines.firstOrNull()
        val fileName = filenameHint?.takeIf { it.isNotBlank() } ?: contentLines.getOrNull(1)
        val tags = parseTags(text, isCached = isCached(name))
        val batch = fileName != null && torrentName != null && fileName != torrentName &&
            looksLikeBatch(torrentName)
        return Parsed(
            quality = parseQuality(text),
            seeders = seedersRegex.find(text)?.groupValues?.get(1)?.toIntOrNull(),
            sizeBytes = sizeRegex.find(text)?.let { parseSize(it.groupValues[1], it.groupValues[2]) },
            provider = providerRegex.find(title)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() },
            releaseGroup = parseReleaseGroup(fileName) ?: parseReleaseGroup(torrentName),
            torrentName = torrentName,
            fileName = fileName,
            tags = if (batch) tags + StreamTag.BATCH else tags,
        )
    }

    fun parseQuality(text: String): Quality {
        val t = text.lowercase()
        return when {
            Regex("""\b(2160p|4k|uhd)\b""").containsMatchIn(t) -> Quality.P2160
            "1440p" in t -> Quality.P1440
            Regex("""\b1080[pi]?\b""").containsMatchIn(t) -> Quality.P1080
            Regex("""\b720p?\b""").containsMatchIn(t) -> Quality.P720
            "576p" in t -> Quality.P576
            Regex("""\b480p?\b""").containsMatchIn(t) -> Quality.P480
            "360p" in t -> Quality.P360
            else -> Quality.UNKNOWN
        }
    }

    fun parseTags(text: String, isCached: Boolean = false): Set<StreamTag> {
        val t = text.lowercase()
        val tags = mutableSetOf<StreamTag>()
        if (Regex("""\b(hevc|x265|h\.?265)\b""").containsMatchIn(t)) tags += StreamTag.HEVC
        if (Regex("""\bav1\b""").containsMatchIn(t)) tags += StreamTag.AV1
        if (Regex("""\b(10.?bit|hi10p?)\b""").containsMatchIn(t)) tags += StreamTag.TEN_BIT
        if (Regex("""\bhdr(10\+?)?\b""").containsMatchIn(t)) tags += StreamTag.HDR
        if (Regex("""\b(dv|dovi|dolby.?vision)\b""").containsMatchIn(t)) tags += StreamTag.DOLBY_VISION
        if (Regex("""dual.?audio""").containsMatchIn(t)) tags += StreamTag.DUAL_AUDIO
        if (Regex("""multi.?subs?""").containsMatchIn(t)) tags += StreamTag.MULTI_SUBS
        if (Regex("""\bdub(bed)?\b""").containsMatchIn(t)) tags += StreamTag.DUBBED
        if (Regex("""\b(bd|bluray|blu-ray|bdrip|bdremux)\b""").containsMatchIn(t)) tags += StreamTag.BLURAY
        if (Regex("""\bweb(-?dl|-?rip)?\b""").containsMatchIn(t)) tags += StreamTag.WEB
        if (isCached) tags += StreamTag.CACHED
        return tags
    }

    /** Debrid-enabled addons mark instantly available streams like "[RD+]" or "[TB⚡]". */
    fun isCached(name: String): Boolean = Regex("""\[[A-Z]{2,3}(\+|⚡)]""").containsMatchIn(name)

    fun parseReleaseGroup(fileOrTorrentName: String?): String? {
        if (fileOrTorrentName.isNullOrBlank()) return null
        val base = fileOrTorrentName.substringAfterLast('/')
        groupRegex.find(base)?.let { return it.groupValues[1].trim() }
        return trailingGroupRegex.find(base)?.groupValues?.get(1)
    }

    fun parseSize(number: String, unit: String): Long? {
        val value = number.replace(",", "").toDoubleOrNull() ?: return null
        val multiplier = when (unit.uppercase().replace("I", "")) {
            "KB" -> 1L shl 10
            "MB" -> 1L shl 20
            "GB" -> 1L shl 30
            "TB" -> 1L shl 40
            else -> return null
        }
        return (value * multiplier).toLong()
    }

    private fun looksLikeBatch(torrentName: String): Boolean {
        val t = torrentName.lowercase()
        return Regex("""\b(batch|complete|season|s\d{1,2}(?!e\d)|\d{1,4}\s?[-~]\s?\d{1,4})\b""").containsMatchIn(t)
    }
}
