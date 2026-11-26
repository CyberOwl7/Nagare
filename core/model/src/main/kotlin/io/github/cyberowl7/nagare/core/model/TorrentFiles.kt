package io.github.cyberowl7.nagare.core.model

/** A file inside a torrent. [index] is the torrent's file index. */
data class TorrentFile(val index: Int, val path: String, val size: Long) {
    val name: String get() = path.substringAfterLast('/')
    val isVideo: Boolean get() = name.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS

    companion object {
        val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "m4v", "avi", "webm", "mov", "ts", "m2ts", "wmv", "flv")
    }
}

/**
 * Chooses which file of a torrent to play.
 *
 * Order: the addon's file index, then an exact file-name match, then the file whose parsed episode number matches
 * (for batch torrents), then the largest video. Extras such as creditless openings, previews and samples are never
 * picked by episode number.
 */
object TorrentFileSelector {
    private val extrasRegex =
        Regex("""\b(nc(op|ed)\d*|creditless|preview|trailer|sample|menu|pv\d*|cm\d*|extras?|bonus|specials?)\b""", RegexOption.IGNORE_CASE)

    fun select(files: List<TorrentFile>, fileIdx: Int?, fileNameHint: String?, episode: Int?): TorrentFile? {
        val videos = files.filter { it.isVideo }
        if (fileIdx != null) files.firstOrNull { it.index == fileIdx }?.let { return it }
        if (!fileNameHint.isNullOrBlank()) {
            videos.firstOrNull { it.name.equals(fileNameHint, ignoreCase = true) }?.let { return it }
        }
        if (episode != null) {
            // Not the torrent's own folder: "Show (Season 1 + OVA + Specials)" would make every file an extra.
            val candidates = videos.filterNot { extrasRegex.containsMatchIn(it.path.substringAfter('/', it.path)) }
                .filter { EpisodeNumberParser.parse(it.name) == episode }
            candidates.maxByOrNull { it.size }?.let { return it }
        }
        return videos.maxByOrNull { it.size } ?: files.maxByOrNull { it.size }
    }
}

/** Parses the episode number out of typical anime release file names. */
object EpisodeNumberParser {
    private val patterns = listOf(
        // Show S01E05 / s1e5
        Regex("""\bS\d{1,2}\s?E(\d{1,4})\b""", RegexOption.IGNORE_CASE),
        // Show - 05 [1080p] / Show - 05v2 / Show - 1084, but not a recap such as Show - 05.5
        Regex("""\s-\s(\d{1,4})(?:v\d)?(?=[\s\[(_]|\.(?!\d)|$)"""),
        // Show E05 / Ep05 / Episode 5
        Regex("""\b(?:E|Ep|Episode)\.?\s?(\d{1,4})\b""", RegexOption.IGNORE_CASE),
        // [05] or (05)
        Regex("""[\[(](\d{1,4})(?:v\d)?[])]"""),
        // Show_05_ or Show.05.
        Regex("""[_.\s](\d{2,4})(?:v\d)?(?:[_\s]|\.(?!\d))"""),
    )
    private val noise = Regex("""\b(19|20)\d{2}\b|\b\d{3,4}p\b|\bx26[45]\b|\b10.?bit\b|\b[hx]\.?26[45]\b|\b(?:aac|flac|opus|ddp?)\s?\d\.\d\b""", RegexOption.IGNORE_CASE)

    fun parse(fileName: String): Int? {
        val base = fileName.substringBeforeLast('.').replace(noise, " ")
        for (p in patterns) {
            val n = p.find(base)?.groupValues?.get(1)?.toIntOrNull()
            if (n != null) return n
        }
        return null
    }
}
