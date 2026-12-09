package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StreamSourceTest {
    @Test
    fun `validHash lowercases a hex v1 hash and rejects anything else`() {
        assertThat(StreamSource.Torrent("ABCDEF0123456789ABCDEF0123456789ABCDEF01").validHash)
            .isEqualTo("abcdef0123456789abcdef0123456789abcdef01")
        assertThat(StreamSource.Torrent("abc").validHash).isNull()
        assertThat(StreamSource.Torrent("../../etc").validHash).isNull()
        // Base32 (32 chars) is a v1 hash too, but not the form the engine takes.
        assertThat(StreamSource.Torrent("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567").validHash).isNull()
    }
}
