package io.github.cyberowl7.nagare.core.torrent

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine.Companion.COMPLETE_RECHECK_TICKS
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine.Companion.readsFileProgress
import org.junit.Test

class FileProgressRecheckTest {
    @Test
    fun `reads progress every tick until the file is complete`() {
        assertThat((0 until 25).all { readsFileProgress(complete = false, tick = it) }).isTrue()
    }

    @Test
    fun `complete file is still re-checked now and then, so lost pieces are noticed`() {
        val reads = (0 until 3 * COMPLETE_RECHECK_TICKS).filter { readsFileProgress(complete = true, tick = it) }
        assertThat(reads).containsExactly(0, COMPLETE_RECHECK_TICKS, 2 * COMPLETE_RECHECK_TICKS).inOrder()
    }
}
