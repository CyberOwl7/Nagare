package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.net.HttpException
import io.github.cyberowl7.nagare.core.net.USER_AGENT
import io.github.cyberowl7.nagare.core.net.await
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.atomic.AtomicLong

/**
 * Measures the line's download and upload speed against Cloudflare's speed-test servers (speed.cloudflare.com, the
 * ones its own speed test uses). Each direction runs over several connections at once, as one TCP connection rarely
 * fills a fast line, until a byte budget or a time limit runs out. The server sees the device's IP address.
 */
class SpeedTestClient(
    http: OkHttpClient,
    private val base: HttpUrl = "https://speed.cloudflare.com/".toHttpUrl(),
) {
    // No HTTP cache: a cached answer would measure the disk.
    private val http = http.newBuilder().cache(null).build()

    /** What a test direction moved, and how fast. */
    data class Result(val bytes: Long, val bytesPerSec: Long)

    /** Downloads up to [budgetBytes] for at most [maxMs]; [onProgress] gets the rate so far. */
    suspend fun download(
        budgetBytes: Long = DOWNLOAD_BUDGET,
        maxMs: Long = MAX_MS,
        connections: Int = 4,
        onProgress: (Long) -> Unit = {},
    ): Result {
        val meter = Meter(budgetBytes, maxMs, chunk = (budgetBytes / (connections * 2)).coerceAtLeast(MIN_CHUNK))
        coroutineScope {
            repeat(connections) {
                launch {
                    while (true) {
                        val size = meter.claim() ?: break
                        val url = base.newBuilder().addPathSegment("__down").addQueryParameter("bytes", size.toString()).build()
                        val request = Request.Builder().url(url)
                            .header("User-Agent", USER_AGENT)
                            // Without this OkHttp asks for gzip and inflates the answer: the bytes counted would not be the bytes sent.
                            .header("Accept-Encoding", "identity")
                            .header("Cache-Control", "no-store")
                            .build()
                        http.newCall(request).await { response ->
                            if (!response.isSuccessful) throw HttpException(response.code, "Speed test: HTTP ${response.code}")
                            val input = response.body.byteStream()
                            val buffer = ByteArray(64 * 1024)
                            while (!meter.timeUp()) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                meter.moved(n.toLong())
                                onProgress(meter.rate())
                            }
                        }
                        if (meter.timeUp()) break
                    }
                }
            }
        }
        return meter.result()
    }

    /** Uploads up to [budgetBytes] for at most [maxMs]; [onProgress] gets the rate so far. */
    suspend fun upload(
        budgetBytes: Long = UPLOAD_BUDGET,
        maxMs: Long = MAX_MS,
        connections: Int = 3,
        onProgress: (Long) -> Unit = {},
    ): Result {
        // Small requests: a fixed-length body can't stop early, so the last ones overrun the time limit only a little.
        val meter = Meter(budgetBytes, maxMs, chunk = (budgetBytes / (connections * 4)).coerceAtLeast(MIN_CHUNK))
        coroutineScope {
            repeat(connections) {
                launch {
                    while (!meter.timeUp()) {
                        val size = meter.claim() ?: break
                        val body = object : RequestBody() {
                            override fun contentType() = "application/octet-stream".toMediaType()
                            override fun contentLength() = size
                            override fun writeTo(sink: BufferedSink) {
                                val block = ByteArray(64 * 1024)
                                var left = size
                                while (left > 0) {
                                    val n = minOf(left, block.size.toLong()).toInt()
                                    sink.write(block, 0, n)
                                    meter.moved(n.toLong())
                                    onProgress(meter.rate())
                                    left -= n
                                }
                            }
                        }
                        val url = base.newBuilder().addPathSegment("__up").build()
                        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).post(body).build()
                        http.newCall(request).await { response ->
                            if (!response.isSuccessful) throw HttpException(response.code, "Speed test: HTTP ${response.code}")
                            meter.moved(0) // the server has it all: count the time it took to arrive
                        }
                    }
                }
            }
        }
        return meter.result()
    }

    /** Shares a byte budget and a time limit between connections, and times the bytes they move. */
    private class Meter(budget: Long, maxMs: Long, private val chunk: Long) {
        private val left = AtomicLong(budget)
        private val total = AtomicLong(0)
        private val startedAt = System.nanoTime()
        private val stopAt = startedAt + maxMs * 1_000_000
        private val firstByteAt = AtomicLong(0)
        private val lastByteAt = AtomicLong(0)

        /** Bytes the next request may move, or null when the budget or the time is used up. */
        fun claim(): Long? {
            if (timeUp()) return null
            while (true) {
                val l = left.get()
                if (l <= 0) return null
                val take = minOf(l, chunk)
                if (left.compareAndSet(l, l - take)) return take
            }
        }

        fun timeUp() = System.nanoTime() >= stopAt

        fun moved(bytes: Long) {
            val now = System.nanoTime()
            firstByteAt.compareAndSet(0, now)
            lastByteAt.accumulateAndGet(now) { a, b -> maxOf(a, b) }
            total.addAndGet(bytes)
        }

        /** Bytes per second between the first byte and the last; the connections' set-up isn't counted. */
        fun rate(): Long {
            val first = firstByteAt.get().takeIf { it != 0L } ?: return 0
            val elapsedNs = (lastByteAt.get() - first).coerceAtLeast(1_000_000)
            return total.get() * 1_000_000_000 / elapsedNs
        }

        fun result() = Result(total.get(), rate())
    }

    companion object {
        /** About 25 MB down and 10 MB up: a few seconds each on a fast line, and not much of a data plan. */
        const val DOWNLOAD_BUDGET = 25_000_000L
        const val UPLOAD_BUDGET = 10_000_000L
        const val MAX_MS = 8_000L
        private const val MIN_CHUNK = 256L * 1024
    }
}
