package io.github.cyberowl7.nagare.core.data.net

import io.github.cyberowl7.nagare.core.data.RateLimits
import io.github.cyberowl7.nagare.core.net.isBackground
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.withLock

/**
 * Paces requests per host so Nagare stays under services' rate limits instead of running into them (Settings →
 * Network → Request limits). Each host has a small burst allowance, then requests leave at the set rate, in the order
 * they were made: each books the next free slot under a fair lock, then waits for it outside the lock, so a list's
 * artwork arrives top to bottom. A request cancelled while it waits (a search typed over, artwork scrolled away) stops
 * waiting and hands its slot back, so later requests don't queue behind it. After a 429 the host is left alone for as
 * long as its Retry-After asks. Local hosts (the stream server) and fresh copies in the HTTP cache are never paced.
 *
 * Background requests (see BackgroundRequests: widget, alert and sync refreshes) wait until the host has room to
 * spare, leaving part of the burst free, so a search or a show page opened meanwhile goes at once instead of queueing
 * behind them. One that has waited [MAX_BACKGROUND_WAIT_NANOS] takes its turn like any other request.
 */
@Singleton
class RequestPacer internal constructor(
    private val clock: () -> Long,
    private val sleep: (Long) -> Unit,
) : Interceptor {
    @Inject constructor() : this(System::nanoTime, { nanos -> Thread.sleep(nanos / 1_000_000, (nanos % 1_000_000).toInt()) })

    @Volatile var limits: RateLimits = RateLimits()

    internal class Lane {
        val lock = ReentrantLock(true)
        /** When the slot after the last booked one starts (the "theoretical arrival time" of a cell-rate limiter). */
        var nextSlot = Long.MIN_VALUE
        @Volatile var blockedUntil = Long.MIN_VALUE
    }

    private val lanes = ConcurrentHashMap<String, Lane>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (isLocal(host)) return chain.proceed(request)
        if (request.method == "GET" && !request.cacheControl.noCache && !request.cacheControl.onlyIfCached) {
            val cached = chain.proceed(request.newBuilder().cacheControl(CacheControl.Builder().onlyIfCached().build()).build())
            if (cached.cacheResponse != null) return cached
            cached.close()
        }
        val lane = lane(host)
        val canceled = { chain.call().isCanceled() }
        if (request.isBackground) acquireBackground(lane, intervalNanos(host), canceled) else acquire(lane, intervalNanos(host), canceled)
        val response = chain.proceed(request)
        if (response.code == 429) {
            val wait = response.header("Retry-After")?.toLongOrNull() ?: 60
            lane.blockedUntil = clock() + wait.coerceIn(1, 300) * 1_000_000_000
        }
        return response
    }

    /**
     * Waits for this request's turn on [lane]: at once while the burst allowance lasts, then the next slot at the set
     * rate. Throws if [canceled] turns true first, giving the slot back.
     */
    internal fun acquire(lane: Lane, intervalNanos: Long, canceled: () -> Boolean = { false }) {
        val now = clock()
        if (intervalNanos <= 0 && lane.blockedUntil <= now) return
        val sendAt = if (intervalNanos <= 0) now else lane.lock.withLock {
            val earliest = maxOf(now, lane.blockedUntil)
            val slot = maxOf(lane.nextSlot, earliest)
            lane.nextSlot = slot + intervalNanos
            maxOf(earliest, slot - ((burstFor(intervalNanos) - 1) * intervalNanos).toLong())
        }
        while (true) {
            if (canceled()) {
                if (intervalNanos > 0) lane.lock.withLock { lane.nextSlot -= intervalNanos }
                throw IOException("Canceled")
            }
            // A 429 seen meanwhile pushes back requests that had already booked a slot.
            val left = maxOf(sendAt, lane.blockedUntil) - clock()
            if (left <= 0) return
            sleep(minOf(left, POLL_NANOS))
        }
    }

    /**
     * Waits until [lane] has [reserveFor] slots of its burst free besides the one this request takes, then takes it;
     * after [MAX_BACKGROUND_WAIT_NANOS] it queues like [acquire]. Throws if [canceled] turns true first.
     */
    internal fun acquireBackground(lane: Lane, intervalNanos: Long, canceled: () -> Boolean = { false }) {
        if (intervalNanos <= 0) return acquire(lane, intervalNanos, canceled)
        val giveUpAt = clock() + MAX_BACKGROUND_WAIT_NANOS
        // How far ahead of now the booked slots may reach while leaving the reserve (and this request's slot) free.
        val slack = ((burstFor(intervalNanos) - 1 - reserveFor(intervalNanos)) * intervalNanos).toLong()
        while (true) {
            if (canceled()) throw IOException("Canceled")
            val now = clock()
            if (now >= giveUpAt) return acquire(lane, intervalNanos, canceled)
            if (lane.blockedUntil <= now) {
                val booked = lane.lock.withLock {
                    if (maxOf(lane.nextSlot, now) - now <= slack) {
                        lane.nextSlot = maxOf(lane.nextSlot, now) + intervalNanos
                        true
                    } else {
                        false
                    }
                }
                if (booked) return
            }
            sleep(POLL_NANOS)
        }
    }

    internal fun lane(host: String): Lane = lanes.getOrPut(host) { Lane() }

    private fun intervalNanos(host: String): Long {
        val l = limits
        return if (host == ANILIST_API) {
            if (l.aniListPerMinute <= 0) 0 else 60_000_000_000L / l.aniListPerMinute
        } else {
            if (l.otherPerSecond <= 0) 0 else 1_000_000_000L / l.otherPerSecond
        }
    }

    internal companion object {
        const val ANILIST_API = "graphql.anilist.co"

        /** How often a waiting request checks whether it was cancelled. */
        const val POLL_NANOS = 100_000_000L

        /** A few seconds' worth of requests at once (at least 1, at most 10): a screen's first load isn't held back. */
        fun burstFor(intervalNanos: Long): Double = (5_000_000_000.0 / intervalNanos).coerceIn(1.0, 10.0)

        /** Burst slots background requests leave free for the user's own (at most 2, and never the whole burst). */
        fun reserveFor(intervalNanos: Long): Double = minOf(2.0, burstFor(intervalNanos) - 1)

        /** How long a background request gives way before it queues like the rest: it mustn't starve. */
        const val MAX_BACKGROUND_WAIT_NANOS = 20_000_000_000L

        fun isLocal(host: String) = host == "localhost" || host == "::1" || host.startsWith("127.")
    }
}
