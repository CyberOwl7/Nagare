package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class TorrentFilesTest {
    @Test
    fun `parses common episode naming`() {
        val cases = mapOf(
            "[SubsPlease] Sousou no Frieren - 05 (1080p) [ABCD1234].mkv" to 5,
            "[Group] Show - 12v2 [1080p HEVC 10bit].mkv" to 12,
            "Show.S01E07.1080p.WEB-DL.x264-GRP.mkv" to 7,
            "Show S2E3 720p.mp4" to 3,
            "Show Episode 9 [BD 1080p].mkv" to 9,
            "[Group] One Piece - 1084 [1080p].mkv" to 1084,
            "[Group] Show [08] [1080p].mkv" to 8,
            "Show_11_[720p].mkv" to 11,
            "Show (2023) - 04 [1080p x265 10bit AAC 2.0].mkv" to 4,
        )
        cases.forEach { (name, ep) -> assertWithMessage(name).that(EpisodeNumberParser.parse(name)).isEqualTo(ep) }
    }

    @Test
    fun `a recap episode isn't read as its whole-number neighbour`() {
        assertThat(EpisodeNumberParser.parse("[G] Show - 05.5 [1080p].mkv")).isNotEqualTo(5)
        assertThat(EpisodeNumberParser.parse("Show.05.5.mkv")).isNotEqualTo(5)
        assertThat(EpisodeNumberParser.parse("Show.05.WEB-DL.mkv")).isEqualTo(5)
    }

    @Test
    fun `a batch named after its specials still picks episodes by number`() {
        val root = "[G] Show (Season 1 + OVA + Specials) [BD 1080p]"
        val files = listOf(
            TorrentFile(0, "$root/[G] Show - 04 [1080p].mkv", 1300),
            TorrentFile(1, "$root/[G] Show - 05 [1080p].mkv", 1000),
            TorrentFile(2, "$root/Specials/[G] Show - Special 01 [1080p].mkv", 900),
        )
        assertThat(TorrentFileSelector.select(files, null, null, 5)?.index).isEqualTo(1)
    }

    @Test
    fun `no episode number in movie names`() {
        assertThat(EpisodeNumberParser.parse("Movie (2019) [1080p BD x265 10bit].mkv")).isNull()
    }

    private val batch = listOf(
        TorrentFile(0, "Show/Extras/[G] Show - NCOP 01 [1080p].mkv", 100),
        TorrentFile(1, "Show/[G] Show - 01 [1080p].mkv", 1000),
        TorrentFile(2, "Show/[G] Show - 02 [1080p].mkv", 1100),
        TorrentFile(3, "Show/[G] Show - 02 [1080p].ass", 10),
        TorrentFile(4, "Show/[G] Show - 03 [1080p].mkv", 1200),
    )

    @Test
    fun `selects by file index, then name, then episode, then largest`() {
        assertThat(TorrentFileSelector.select(batch, 2, null, 3)?.index).isEqualTo(2)
        assertThat(TorrentFileSelector.select(batch, null, "[G] Show - 01 [1080p].mkv", 3)?.index).isEqualTo(1)
        assertThat(TorrentFileSelector.select(batch, null, null, 2)?.index).isEqualTo(2)
        assertThat(TorrentFileSelector.select(batch, null, null, 1)?.index).isEqualTo(1)
        assertThat(TorrentFileSelector.select(batch, null, null, 99)?.index).isEqualTo(4)
        assertThat(TorrentFileSelector.select(batch, null, null, null)?.index).isEqualTo(4)
    }

    @Test
    fun `magnet uri includes trackers`() {
        val magnet = StreamSource.Torrent("ABCDEF", trackers = listOf("udp://t.example:80/announce")).magnetUri("My Show")
        assertThat(magnet).isEqualTo("magnet:?xt=urn:btih:abcdef&dn=My%20Show&tr=udp%3A%2F%2Ft.example%3A80%2Fannounce")
    }
}
