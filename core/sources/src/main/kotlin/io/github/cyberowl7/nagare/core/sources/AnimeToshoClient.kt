package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.EpisodeNumberParser
import io.github.cyberowl7.nagare.core.model.SubtitleText
import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import io.github.cyberowl7.nagare.core.net.bool
import io.github.cyberowl7.nagare.core.net.getString
import io.github.cyberowl7.nagare.core.net.int
import io.github.cyberowl7.nagare.core.net.obj
import io.github.cyberowl7.nagare.core.net.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** A release of an episode that AnimeTosho knows, fansubs included. */
data class SubtitleRelease(val id: Int, val title: String, val infoHash: String?, val fileCount: Int, val recommended: Boolean)

/** A subtitle track taken out of a release's video file. */
data class SubtitleTrack(
    val release: SubtitleRelease,
    val fileName: String,
    /** As the file names it: "eng", "enm" (honorifics). */
    val language: String?,
    val label: String?,
    val forced: Boolean,
    val default: Boolean,
    val url: HttpUrl,
)

/**
 * AnimeTosho's feed (https://feed.animetosho.net): it takes the subtitle tracks out of nearly every anime release and
 * serves them one by one, so a fansub's translation can be read without downloading its video. Only subtitles are read
 * from it here, never its torrents.
 */
class AnimeToshoClient(
    private val http: OkHttpClient,
    private val feed: HttpUrl = "https://feed.animetosho.net/json".toHttpUrl(),
    private val storageHost: String = "storage.animetosho.net",
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The releases of the episode with AniDB id [anidbEpisodeId], newest first. */
    suspend fun releases(anidbEpisodeId: Int): List<SubtitleRelease> {
        val root = parse(http.getString(feed.newBuilder().addQueryParameter("eid", "$anidbEpisodeId").build()))
        return (root as? JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            SubtitleRelease(
                id = o.int("id") ?: return@mapNotNull null,
                title = o.string("title") ?: return@mapNotNull null,
                infoHash = o.string("info_hash")?.lowercase(),
                fileCount = o.int("num_files") ?: 1,
                recommended = o.bool("is_seadex") == true,
            )
        }
    }

    /** [release]'s text subtitles for [episode]; of a batch, only those of the file whose name says that number. */
    suspend fun tracks(release: SubtitleRelease, episode: Int): List<SubtitleTrack> {
        val url = feed.newBuilder().addQueryParameter("show", "torrent").addQueryParameter("id", "${release.id}").build()
        val files = ((parse(http.getString(url)) as? JsonObject)?.get("files") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return files.flatMap { file ->
            val name = file.string("filename").orEmpty()
            if (files.size > 1 && EpisodeNumberParser.parse(name.substringAfterLast('/')) != episode) return@flatMap emptyList()
            (file["attachments"] as? JsonArray).orEmpty().mapNotNull { a -> (a as? JsonObject)?.let { track(release, name, it) } }
        }
    }

    private fun track(release: SubtitleRelease, fileName: String, o: JsonObject): SubtitleTrack? {
        val info = o.obj("info") ?: return null
        if (o.string("type") != "subtitle" || info.string("format")?.uppercase() !in TEXT_FORMATS) return null
        // Its answer isn't a reason to fetch from anywhere else.
        val url = o.string("url")?.toHttpUrlOrNull()?.takeIf { it.host == storageHost && it.scheme == feed.scheme } ?: return null
        return SubtitleTrack(
            release, fileName, info.string("language_code"), info.string("name")?.takeIf { it.isNotBlank() },
            forced = info.bool("forced") == true, default = info.bool("default") == true, url = url,
        )
    }

    /** The subtitle file at [url] as it's served, for [unpack]. Refuses anything too big to be subtitles. */
    suspend fun download(url: HttpUrl): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return http.newCall(request).await { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} from ${url.host}")
            response.body.byteStream().readAtMost(MAX_PACKED_BYTES) ?: throw IOException("Too large to be subtitles")
        }
    }

    private fun parse(body: String): JsonElement =
        runCatching { json.parseToJsonElement(body) }.getOrElse { throw IOException("Bad answer from ${feed.host}", it) }

    companion object {
        private val TEXT_FORMATS = setOf("ASS", "SSA", "SRT", "SUBRIP", "VTT", "WEBVTT")
        private val XZ_MAGIC = byteArrayOf(0xFD.toByte(), '7'.code.toByte(), 'z'.code.toByte(), 'X'.code.toByte(), 'Z'.code.toByte(), 0)
        private const val MAX_PACKED_BYTES = 4 shl 20

        /** The most subtitle text to hold: the player's subtitle library takes several times that. */
        private const val MAX_BYTES = 4 shl 20

        /** Where reading a file that unpacks to more and more ends. */
        private const val MAX_READ_BYTES = 48L shl 20

        /** What unpacking may use, in KiB: a file can ask for gigabytes. */
        private const val XZ_MEMORY_KIB = 70 * 1024

        /**
         * The text of a subtitle file, xz-compressed or not. Past [maxBytes] (a fansub's animated signs can take 20 MB)
         * only the lines without a place in the picture are kept: the dialogue.
         */
        fun unpack(bytes: ByteArray, maxBytes: Int = MAX_BYTES): String {
            open(bytes).use { s -> s.readAtMost(maxBytes)?.let { return decode(it) } }
            val out = StringBuilder()
            var read = 0L
            open(bytes).bufferedReader().useLines { lines ->
                for (line in lines) {
                    read += line.length + 1
                    if (read > MAX_READ_BYTES) throw IOException("Too large to be subtitles")
                    if (SubtitleText.isPlaced(line)) continue
                    out.append(line).append('\n')
                    if (out.length > maxBytes) throw IOException("Too large to be subtitles")
                }
            }
            return out.toString().removePrefix("\uFEFF")
        }

        private fun open(bytes: ByteArray): InputStream {
            val packed = bytes.size > XZ_MAGIC.size && XZ_MAGIC.indices.all { bytes[it] == XZ_MAGIC[it] }
            val raw = ByteArrayInputStream(bytes)
            return if (packed) XZInputStream(raw, XZ_MEMORY_KIB) else raw
        }

        private fun decode(b: ByteArray): String = when {
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            else -> String(b, Charsets.UTF_8).removePrefix("\uFEFF")
        }

        /** Null when there's more than [max]. */
        private fun InputStream.readAtMost(max: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > max) return null
                out.write(buffer, 0, n)
            }
        }
    }
}
