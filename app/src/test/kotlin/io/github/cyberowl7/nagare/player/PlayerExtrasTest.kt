package io.github.cyberowl7.nagare.player

import androidx.media3.common.MimeTypes
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Subtitle files from the phone, panning a zoomed picture, and the release a stream's delay is kept for. */
class PlayerExtrasTest {
    @Test
    fun `subtitle files are recognised by extension`() {
        assertThat(subtitleMimeType("Show - 01.ASS")).isEqualTo(MimeTypes.TEXT_SSA)
        assertThat(subtitleMimeType("a.ssa")).isEqualTo(MimeTypes.TEXT_SSA)
        assertThat(subtitleMimeType("a.en.srt")).isEqualTo(MimeTypes.APPLICATION_SUBRIP)
        assertThat(subtitleMimeType("a.vtt")).isEqualTo(MimeTypes.TEXT_VTT)
        assertThat(subtitleMimeType("a.sup")).isNull()
        assertThat(subtitleMimeType("noextension")).isNull()
    }

    @Test
    fun `online subtitles are typed by the URL's extension, query left out, SubRip without one`() {
        assertThat(onlineSubtitleMimeType("https://s.example/a.vtt")).isEqualTo(MimeTypes.TEXT_VTT)
        assertThat(onlineSubtitleMimeType("https://s.example/a.ASS?token=1")).isEqualTo(MimeTypes.TEXT_SSA)
        assertThat(onlineSubtitleMimeType("https://s.example/a.ttml")).isEqualTo(MimeTypes.APPLICATION_TTML)
        assertThat(onlineSubtitleMimeType("https://subs.example/en/download/file/1234")).isEqualTo(MimeTypes.APPLICATION_SUBRIP)
        assertThat(onlineSubtitleMimeType("https://subs.v1.example/file")).isEqualTo(MimeTypes.APPLICATION_SUBRIP)
    }

    @Test
    fun `a zoomed picture moves only as far as the zoom adds`() {
        assertThat(panLimits(1000, 500, 1f)).isEqualTo(0f to 0f)
        assertThat(panLimits(1000, 500, 2f)).isEqualTo(500f to 250f)
        assertThat(panLimits(1000, 500, 0.5f)).isEqualTo(0f to 0f)
    }

    @Test
    fun `a delay is kept by release group, else by torrent`() {
        val torrent = PlaybackRequest(1, 1, "Show · Episode 1", infoHash = "A".repeat(40), fileNameHint = "[SubsPlease] Show - 01 (1080p).mkv")
        assertThat(PlayerViewModel.releaseOf(torrent)).isEqualTo("group:subsplease")
        assertThat(PlayerViewModel.releaseOf(torrent.copy(releaseGroup = "Erai-raws"))).isEqualTo("group:erai-raws")
        assertThat(PlayerViewModel.releaseOf(torrent.copy(fileNameHint = null))).isEqualTo("torrent:" + "a".repeat(40))
        assertThat(PlayerViewModel.releaseOf(PlaybackRequest(1, 1, "x", url = "https://example.com/v.mkv"))).isNull()
    }
}
