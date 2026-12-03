package io.github.cyberowl7.nagare.core.torrent

import java.io.Closeable
import java.io.IOException

/** Random-access bytes served by [LocalStreamServer]. Reads may block until the data is available. */
interface RangeSource : Closeable {
    val length: Long
    val mimeType: String
    val fileName: String

    /**
     * Reads up to [length] bytes at [position] into [buffer], blocking until at least one byte is available.
     * Returns the number of bytes read, or -1 at the end. Throws [IOException] when closed, on timeout, or once
     * [cancelled] (asked while waiting) says the reader went away.
     */
    @Throws(IOException::class)
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean = { false }): Int

    /**
     * Like [read], for a side reader (chapters, say) reading the same file as the player: it mustn't move the read
     * position the source fetches around.
     */
    @Throws(IOException::class)
    fun peek(position: Long, buffer: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean = { false }): Int =
        read(position, buffer, offset, length, cancelled)

    companion object {
        fun mimeTypeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "ts", "m2ts" -> "video/mp2t"
            "wmv" -> "video/x-ms-wmv"
            "flv" -> "video/x-flv"
            else -> "application/octet-stream"
        }
    }
}
