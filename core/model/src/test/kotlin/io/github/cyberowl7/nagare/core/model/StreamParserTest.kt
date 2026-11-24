package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StreamParserTest {
    @Test
    fun `parses torrentio style batch stream`() {
        val parsed = StreamParser.parse(
            name = "Torrentio\n1080p",
            title = "[Group] Show Season 1 [1080p HEVC 10bit Dual Audio] (Batch)\n" +
                "[Group] Show - 03 [1080p HEVC 10bit].mkv\n👤 54 💾 1.45 GB ⚙️ NyaaSi\nMulti Subs",
        )
        assertThat(parsed.quality).isEqualTo(Quality.P1080)
        assertThat(parsed.seeders).isEqualTo(54)
        assertThat(parsed.sizeBytes).isEqualTo((1.45 * (1L shl 30)).toLong())
        assertThat(parsed.provider).isEqualTo("NyaaSi")
        assertThat(parsed.releaseGroup).isEqualTo("Group")
        assertThat(parsed.torrentName).startsWith("[Group] Show Season 1")
        assertThat(parsed.fileName).isEqualTo("[Group] Show - 03 [1080p HEVC 10bit].mkv")
        assertThat(parsed.tags).containsAtLeast(
            StreamTag.HEVC, StreamTag.TEN_BIT, StreamTag.DUAL_AUDIO, StreamTag.MULTI_SUBS, StreamTag.BATCH,
        )
    }

    @Test
    fun `single file torrent has no file line`() {
        val parsed = StreamParser.parse(
            name = "Torrentio\n720p",
            title = "[SubsPlease] Show - 12 (720p) [ABCDEF12].mkv\n👤 210 💾 350 MB ⚙️ NyaaSi",
        )
        assertThat(parsed.quality).isEqualTo(Quality.P720)
        assertThat(parsed.seeders).isEqualTo(210)
        assertThat(parsed.sizeBytes).isEqualTo(350L shl 20)
        assertThat(parsed.fileName).isNull()
        assertThat(parsed.releaseGroup).isEqualTo("SubsPlease")
        assertThat(parsed.tags).doesNotContain(StreamTag.BATCH)
    }

    @Test
    fun `filename hint wins over title lines`() {
        val parsed = StreamParser.parse("X\n4k", "Torrent name\n👤 1", filenameHint = "Show.S01E02.2160p-GRP.mkv")
        assertThat(parsed.quality).isEqualTo(Quality.P2160)
        assertThat(parsed.fileName).isEqualTo("Show.S01E02.2160p-GRP.mkv")
        assertThat(parsed.releaseGroup).isEqualTo("GRP")
    }

    @Test
    fun `detects cached debrid streams`() {
        assertThat(StreamParser.isCached("[RD+] Torrentio\n1080p")).isTrue()
        assertThat(StreamParser.isCached("[TB⚡] Comet 1080p")).isTrue()
        assertThat(StreamParser.isCached("Torrentio\n1080p")).isFalse()
    }

    @Test
    fun `unknown quality and missing stats`() {
        val parsed = StreamParser.parse("Addon", "Some file")
        assertThat(parsed.quality).isEqualTo(Quality.UNKNOWN)
        assertThat(parsed.seeders).isNull()
        assertThat(parsed.sizeBytes).isNull()
    }

    @Test
    fun `parses sizes in all units`() {
        assertThat(StreamParser.parseSize("1,024", "MB")).isEqualTo(1024L shl 20)
        assertThat(StreamParser.parseSize("2", "GiB")).isEqualTo(2L shl 30)
        assertThat(StreamParser.parseSize("x", "GB")).isNull()
    }
}
