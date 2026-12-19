package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.MkvChapters
import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.await
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads a video's chapters over HTTP with small ranged reads (the start of the file, then the Chapters element),
 * so it works on a torrent stream that is still downloading and on remote links alike. Matroska only.
 */
class ChapterReader(private val http: OkHttpClient) {
    suspend fun read(url: String, headers: Map<String, String> = emptyMap()): List<Chapter> {
        val head = range(url, headers, 0, MkvChapters.HEAD_BYTES)
        return when (val location = MkvChapters.locate(head)) {
            is MkvChapters.Location.Found -> location.chapters
            MkvChapters.Location.None -> emptyList()
            is MkvChapters.Location.At -> {
                val first = range(url, headers, location.offset, FIRST_READ)
                val size = MkvChapters.elementSize(first) ?: return emptyList()
                val whole = if (size <= first.size) first else range(url, headers, location.offset, size.coerceAtMost(MAX_CHAPTERS_BYTES).toInt())
                MkvChapters.parse(whole)
            }
        }
    }

    /** Up to [length] bytes from [offset]; fewer when the file ends first. */
    private suspend fun range(url: String, headers: Map<String, String>, offset: Long, length: Int): ByteArray {
        val request = Request.Builder().url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .header("Range", "bytes=$offset-${offset + length - 1}")
            .build()
        return http.newCall(request).await { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "Range read failed: ${response.code}")
            val source = response.body.source()
            // A server that ignores Range sends the whole file from the start: skipping to a chapter list near the
            // end would download most of the episode just for its chapters, so there are none.
            if (response.code == 200 && offset > 0) return@await ByteArray(0)
            val buffer = okio.Buffer()
            while (buffer.size < length) {
                if (source.read(buffer, (length - buffer.size).coerceAtMost(64 * 1024)) == -1L) break
            }
            buffer.readByteArray(minOf(buffer.size, length.toLong()))
        }
    }

    private companion object {
        const val FIRST_READ = 64 * 1024
        const val MAX_CHAPTERS_BYTES = 4L shl 20
    }
}
