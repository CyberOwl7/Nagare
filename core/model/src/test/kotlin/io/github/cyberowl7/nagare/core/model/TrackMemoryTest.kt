package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrackMemoryTest {
    private fun c(language: String?, label: String? = null, forced: Boolean = false) = TrackMemory.Candidate(language, label, forced)

    @Test
    fun `languages compare in any spelling`() {
        assertThat(TrackMemory.normalizeLanguage("jpn")).isEqualTo("ja")
        assertThat(TrackMemory.normalizeLanguage("ja-JP")).isEqualTo("ja")
        assertThat(TrackMemory.normalizeLanguage("ENG")).isEqualTo("en")
        assertThat(TrackMemory.normalizeLanguage("ger")).isEqualTo("de")
        assertThat(TrackMemory.normalizeLanguage("und")).isNull()
        assertThat(TrackMemory.normalizeLanguage("")).isNull()
    }

    @Test
    fun `a track is found by language, not by its position`() {
        val pick = TrackMemory.pickOf("eng", "English", forced = false)
        // Another release puts the dub second.
        assertThat(TrackMemory.match(pick, listOf(c("ja", "Japanese"), c("en", "English Dub")))).isEqualTo(1)
    }

    @Test
    fun `full subtitles never become signs and songs`() {
        val full = TrackMemory.pickOf("en", "Full Subtitles", forced = false)
        assertThat(TrackMemory.match(full, listOf(c("en", "Signs & Songs"), c("en", "Dialogue")))).isEqualTo(1)
        // Only signs in this release: no match, the player's own pick stays.
        assertThat(TrackMemory.match(full, listOf(c("en", "Signs & Songs", forced = true)))).isNull()
        val signs = TrackMemory.pickOf("en", "Signs/Songs", forced = true)
        assertThat(TrackMemory.match(signs, listOf(c("en", "Full"), c("en", "Signs", forced = true)))).isEqualTo(1)
    }

    @Test
    fun `several of one language and kind need the same label`() {
        val pick = TrackMemory.pickOf("en", "Crunchyroll", forced = false)
        val two = listOf(c("en", "Netflix"), c("en", "[Crunchyroll]"))
        assertThat(TrackMemory.match(pick, two)).isEqualTo(1)
        assertThat(TrackMemory.match(pick, listOf(c("en", "Netflix"), c("en", "HIDIVE")))).isNull()
    }

    @Test
    fun `a language this release lacks is no match`() {
        val dub = TrackMemory.pickOf("en", null, forced = false)
        assertThat(TrackMemory.match(dub, listOf(c("ja"), c("es")))).isNull()
    }

    @Test
    fun `tracks without a language match only by identical label`() {
        val pick = TrackMemory.pickOf(null, "Track A", forced = false)
        assertThat(TrackMemory.match(pick, listOf(c(null, "Track B"), c(null, "Track A")))).isEqualTo(1)
        assertThat(TrackMemory.match(TrackMemory.pickOf(null, null, false), listOf(c(null)))).isNull()
    }

    @Test
    fun `a delay belongs to the release it was set for`() {
        val group = TrackMemory.releaseId("SubsPlease", "ABC")
        val other = TrackMemory.releaseId("Erai-raws", "DEF")
        assertThat(group).isEqualTo("group:subsplease")
        assertThat(TrackMemory.releaseId(null, "ABC")).isEqualTo("torrent:abc")
        assertThat(TrackMemory.releaseId(" ", null)).isNull()
        val saved = ShowPlayback().withDelay(group, 1200)
        assertThat(saved.delayFor(group)).isEqualTo(1200)
        assertThat(saved.delayFor(other)).isEqualTo(0)
        assertThat(saved.delayFor(null)).isEqualTo(0)
        assertThat(saved.withDelay(null, 500)).isEqualTo(saved)
        assertThat(saved.withDelay(group, 0).delays).isEmpty()
    }

    @Test
    fun `only the latest few delays are kept`() {
        var s = ShowPlayback()
        (1..TrackMemory.MAX_DELAYS + 3).forEach { s = s.withDelay("group:g$it", it * 100L) }
        assertThat(s.delays).hasSize(TrackMemory.MAX_DELAYS)
        assertThat(s.delays).doesNotContainKey("group:g1")
        assertThat(s.delayFor("group:g${TrackMemory.MAX_DELAYS + 3}")).isEqualTo((TrackMemory.MAX_DELAYS + 3) * 100L)
    }
}
