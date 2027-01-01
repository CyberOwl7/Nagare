package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What the cache limit deletes, and in which order. No torrent is in the session, so it runs without libtorrent. */
class CacheTrimTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = System.currentTimeMillis()

    /** A torrent's folder of 1,000 bytes, last used [daysAgo] days ago. */
    private fun torrent(name: Char, daysAgo: Int, mark: String? = null, pieces: Boolean = true) {
        val dir = File(tmp.root, hash(name)).apply { mkdirs() }
        File(dir, "episode.mkv").writeBytes(ByteArray(1_000))
        if (pieces) File(dir, TorrentEngine.HAVE_FILE).writeText("")
        mark?.let { File(dir, TorrentEngine.MARK_FILE).writeText(it) }
        dir.setLastModified(now - daysAgo * 86_400_000L)
    }

    private fun hash(c: Char) = c.toString().repeat(40)
    private fun left() = tmp.root.list().orEmpty().map { it.first() }.sorted().joinToString("")

    @Test
    fun `leftovers go before downloads, the oldest first, and what was asked for stays`() {
        torrent('a', daysAgo = 9, mark = "ASKED")
        torrent('b', daysAgo = 8, mark = "AUTOMATIC")
        torrent('c', daysAgo = 7, mark = "AUTOMATIC")
        torrent('d', daysAgo = 2)
        torrent('e', daysAgo = 1)
        val engine = TorrentEngine(tmp.root)
        fun trimTo(bytes: Long) {
            engine.applySettings(TorrentSettings(cacheLimitBytes = bytes))
            engine.trimCache()
        }
        trimTo(4_100) // what was asked for doesn't count
        assertThat(left()).isEqualTo("abcde")
        trimTo(3_100)
        assertThat(left()).isEqualTo("abce")
        trimTo(1_100)
        assertThat(left()).isEqualTo("ac")
        trimTo(1)
        assertThat(left()).isEqualTo("a")
    }

    @Test
    fun `a file with holes counts for the space it takes`() {
        torrent('a', daysAgo = 2)
        torrent('b', daysAgo = 1)
        val engine = TorrentEngine(tmp.root, sizeOnDisk = { it.length() / 10 })
        engine.applySettings(TorrentSettings(cacheLimitBytes = 300))
        engine.trimCache()
        assertThat(left()).isEqualTo("ab")
        assertThat(engine.cacheSizeBytes()).isEqualTo(200)
    }

    @Test
    fun `starting deletes what a killed app left, but nothing it can still use`() {
        torrent('a', daysAgo = 5, pieces = false) // a stream never closed
        torrent('b', daysAgo = 0, pieces = false) // maybe a download about to go on
        torrent('c', daysAgo = 5)
        File(tmp.root, "d.deleting").mkdirs()
        TorrentEngine(tmp.root).tidy(TorrentSettings())
        assertThat(left()).isEqualTo("bc")
    }

    @Test
    fun `an older download can be marked as asked for`() {
        torrent('a', daysAgo = 5)
        val engine = TorrentEngine(tmp.root)
        engine.keepDownload(hash('a'))
        engine.keepDownload(hash('b')) // gone: nothing appears
        engine.tidy(TorrentSettings(cacheLimitBytes = 1))
        assertThat(left()).isEqualTo("a")
    }

    @Test
    fun `an unfinished download that was asked for waits a week to go on`() {
        torrent('a', daysAgo = 6, mark = "STARTED")
        torrent('b', daysAgo = 8, mark = "STARTED")
        torrent('c', daysAgo = 1)
        val engine = TorrentEngine(tmp.root)
        engine.tidy(TorrentSettings(cacheLimitBytes = 1_100))
        assertThat(left()).isEqualTo("ab") // streaming's leftovers first
        engine.tidy(TorrentSettings(cacheLimitBytes = 1))
        assertThat(left()).isEqualTo("a")
    }

    @Test
    fun `a download that was asked for stays even without its piece list`() {
        torrent('a', daysAgo = 5, mark = "ASKED", pieces = false)
        TorrentEngine(tmp.root).tidy(TorrentSettings())
        assertThat(left()).isEqualTo("a")
    }
}
