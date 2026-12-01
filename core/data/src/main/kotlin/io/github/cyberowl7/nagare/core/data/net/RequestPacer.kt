package io.github.cyberowl7.nagare.core.data.net

import io.github.cyberowl7.nagare.core.data.RateLimits
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.withLock

/**
 * Paces requests per host so Nagare stays under services' rate limits instead of running into them (Settings →
 * Network → Request limits). Each host has a small burst allowance, then requests leave at the set rate, in the order
 * they were made: a fair lock queues them, so a list's artwork arrives top to bottom. After a 429 the host is left
 * alone for as long as its Retry-After asks. Local hosts (the stream server) are never paced.
 */
@Singleton
class RequestPacer internal constructor(
    private val clock: () -> Long,
    private val sleep: (Long) -> Unit,
) : Interceptor {
    @Inject constructor() : this(System::nanoTime, { nanos -> Thread.sleep(nanos / 1_000_000, (nanos % 1_000_000).toInt()) })

    @Volatile var limits: RateLimits = RateLimits()

    private class Lane {
        val lock = ReentrantLock(true)
        var tokens = Double.NaN
        var lastNanos = 0L
        @Volatile var blockedUntil = 0L
    }

    private val lanes = ConcurrentHashMap<String, Lane>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (isLocal(host)) return chain.proceed(chain.request())
        val lane = lanes.getOrPut(host) { Lane() }
        acquire(lane, intervalNanos(host))
        val response = chain.proceed(chain.request())
        if (response.code == 429) {
            val wait = response.header("Retry-After")?.toLongOrNull() ?: 60
            lane.blockedUntil = clock() + wait.coerceIn(1, 300) * 1_000_000_000
        }
        return response
    }

    /** Waits for this request's turn on [lane]: a token from the burst allowance, or the next slot at the set rate. */
    internal fun acquire(lane: Any, intervalNanos: Long) {
        lane as Lane
        if (intervalNanos <= 0 && lane.blockedUntil <= clock()) return
        lane.lock.withLock {
            var now = clock()
            if (lane.blockedUntil > now) {
                sleep(lane.blockedUntil - now)
                now = clock()
            }
            if (intervalNanos <= 0) return
            val burst = burstFor(intervalNanos)
            lane.tokens = if (lane.tokens.isNaN()) burst else minOf(burst, lane.tokens + (now - lane.lastNanos).toDouble() / intervalNanos)
            lane.lastNanos = now
            if (lane.tokens >= 1) {
                lane.tokens -= 1
            } else {
                val wait = ((1 - lane.tokens) * intervalNanos).toLong()
                sleep(wait)
                lane.tokens = 0.0
                lane.lastNanos = now + wait
            }
        }
    }

    internal fun newLane(): Any = Lane()

    private fun intervalNanos(host: String): Long {
        val l = limits
        return if (host == ANILIST_API) {
            if (l.aniListPerMinute <= 0) 0 else 60_000_000_000L / l.aniListPerMinute
        } else {
            if (l.otherPerSecond <= 0) 0 else 1_000_000_000L / l.otherPerSecond
        }
    }

    private companion object {
        const val ANILIST_API = "graphql.anilist.co"

        /** A few seconds' worth of requests at once (at least 1, at most 10): a screen's first load isn't held back. */
        fun burstFor(intervalNanos: Long): Double = (5_000_000_000.0 / intervalNanos).coerceIn(1.0, 10.0)

        fun isLocal(host: String) = host == "localhost" || host == "::1" || host.startsWith("127.")
    }
}
