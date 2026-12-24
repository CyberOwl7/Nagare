package io.github.cyberowl7.nagare.ui.settings

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.repo.SourceImport
import io.github.cyberowl7.nagare.core.model.Addon
import org.junit.Test

class SourceNoticeTest {
    private fun addon(types: List<String> = listOf("series"), prefixes: List<String> = listOf("kitsu:"), name: String = "A") =
        Addon("https://a.example", "a", name, "1", null, null, types, prefixes)

    @Test
    fun `adding says whether episodes can come from the addon`() {
        assertThat(SourceNotice.added(addon()).problem).isFalse()
        val other = SourceNotice.added(addon(prefixes = listOf("yt_id:")))
        assertThat(other.problem).isTrue()
        assertThat(other.text).contains("isn't compatible")
        val subtitles = SourceNotice.added(addon(types = emptyList()))
        assertThat(subtitles.problem).isTrue()
        assertThat(subtitles.text).contains("only has subtitles")
    }

    @Test
    fun `an import says what came in and what needs a look`() {
        assertThat(SourceNotice.imported(SourceImport(listOf(addon(), addon()), emptyList(), 0, 0))).isEqualTo(SourceNotice("2 sources imported."))
        assertThat(SourceNotice.imported(SourceImport(emptyList(), emptyList(), 2, 0)).problem).isFalse()
        assertThat(SourceNotice.imported(SourceImport(emptyList(), emptyList(), 0, 1)))
            .isEqualTo(SourceNotice("Nothing was imported. 1 source left out: the link isn't valid.", problem = true))
        val down = addon(name = "Down")
        val partly = SourceNotice.imported(SourceImport(listOf(addon(), down), listOf(down), 0, 0))
        assertThat(partly.problem).isTrue()
        assertThat(partly.text).startsWith("2 sources imported. Down didn't answer.")
    }

    @Test
    fun `reading stops at the limit`() {
        val bytes = ByteArray(20_000) { it.toByte() }
        assertThat(bytes.inputStream().readUpTo(9_000)).isEqualTo(bytes.copyOf(9_000))
        assertThat(bytes.inputStream().readUpTo(50_000)).isEqualTo(bytes)
    }
}
