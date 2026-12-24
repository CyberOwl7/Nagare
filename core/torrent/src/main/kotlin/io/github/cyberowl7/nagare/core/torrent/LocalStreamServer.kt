package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.model.urlEncode
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Minimal HTTP/1.1 server on the loopback interface that serves registered [RangeSource]s with byte-range
 * support, so the in-app player and external players (VLC, mpv) can stream a torrent while it downloads.
 *
 * URLs carry an unguessable token; only GET and HEAD are supported.
 */
class LocalStreamServer(private val bindAddress: InetAddress = IPV4_LOOPBACK) {
    private val sources = ConcurrentHashMap<String, RangeSource>()
    private val random = SecureRandom()
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null

    @Volatile
    var port: Int = -1
        private set

    @Synchronized
    fun start() {
        if (server != null) return
        val socket = ServerSocket(0, 50, bindAddress)
        server = socket
        port = socket.localPort
        // A thread for each connection, and one that accepts them. Limited, as any app on the phone can connect.
        val executor = ThreadPoolExecutor(0, MAX_CONNECTIONS + 1, 60, TimeUnit.SECONDS, SynchronousQueue()) { r ->
            Thread(r, "nagare-http").apply { isDaemon = true }
        }
        pool = executor
        executor.execute {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    // Only stop() ends the loop; a transient failure (e.g. out of file descriptors) must not leave
                    // register() handing out URLs to a dead port.
                    if (socket.isClosed) break
                    try {
                        Thread.sleep(100)
                    } catch (_: InterruptedException) {
                        break // stop(): shutdownNow interrupts
                    }
                    continue
                }
                try {
                    executor.execute { handle(client) }
                } catch (_: RejectedExecutionException) { // too many, or stopped
                    runCatching { client.close() }
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        pool?.shutdownNow()
        pool = null
        port = -1
    }

    /** Registers [source] and returns its URL. */
    fun register(source: RangeSource): String {
        start()
        val token = ByteArray(16).also(random::nextBytes).toHexString()
        sources[token] = source
        val name = urlEncode(source.fileName)
        return "http://${urlHost(bindAddress)}:$port/stream/$token/$name"
    }

    fun unregister(url: String) {
        val token = url.substringAfter("/stream/").substringBefore('/')
        sources.remove(token)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 60_000
            val input = BufferedInputStream(s.getInputStream())
            val output = s.getOutputStream()
            try {
                val requestLine = readLine(input) ?: return
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    if (headers.size >= MAX_HEADERS) throw IOException("Too many headers")
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val parts = requestLine.split(' ')
                if (parts.size < 2) return respondStatus(output, 400, "Bad Request")
                val method = parts[0]
                if (method != "GET" && method != "HEAD") return respondStatus(output, 405, "Method Not Allowed")
                val path = parts[1].substringBefore('?')
                if (!path.startsWith("/stream/")) return respondStatus(output, 404, "Not Found")
                val token = path.removePrefix("/stream/").substringBefore('/')
                val source = sources[token] ?: return respondStatus(output, 404, "Not Found")
                val passive = headers[PASSIVE_HEADER.lowercase()] != null
                val waitUntil = headers[MAX_WAIT_HEADER.lowercase()]?.toLongOrNull()?.let { System.nanoTime() + it * 1_000_000 }
                serve(source, method == "HEAD", headers["range"], output, passive) {
                    waitUntil != null && System.nanoTime() - waitUntil >= 0 || clientGone(s, input)
                }
            } catch (e: SocketException) {
                // Client went away (seek, stop): normal.
                DebugLog.log("server") { "client gone: ${e.message}" }
            } catch (e: IOException) {
                DebugLog.log("server") { "request failed: ${e.message}" }
            } catch (_: InterruptedException) {
                // The server stopped while this waited for a piece.
                Thread.currentThread().interrupt()
            }
        }
    }

