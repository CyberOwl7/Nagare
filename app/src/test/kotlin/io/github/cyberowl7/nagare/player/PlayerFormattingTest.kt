package io.github.cyberowl7.nagare.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.repo.TranslationSearch
import org.junit.Test
import java.util.Locale

class PlayerFormattingTest {
    @Test
    fun `track titles name the language and the release's label`() {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(PlayerTracks.title("jpn", null, 1, C.TRACK_TYPE_AUDIO)).isEqualTo("Japanese")
        assertThat(PlayerTracks.title("en", "Signs & Songs", 2, C.TRACK_TYPE_TEXT)).isEqualTo("English · Signs & Songs")
        assertThat(PlayerTracks.title("en", "English", 2, C.TRACK_TYPE_TEXT)).isEqualTo("English")
        assertThat(PlayerTracks.title("pt-BR", null, 3, C.TRACK_TYPE_TEXT)).isEqualTo("Portuguese (Brazil)")
        assertThat(PlayerTracks.title(null, null, 3, C.TRACK_TYPE_TEXT)).isEqualTo("Subtitles 3")
        assertThat(PlayerTracks.title("und", null, 2, C.TRACK_TYPE_AUDIO)).isEqualTo("Track 2")
    }

    @Test
    fun `releases' tag for a track with honorifics isn't shown as Middle English`() {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(PlayerTracks.title("enm", null, 1, C.TRACK_TYPE_TEXT)).isEqualTo("English · Honorifics")
        assertThat(PlayerTracks.title("enm", "Honorifics [Group]", 1, C.TRACK_TYPE_TEXT)).isEqualTo("English · Honorifics [Group]")
    }

    @Test
    fun `the player's buffer leaves most of the heap free`() {
        // A 256 MB buffer in a 256 MB heap ran Nagare out of memory (owner's debug log).
        assertThat(playerBufferBytes(256L shl 20)).isEqualTo(64 shl 20)
        assertThat(playerBufferBytes(96L shl 20)).isEqualTo(32 shl 20) // small heaps keep a usable buffer
        assertThat(playerBufferBytes(1L shl 30)).isEqualTo(128 shl 20) // big ones don't need more
    }

    @Test
    fun `a search for a translation says whether there's none or it couldn't tell`() {
        assertThat(TranslationSearch().whyNone()).isEqualTo("No other release of this episode is known yet")
        assertThat(TranslationSearch(releases = 1).whyNone()).isEqualTo("1 release found, but no other English subtitles in them yet")
        assertThat(TranslationSearch(releases = 9, failed = 2, read = 3).whyNone()).contains("some releases couldn't be read")
        assertThat(TranslationSearch(releases = 9, read = 3).whyNone()).isEqualTo("Read 3 other English subtitle files: none is clearly closer to the Japanese")
        assertThat(TranslationSearch(releases = 9, read = 3, currentKeepsHonorifics = true).whyNone()).startsWith("These subtitles keep honorifics already")
        assertThat(TranslationSearch(releases = 9, read = 3, unfitting = "Fans").whyNone()).startsWith("Fans is closer")
    }

    @Test
    fun `track details`() {
        assertThat(PlayerTracks.detail(MimeTypes.AUDIO_FLAC, null, 6, -1, -1, forced = false, default = true)).isEqualTo("FLAC · 5.1 · default")
        assertThat(PlayerTracks.detail(MimeTypes.TEXT_SSA, null, -1, -1, -1, forced = false, default = false, label = "Forced")).isEqualTo("ASS · forced")
        assertThat(PlayerTracks.detail(MimeTypes.VIDEO_H265, null, -1, 1920, 1080, forced = false, default = false)).isEqualTo("1920×1080 · HEVC")
    }

    @Test
    fun `times and speeds`() {
        assertThat(formatClock(0)).isEqualTo("0:00")
        assertThat(formatClock(754_000)).isEqualTo("12:34")
        assertThat(formatClock(3_723_000)).isEqualTo("1:02:03")
        assertThat(formatDelta(-45_000)).isEqualTo("−0:45")
        assertThat(formatDelta(70_000)).isEqualTo("+1:10")
        assertThat(speedLabel(1f)).isEqualTo("1×")
        assertThat(speedLabel(1.25f)).isEqualTo("1.25×")
        assertThat(speedLabel(1.5f)).isEqualTo("1.5×")
    }

    @Test
    fun `frame file names are safe`() {
        assertThat(FrameCapture.safeName("Show: Part 2 · Episode 3 12.04")).isEqualTo("Show_ Part 2 · Episode 3 12.04")
        assertThat(FrameCapture.safeName("a/b\\c?")).isEqualTo("a_b_c_")
        assertThat(FrameCapture.safeName("   ")).isEqualTo("Nagare")
    }
}
