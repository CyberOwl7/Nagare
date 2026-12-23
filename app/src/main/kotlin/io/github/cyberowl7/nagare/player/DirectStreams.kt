package io.github.cyberowl7.nagare.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.model.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where direct links lead. An addon's link is usually its own address, which asks the debrid service for the file and
 * then redirects to it; the player opens a stream anew for its index, for the place to resume at and for every seek,
 * and each time waited for that detour. Kept for a while only: such file links expire.
 */
@OptIn(UnstableApi::class)
internal class StreamRedirects(private val clock: () -> Long = System::currentTimeMillis) {
    private val known = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Where [url] was last redirected to, or null. */
    operator fun get(url: String): String? = known[url]?.takeIf { clock() - it.first in 0 until KEPT_MS }?.second

    fun remember(url: String, target: String) {
        known.values.removeIf { clock() - it.first >= KEPT_MS }
        known[url] = clock() to target
    }

    fun forget(url: String) {
        known.remove(url)
    }

    /** [upstream]'s sources, going straight to where a link led before; when that is refused, by the link again. */
    fun following(upstream: DataSource.Factory): DataSource.Factory = DataSource.Factory { Following(upstream.createDataSource()) }

    private inner class Following(private val upstream: DataSource) : DataSource by upstream {
        override fun open(dataSpec: DataSpec): Long {
            val url = dataSpec.uri.toString()
            get(url)?.let { target ->
                try {
                    return upstream.open(dataSpec.withUri(Uri.parse(target)))
                } catch (e: IOException) {
                    upstream.close()
                    forget(url)
                    // Refused: it expired. Anything else (no connection) would fail by the link too; the player retries.
                    if (e !is HttpDataSource.InvalidResponseCodeException) throw e
                }
            }
            val length = upstream.open(dataSpec)
            upstream.uri?.toString()?.takeIf { it != url }?.let { remember(url, it) }
            return length
        }

        // A default method in Java: Kotlin's delegation leaves it out.
        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    }

    companion object {
        private const val KEPT_MS = 30 * 60_000L

        /** The app's, shared by the player and what's fetched ahead of it. */
        val shared = StreamRedirects()
    }
}

/**
 * Fetches the start and the end (an MKV's seek index) of the next episode's direct link into [MediaCache] while the
 * current one plays, so it starts from disk while the rest is asked for. Not all of it: a debrid link is fast, and the
 * cache is small. Only for links known to lead to the episode; see [PlaybackCoordinator.preload].
 */
@OptIn(UnstableApi::class)
@Singleton
class DirectPreload @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private var url: String? = null
    private var job: Job? = null

    /** Starts fetching [url], instead of whatever was being fetched, for as long as [allowed]. */
    @Synchronized
    fun start(url: String, headers: Map<String, String>, allowed: () -> Boolean) {
        if (context.cacheDir.usableSpace < MIN_FREE_BYTES) return
        job?.cancel()
        this.url = url
        MediaCache.keepAhead(url)
        job = scope.launch(Dispatchers.IO) {
            val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
            var reads = 0
            try {
                // The network is asked about once a megabyte, not on every read.
                val length = fetchEnds(MediaCache.get(context), StreamRedirects.shared.following(http), url) {
                    isActive && (reads++ % 16 != 0 || allowed())
                }
                if (MediaCache.isTooShort(length)) MediaCache.drop(url)
            } catch (e: IOException) {
                // The player asks for it itself, and says so if it can't be had.
                DebugLog.log("player") { "couldn't fetch the next episode's start: ${e.javaClass.simpleName}" }
            }
        }
    }

    /** The player is about to read [url] itself: what's fetched stays, the rest is its own to ask for. */
    @Synchronized
    fun handOver(url: String) {
        if (this.url != url) return
        job?.cancel()
        this.url = null
    }

    /** [url] won't be played after all: what's fetched of it may go like anything else in the cache. */
    @Synchronized
    fun giveUp(url: String) {
        MediaCache.releaseAhead(url)
        handOver(url)
    }

    internal companion object {
        /** The first half minute of a big 1080p file, a few seconds of a 4K one: until the connection has caught up. */
        const val HEAD_BYTES = 32L shl 20
        const val TAIL_BYTES = 2L shl 20
        const val MIN_FREE_BYTES = 1L shl 30

        /** Caches the first [head] and last [tail] bytes of [url] while [goOn]; the file's length, or -1 if unknown. */
        fun fetchEnds(
            cache: Cache,
            upstream: DataSource.Factory,
            url: String,
            head: Long = HEAD_BYTES,
            tail: Long = TAIL_BYTES,
            goOn: () -> Boolean,
        ): Long {
            val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream).createDataSource()
            val uri = Uri.parse(url)
            val length = read(source, DataSpec(uri), head, goOn)
            if (length > head && goOn()) read(source, DataSpec(uri, maxOf(head, length - tail), C.LENGTH_UNSET.toLong()), tail, goOn)
            return length
        }

        /** Reads up to [bytes] of [spec], which caches them; what [spec] holds in all, or -1. */
        private fun read(source: DataSource, spec: DataSpec, bytes: Long, goOn: () -> Boolean): Long {
            val buffer = ByteArray(64 * 1024)
            try {
                val length = source.open(spec)
                var left = bytes
                while (left > 0 && goOn()) {
                    val n = source.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (n == C.RESULT_END_OF_INPUT) break
                    left -= n
                }
                return length
            } finally {
                source.close()
            }
        }
    }
}
