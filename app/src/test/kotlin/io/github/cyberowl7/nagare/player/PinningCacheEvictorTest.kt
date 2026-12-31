package io.github.cyberowl7.nagare.player

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class PinningCacheEvictorTest {
    private val evictor = PinningCacheEvictor(maxBytes = 100, freeBytes = { free })
    private var free = Long.MAX_VALUE
    private val removed = mutableListOf<String>()

    /** A cache that only removes spans, telling the evictor as SimpleCache does. */
    private val cache: Cache = Proxy.newProxyInstance(Cache::class.java.classLoader, arrayOf(Cache::class.java)) { proxy, method, args ->
        if (method.name == "removeSpan") {
            val span = args[0] as CacheSpan
            removed += "${span.key}@${span.position}"
            evictor.onSpanRemoved(proxy as Cache, span)
        }
        null
    } as Cache

    private fun add(key: String, position: Long, length: Long, touched: Long) =
        evictor.onSpanAdded(cache, CacheSpan(key, position, length, touched, File("$key-$position")))

    @Test
    fun `evicts the least recently used first`() {
        add("a", 0, 60, touched = 1)
        add("b", 0, 30, touched = 2)
        add("c", 0, 30, touched = 3)
        assertEquals(listOf("a@0"), removed)
    }

    @Test
    fun `a read moves a span up the order without evicting`() {
        val a = CacheSpan("a", 0, 40, 1, File("a-0"))
        evictor.onSpanAdded(cache, a)
        add("b", 0, 40, touched = 2)
        evictor.onSpanTouched(cache, a, CacheSpan("a", 0, 40, 3, File("a-0")))
        assertEquals(emptyList<String>(), removed)
        add("c", 0, 40, touched = 4)
        assertEquals("b is now the least recently used", listOf("b@0"), removed)
    }

    @Test
    fun `keeps the pinned episode whole, even over the limit, until it's unpinned`() {
        evictor.pinned = "episode"
        add("other", 0, 30, touched = 1)
        add("episode", 0, 50, touched = 2)
        add("episode", 50, 50, touched = 3)
        assertEquals("the other stream goes first", listOf("other@0"), removed)
        add("episode", 100, 30, touched = 4)
        assertEquals("nothing else to evict: over the limit", listOf("other@0"), removed)

        evictor.pinned = null
        add("next", 0, 1, touched = 5)
        assertEquals(listOf("other@0", "episode@0"), removed)
    }

    @Test
    fun `what's fetched of the next episode stays while the one playing fills the cache`() {
        evictor.pinned = "episode"
        evictor.ahead = "next"
        add("next", 0, 20, touched = 1)
        add("other", 0, 20, touched = 2)
        add("episode", 0, 90, touched = 3)
        add("episode", 90, 90, touched = 4)
        assertEquals(listOf("other@0"), removed)
        evictor.ahead = null
        add("episode", 180, 1, touched = 5)
        assertEquals(listOf("other@0", "next@0"), removed)
    }

    @Test
    fun `a nearly full disk takes the oldest of the pinned episode too, not what was just written`() {
        evictor.pinned = "episode"
        add("episode", 0, 90, touched = 1)
        add("episode", 90, 90, touched = 2)
        assertEquals(emptyList<String>(), removed)
        free = PinningCacheEvictor.MIN_FREE_BYTES - 1
        add("episode", 180, 90, touched = 3)
        assertEquals(listOf("episode@0", "episode@90"), removed)
    }
}
