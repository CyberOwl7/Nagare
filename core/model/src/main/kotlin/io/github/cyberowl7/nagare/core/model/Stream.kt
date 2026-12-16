package io.github.cyberowl7.nagare.core.model

/** Where a stream's bytes come from. */
sealed interface StreamSource {
    /** A torrent; [fileIdx] picks the file in multi-file torrents when the addon knows it. */
    data class Torrent(
        val infoHash: String,
        val fileIdx: Int? = null,
        val trackers: List<String> = emptyList(),
        val fileNameHint: String? = null,
    ) : StreamSource {
        /** [infoHash] as the engine names torrents (lowercase hex); null when it isn't a v1 hash the engine can open. */
        val validHash: String? get() = infoHash.lowercase().takeIf { StreamSource.isInfoHash(it) }

        fun magnetUri(displayName: String? = null): String = buildString {
            append("magnet:?xt=urn:btih:").append(infoHash.lowercase())
            if (!displayName.isNullOrBlank()) append("&dn=").append(urlEncode(displayName))
            trackers.forEach { append("&tr=").append(urlEncode(it)) }
        }
    }

    /** A direct HTTP(S) URL, e.g. a debrid link an addon resolved for you. */
    data class Http(val url: String, val headers: Map<String, String> = emptyMap()) : StreamSource

    companion object {
        private val INFO_HASH = Regex("[0-9a-fA-F]{40}")

        /** Whether [hash] is a v1 info hash in hex, the form the torrent engine takes (and names directories by). */
        fun isInfoHash(hash: String): Boolean = INFO_HASH.matches(hash)
    }
}

enum class Quality(val label: String, val height: Int) {
    P2160("4K", 2160),
    P1440("1440p", 1440),
    P1080("1080p", 1080),
    P720("720p", 720),
    P576("576p", 576),
    P480("480p", 480),
    P360("360p", 360),
    UNKNOWN("?", 0),
}

enum class StreamTag(val label: String) {
    HEVC("HEVC"),
    AV1("AV1"),
    TEN_BIT("10-bit"),
    HDR("HDR"),
    DOLBY_VISION("DV"),
    DUAL_AUDIO("Dual audio"),
    MULTI_SUBS("Multi subs"),
    DUBBED("Dub"),
    BATCH("Batch"),
    BLURAY("BD"),
    WEB("WEB"),
    CACHED("Cached"),
}

/** A subtitle file online, from an addon: with a stream, or from a subtitles addon (OpenSubtitles). */
data class SubtitleLink(
    val url: String,
    /** As the addon gives it: usually an ISO 639-2 code ("eng", "jpn"), sometimes a name. */
    val lang: String,
    /** The addon it came from. */
    val addonName: String,
) {
    /** The MIME type Media3 needs, from the URL's extension; SubRip when it has none (what subtitle addons serve). */
    val mimeType: String
        get() = when (url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
            "vtt" -> "text/vtt"
            "ass", "ssa" -> "text/x-ssa"
            "ttml", "dfxp", "xml" -> "application/ttml+xml"
            else -> "application/x-subrip"
        }
}

/** One playable option for an episode, as returned by an addon and parsed for display and ranking. */
data class Stream(
    val addonId: String,
    val addonName: String,
    val source: StreamSource,
    /** Raw texts from the addon, kept for display. */
    val name: String,
    val title: String,
    val quality: Quality = Quality.UNKNOWN,
    val seeders: Int? = null,
    val sizeBytes: Long? = null,
    val provider: String? = null,
    val releaseGroup: String? = null,
    val torrentName: String? = null,
    val fileName: String? = null,
    val tags: Set<StreamTag> = emptySet(),
    val bingeGroup: String? = null,
    /** Subtitle files the addon sent with this stream. */
    val subtitles: List<SubtitleLink> = emptyList(),
) {
    /** Stable identity used to remember the user's pick and to de-duplicate across addons. */
    val key: String
        get() = when (source) {
            is StreamSource.Torrent -> "bt:${source.infoHash.lowercase()}:${source.fileIdx ?: -1}"
            is StreamSource.Http -> "http:${source.url}"
        }

    /** The name shown for this stream in source lists: its file, else its torrent, else the first line of its title. */
    val label: String
        get() = fileName ?: torrentName ?: title.lineSequence().firstOrNull().orEmpty()
}

/** Percent-encodes [s] for a URL path or query, with spaces as `%20`. */
fun urlEncode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
