package io.github.cyberowl7.nagare.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.TreeSet
import kotlin.concurrent.thread

/** The disk cache for direct (HTTP) streams: one per process, as SimpleCache requires. */
@OptIn(UnstableApi::class)
object MediaCache {
    private const val MAX_BYTES = 512L shl 20

    /** Smaller than episodes but for the shortest ones, which just download again when played again. */
    private const val SHORTEST_EPISODE_BYTES = 24L shl 20

    @Volatile private var cache: SimpleCache? = null
    @Volatile private var dir: File? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "media").also { dir = it },
            evictor,
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }
    }

    private val evictor = PinningCacheEvictor(MAX_BYTES, freeBytes = { cache?.let { dir?.usableSpace } ?: Long.MAX_VALUE })

    /**
     * Keeps everything cached of the stream at [url] (the episode playing) until pinned to another, or to null. What
     * was pinned before is dropped if it's too short to have been an episode.
     */
    fun pin(url: String?) {
        val before = evictor.pinned
        evictor.pinned = url
        if (url != null) releaseAhead(url)
        val c = cache
        if (before == null || before == url || c == null) return
        thread(name = "MediaCacheTidy") {
            if (isTooShort(ContentMetadata.getContentLength(c.getContentMetadata(before)))) drop(before)
        }
    }

    /** Keeps what's fetched of the next episode's [url] too, until it's pinned or [releaseAhead]d. */
    fun keepAhead(url: String) {
        evictor.ahead = url
    }

    fun releaseAhead(url: String) {
        if (evictor.ahead == url) evictor.ahead = null
    }

    /**
     * Whether a file of [length] bytes can't be the episode: until a debrid service has the file, addons send a short
     * clip saying it's being downloaded, at the link the episode has later. Kept, it would play again instead of it.
     */
    fun isTooShort(length: Long): Boolean = length in 0 until SHORTEST_EPISODE_BYTES

    /** Forgets [url]'s bytes and where it led. Deletes files: not on the main thread. */
    fun drop(url: String) {
        StreamRedirects.shared.forget(url)
        cache?.removeResource(url)
    }
}

/**
 * Least recently used first, like Media3's [androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor], but
 * never [pinned]: the episode playing stays whole on disk however long it is, so seeking back (or coming back to a
 * paused player) doesn't download it again. Nor [ahead], what's fetched of the next one. The cache may run over
 * [maxBytes] by those until they're unpinned, or until the disk has less than [MIN_FREE_BYTES] left: a long 4K episode
 * would fill it. Then what was played longest ago goes, the pinned episode's too.
 */
@OptIn(UnstableApi::class)
internal class PinningCacheEvictor(private val maxBytes: Long, private val freeBytes: () -> Long = { Long.MAX_VALUE }) : CacheEvictor {
    @Volatile var pinned: String? = null
    @Volatile var ahead: String? = null
    private val spans = TreeSet<CacheSpan> { a, b ->
        if (a.lastTouchTimestamp != b.lastTouchTimestamp) a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp) else a.compareTo(b)
    }
    private var size = 0L
    /** Bytes cached per key, so eviction stops at once when only the pinned episode is left. */
    private val bytesByKey = HashMap<String, Long>()

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        track(span)
        evict(cache, 0)
        // The span just written stays: it's what the player reads next.
        while (freeBytes() < MIN_FREE_BYTES) cache.removeSpan(spans.firstOrNull { it != span } ?: break)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) = untrack(span)

    /** A read: the span moves up in the order. Evicts too, so what was unpinned goes even while nothing is written. */
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        untrack(oldSpan)
        track(newSpan)
        evict(cache, 0)
    }

    private fun track(span: CacheSpan) {
        spans.add(span)
        size += span.length
        bytesByKey.merge(span.key, span.length) { a, b -> a + b }
    }

    private fun untrack(span: CacheSpan) {
        spans.remove(span)
        size -= span.length
        bytesByKey.computeIfPresent(span.key) { _, bytes -> (bytes - span.length).takeIf { it > 0 } }
    }

    companion object {
        const val MIN_FREE_BYTES = 512L shl 20
    }

    private fun evict(cache: Cache, required: Long) {
        while (size + required > maxBytes) {
            val keep = setOfNotNull(pinned, ahead)
            // Only the pinned ones are left: nothing to evict, without walking their spans.
            if (keep.isNotEmpty() && size <= keep.sumOf { bytesByKey[it] ?: 0L }) return
            val oldest = spans.firstOrNull { it.key !in keep } ?: return
            cache.removeSpan(oldest)
        }
    }
}