    /**
     * Whether the client hung up. It sends nothing after its request, so a read that ends the stream means it closed
     * the connection (as the player does to seek); a short timeout means it's still there.
     */
    private fun clientGone(s: Socket, input: InputStream): Boolean = try {
        s.soTimeout = 1
        input.read() == -1
    } catch (_: SocketTimeoutException) {
        false
    } catch (_: IOException) {
        true
    } finally {
        runCatching { s.soTimeout = 60_000 }
    }

    private fun serve(source: RangeSource, headOnly: Boolean, rangeHeader: String?, out: OutputStream, passive: Boolean, gone: () -> Boolean) {
        val total = source.length
        val range = rangeHeader?.let { parseRange(it, total) }
        if (rangeHeader != null && range == null) {
            val msg = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            out.write(msg.toByteArray())
            return
        }
        val start = range?.first ?: 0L
        val end = range?.last ?: (total - 1)
        val length = end - start + 1
        val head = buildString {
            append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${source.mimeType}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $length\r\n")
            if (range != null) append("Content-Range: bytes $start-$end/$total\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray())
        DebugLog.log("server") { "${if (headOnly) "HEAD" else "GET"} ${source.fileName} ${rangeHeader ?: "(whole file)"} → $start-$end of $total" }
        if (headOnly) return out.flush()
        val buffer = ByteArray(64 * 1024)
        var position = start
        try {
            while (position <= end) {
                val want = minOf(buffer.size.toLong(), end - position + 1).toInt()
                val n = if (passive) source.peek(position, buffer, 0, want, gone) else source.read(position, buffer, 0, want, gone)
                if (n <= 0) break
                out.write(buffer, 0, n)
                position += n
            }
            out.flush()
        } finally {
            DebugLog.log("server") { "sent ${position - start} of $length bytes from $start" }
        }
    }

    private fun respondStatus(out: OutputStream, code: Int, text: String) {
        out.write("HTTP/1.1 $code $text\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) throw IOException("Header line too long")
            sb.append(c.toChar())
        }
    }

    companion object {
        /** Far more than the player and the readers next to it open at once. */
        private const val MAX_CONNECTIONS = 64
        private const val MAX_HEADERS = 64

        /** Sent by a side reader (chapters) of a stream the player is playing: see [RangeSource.peek]. */
        const val PASSIVE_HEADER = "X-Nagare-Passive"

        /** Sent for data the player can do without: how long (ms) to wait for pieces before the response is cut short. */
        const val MAX_WAIT_HEADER = "X-Nagare-Max-Wait"

        /**
         * 127.0.0.1, not [InetAddress.getLoopbackAddress]: on Android that returns the IPv6 loopback `::1`, and the
         * player then failed every request (the URL wasn't valid, and cleartext was then only allowed for 127.0.0.1).
         */
        val IPV4_LOOPBACK: InetAddress = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))

        /** The address as a URL host: IPv6 literals need brackets (`[::1]`). */
        internal fun urlHost(address: InetAddress): String {
            val host = address.hostAddress.orEmpty().substringBefore('%')
            return if (address is Inet6Address) "[$host]" else host
        }

        /** Parses a single `bytes=` range. Returns null when unsatisfiable or malformed. */
        fun parseRange(header: String, total: Long): LongRange? {
            if (total <= 0) return null
            val spec = header.trim().removePrefix("bytes=").substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val a = spec.substring(0, dash).trim()
            val b = spec.substring(dash + 1).trim()
            return when {
                a.isEmpty() -> {
                    val suffix = b.toLongOrNull() ?: return null
                    if (suffix <= 0) return null
                    maxOf(0, total - suffix)..(total - 1)
                }
                else -> {
                    val start = a.toLongOrNull() ?: return null
                    val end = if (b.isEmpty()) total - 1 else (b.toLongOrNull() ?: return null).coerceAtMost(total - 1)
                    if (start >= total || start > end) null else start..end
                }
            }
        }
    }
}
