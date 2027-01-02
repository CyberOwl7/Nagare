package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SubtitleTextTest {
    private val ass = """
        [Script Info]
        Title: x
        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
        Dialogue: 0,0:00:03.50,0:00:05.00,Default,Tanaka,0,0,0,,{\i1}Well,{\i0} good morning,\NSuzuki-san.
        Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hello
        Dialogue: 0,0:00:01.00,0:00:02.00,Signs,,0,0,0,,School
        Dialogue: 0,0:00:01.00,0:00:02.00,OP Romaji,,0,0,0,,la la
        Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\p1}m 0 0 l 1 1
    """.trimIndent()
    private val srt = "1\r\n00:00:01,000 --> 00:00:02,000\r\n<i>Hello</i>\r\nthere\r\n\r\n2\r\n00:01:03,500 --> 00:01:05,000\r\nBye\r\n"

    @Test fun `reads the dialogue of an ASS file, without signs, songs and drawings`() {
        assertThat(SubtitleText.formatOf(ass)).isEqualTo(SubtitleText.Format.ASS)
        assertThat(SubtitleText.dialogue(ass)).containsExactly(
            SubtitleLine(1_000, "Hello"), SubtitleLine(3_500, "Well, good morning, Suzuki-san."),
        ).inOrder()
    }

    @Test fun `a service's dialogue counts though its style is called Subtitle, or every line has a place`() {
        val lines = List(60) { "Dialogue: 0,0:01:%02d.00,0:01:59.00,Subtitle,,0,0,0,,{\\pos(960,1000)}Line $it".format(it) }
        val content = "[Events]\n" + lines.joinToString("\n") + "\nDialogue: 0,0:01:00.00,0:01:59.00,Caption-2,,0,0,0,,Shop"
        assertThat(SubtitleText.dialogue(content).map { it.text }).containsExactlyElementsIn(List(60) { "Line $it" }).inOrder()
    }

    @Test fun `reads SubRip and WebVTT`() {
        val expected = listOf(SubtitleLine(1_000, "Hello there"), SubtitleLine(63_500, "Bye"))
        assertThat(SubtitleText.dialogue(srt)).isEqualTo(expected)
        val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000 align:start\nHello there\n\n01:03.500 --> 01:05.000\nBye\n"
        assertThat(SubtitleText.formatOf(vtt)).isEqualTo(SubtitleText.Format.VTT)
        assertThat(SubtitleText.dialogue(vtt)).isEqualTo(expected)
    }

    @Test fun `shifts every line, not before the start`() {
        val later = SubtitleText.shift(ass, 1_250)
        assertThat(later).contains("Dialogue: 0,0:00:04.75,0:00:06.25,Default,Tanaka,0,0,0,,{\\i1}Well,{\\i0} good morning,\\NSuzuki-san.")
        assertThat(SubtitleText.shift(srt, -2_000)).contains("00:00:00,000 --> 00:00:00,000")
        assertThat(SubtitleText.dialogue(SubtitleText.shift(srt, 500)).map { it.startMs }).containsExactly(1_500L, 64_000L).inOrder()
    }

    @Test fun `anything else isn't subtitles`() {
        assertThat(SubtitleText.formatOf("<html>Not found</html>")).isNull()
        assertThat(SubtitleText.dialogue("<html>Not found</html>")).isEmpty()
    }

    @Test(timeout = 20_000) fun `a file made to be slow to read isn't`() {
        val n = 400_000
        val cue = "00:00:01,000 --> 00:00:02,000\n"
        assertThat(SubtitleText.formatOf("1".repeat(n))).isNull()
        assertThat(SubtitleText.formatOf("00:00:01,000" + " ".repeat(n))).isNull()
        SubtitleText.dialogue(cue + "<".repeat(n))
        SubtitleText.dialogue(cue + "{\\".repeat(n))
        SubtitleText.dialogue("[Events]\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,," + "{".repeat(n))
    }

    @Test fun `a time too large to be one is passed over`() {
        val huge = "99999999999999999999:00:01"
        val file = "[Events]\nDialogue: 0,$huge.00,0:00:02.00,Default,,0,0,0,,Odd\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hello"
        assertThat(SubtitleText.dialogue(file)).containsExactly(SubtitleLine(1_000, "Hello"))
        assertThat(SubtitleText.shift(file, 1_000)).contains(huge)
    }
}
