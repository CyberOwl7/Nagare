package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SubtitleLinkTest {
    private fun mime(url: String) = SubtitleLink(url, "eng", "Addon").mimeType

    @Test
    fun `the type comes from the extension, query left out`() {
        assertThat(mime("https://s.example/a.vtt")).isEqualTo("text/vtt")
        assertThat(mime("https://s.example/a.ASS?token=1")).isEqualTo("text/x-ssa")
        assertThat(mime("https://s.example/a.srt")).isEqualTo("application/x-subrip")
    }

    @Test
    fun `no extension is SubRip, what subtitle addons serve`() {
        assertThat(mime("https://subs.example/en/download/file/1234")).isEqualTo("application/x-subrip")
    }
}
