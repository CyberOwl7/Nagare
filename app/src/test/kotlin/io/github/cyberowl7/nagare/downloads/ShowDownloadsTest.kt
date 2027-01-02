package io.github.cyberowl7.nagare.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShowDownloadsTest {
    @Test
    fun `the page follows a download from the tap until it's in`() {
        var s = ShowDownloads().next(emptyList(), onDisk = setOf(1))
        assertNull(s.line(isMovie = false)) // downloaded before: nothing new
        s = s.next(listOf(ShowDownload(2, running = false)), setOf(1))
        assertEquals("Episode 2 is waiting to download", s.line(isMovie = false))
        s = s.next(listOf(ShowDownload(2, running = true)), setOf(1))
        assertEquals("Episode 2 is starting to download", s.line(isMovie = false))
        s = s.next(listOf(ShowDownload(3, running = false), ShowDownload(2, running = true, progress = 0.344f)), setOf(1))
        assertEquals("Episode 2 is downloading · 34% · 1 more", s.line(isMovie = false))
        s = s.next(listOf(ShowDownload(3, running = false)), setOf(1)) // 2 was cancelled
        s = s.next(emptyList(), setOf(1, 3))
        assertEquals("Episode 3 is downloaded", s.line(isMovie = false))
    }

    @Test
    fun `a cancelled download leaves nothing behind`() {
        val s = ShowDownloads().next(listOf(ShowDownload(1, running = true, progress = 0.5f)), emptySet())
        assertEquals("The movie is downloading · 50%", s.line(isMovie = true))
        assertNull(s.next(emptyList(), emptySet()).line(isMovie = true))
    }
}
