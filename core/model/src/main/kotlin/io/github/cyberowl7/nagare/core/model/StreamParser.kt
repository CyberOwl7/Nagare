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

    // Compiled once: an episode's stream list is hundreds of streams, each parsed with all of these.
    // Resolutions need their "p" (or a width): a bare 1080 or 720 is as likely an episode number or a seeder count.
    private val qualityPatterns = listOf(
        Quality.P2160 to Regex("""\b(2160p|4k|uhd|\d{3,4}x2160)\b"""),
        Quality.P1440 to Regex("""\b(1440p|\d{3,4}x1440)\b"""),
        Quality.P1080 to Regex("""\b(1080[pi]|\d{3,4}x1080)\b"""),
        Quality.P720 to Regex("""\b(720p|\d{3,4}x720)\b"""),
        Quality.P576 to Regex("""\b(576p|\d{3,4}x576)\b"""),
        Quality.P480 to Regex("""\b(480p|\d{3,4}x480)\b"""),
        Quality.P360 to Regex("""\b(360p|\d{3,4}x360)\b"""),
    )
    private val tagPatterns = listOf(
        StreamTag.HEVC to Regex("""\b(hevc|x265|h\.?265)\b"""),
        StreamTag.AV1 to Regex("""\bav1\b"""),
        StreamTag.TEN_BIT to Regex("""\b(10.?bit|hi10p?)\b"""),
        StreamTag.HDR to Regex("""\bhdr(10\+?)?\b"""),
        StreamTag.DOLBY_VISION to Regex("""\b(dv|dovi|dolby.?vision)\b"""),
        StreamTag.DUAL_AUDIO to Regex("""dual.?audio"""),
        StreamTag.MULTI_SUBS to Regex("""multi.?subs?"""),
        StreamTag.DUBBED to Regex("""\bdub(bed)?\b"""),
        StreamTag.BLURAY to Regex("""\b(bd|bluray|blu-ray|bdrip|bdremux)\b"""),
        StreamTag.WEB to Regex("""\bweb(-?dl|-?rip)?\b"""),
    )
    private val cachedRegex = Regex("""\[[A-Z]{2,3}(\+|⚡)]""")
    private val batchWordRegex = Regex("""\b(batch|complete)\b""")
    private val seasonRegex = Regex("""\b(season|s\d{1,2}(?!e\d))\b""")
    private val rangeRegex = Regex("""\b(\d{1,4})\s?[-~]\s?(\d{1,4})\b""")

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
        // Addons put the resolution in the name; otherwise the torrent and file names (not the stats line) tell.
        val quality = parseQuality(name).takeIf { it != Quality.UNKNOWN }
            ?: parseQuality((contentLines + listOfNotNull(filenameHint)).joinToString("\n"))
        return Parsed(
            quality = quality,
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
        return qualityPatterns.firstOrNull { (_, regex) -> regex.containsMatchIn(t) }?.first ?: Quality.UNKNOWN
    }

    fun parseTags(text: String, isCached: Boolean = false): Set<StreamTag> {
        val t = text.lowercase()
        val tags = tagPatterns.filter { (_, regex) -> regex.containsMatchIn(t) }.mapTo(mutableSetOf()) { it.first }
        if (isCached) tags += StreamTag.CACHED
        return tags
    }

    /** Debrid-enabled addons mark instantly available streams like "[RD+]" or "[TB⚡]". */
    fun isCached(name: String): Boolean = cachedRegex.containsMatchIn(name)

    fun parseReleaseGroup(fileOrTorrentName: String?): String? {
        if (fileOrTorrentName.isNullOrBlank()) return null
        val base = fileOrTorrentName.substringAfterLast('/')
        groupRegex.find(base)?.let { return it.groupValues[1].trim() }
        return trailingGroupRegex.find(base)?.groupValues?.get(1)
    }

    /** A comma with one or two digits after it ends the number: a decimal comma ("1,45 GB"), not a thousands one. */
    private val decimalComma = Regex("""[\d.]*,\d{1,2}""")

    fun parseSize(number: String, unit: String): Long? {
        val plain = if (decimalComma.matches(number)) number.replace(".", "").replace(',', '.') else number.replace(",", "")
        val value = plain.toDoubleOrNull() ?: return null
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
        if (batchWordRegex.containsMatchIn(t)) return true
        // An episode range: increasing, and padded alike ("01-12", "01 ~ 24") or written tight ("1-12"). Not a
        // title's number before the episode ("Mob Psycho 100 - 05", "Season 2 - 05") or a date ("2024-10-05").
        val range = rangeRegex.findAll(t).any { m ->
            val (from, to) = m.destructured
            from.toInt() < to.toInt() && (from.length == to.length || m.value.none(Char::isWhitespace))
        }
        if (range) return true
        // "Season 2" and "S01" also name single episodes ("Show Season 2 - 05"): only a batch without an episode.
        return seasonRegex.containsMatchIn(t) && EpisodeNumberParser.parse(torrentName) == null
    }
}
