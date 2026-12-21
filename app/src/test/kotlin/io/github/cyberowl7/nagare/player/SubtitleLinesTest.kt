package io.github.cyberowl7.nagare.player

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueEncoder
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import com.google.common.truth.Truth.assertThat
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Media3's own text renderer, given a track that a seek reads on from the last line started, as its sample queue does. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SubtitleLinesTest {
    private val lines = SubtitleLines()
    private val delay = SubtitleDelay()
    private var shown = emptyList<String>()
    private val renderer = DelayedTextRenderer(
        TextRenderer(
            object : TextOutput {
                @Deprecated("Deprecated in Java")
                override fun onCues(cues: List<Cue>) = Unit
                override fun onCues(cueGroup: CueGroup) {
                    shown = cueGroup.cues.map { it.text.toString() }
                }
            },
            null as Looper?,
        ),
        delay,
        lines,
    )
    private val format = Format.Builder().setId("1:file").setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
        .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE).build()

    /** Loads [srt] as a file of its own, as Media3's SubtitleExtractor would: its lines in order. */
    private fun load(srt: String): Queue {
        val samples = mutableListOf<SubtitleLine>()
        val source = Format.Builder().setId("file").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build()
        lines.external(DefaultSubtitleParserFactory()).create(source)
            .parse(srt.toByteArray(), SubtitleParser.OutputOptions.allCues()) {
                samples += SubtitleLine(it.startTimeUs, it.endTimeUs, CueEncoder().encode(it.cues, it.durationUs))
            }
        return Queue(samples)
    }

    private fun enable(queue: Queue, ms: Long) {
        queue.seek(ms)
        renderer.enable(
            RendererConfiguration.DEFAULT, arrayOf(format), queue, OFFSET + ms * 1000, false, true, OFFSET, OFFSET,
            MediaSource.MediaPeriodId(Any()),
        )
        renderer.start()
        render(ms)
    }

    private fun seek(queue: Queue, ms: Long) {
        queue.seek(ms)
        renderer.resetPosition(OFFSET + ms * 1000)
        render(ms)
    }

    private fun render(ms: Long) = repeat(10) { renderer.render(OFFSET + ms * 1000, 0) }

    @Test
    fun `every line on screen shows after a skip, once`() {
        val queue = load(OVERLAPPING)
        enable(queue, 0)
        assertThat(shown).isEmpty()
        seek(queue, 8_000)
        assertThat(shown).containsExactly("Long", "Two at once")
        seek(queue, 3_500)
        assertThat(shown).containsExactly("Long", "Short")
        seek(queue, 13_500)
        assertThat(shown).containsExactly("Later")
        seek(queue, 11_000)
        assertThat(shown).isEmpty()
    }

    @Test
    fun `turning the track on mid-line shows every line too`() {
        enable(load(OVERLAPPING), 8_000)
        assertThat(shown).containsExactly("Long", "Two at once")
    }

    @Test
    fun `a delay keeps the lines of that much earlier`() {
        delay.ms = 6_000
        val queue = load(OVERLAPPING)
        enable(queue, 0)
        // Shows what's at 8.2 s, long before the last line started.
        seek(queue, 14_200)
        assertThat(shown).containsExactly("Long", "Two at once")
    }

    @Test
    fun `lines show and go as before when nothing overlaps`() {
        val queue = load(OVERLAPPING)
        enable(queue, 0)
        val seen = (0L..15_000L step 500).map { render(it); it to shown }.toMap()
        assertThat(seen[500]).isEmpty()
        assertThat(seen[1_000]).containsExactly("Long")
        assertThat(seen[3_000]).containsExactly("Long", "Short")
        assertThat(seen[5_000]).containsExactly("Long")
        assertThat(seen[10_000]).isEmpty()
        assertThat(seen[13_000]).containsExactly("Later")
    }

    @Test
    fun `another file starts without the lines of the one before`() {
        enable(load(OVERLAPPING), 8_000)
        renderer.stop()
        renderer.disable()
        shown = emptyList()
        lines.clear()
        // Its track is picked before any of it is loaded.
        enable(Queue(emptyList()), 8_000)
        assertThat(shown).isEmpty()
    }

    @Test
    fun `the player gets back the stream it gave`() {
        val queue = load(OVERLAPPING)
        enable(queue, 0)
        assertThat(renderer.stream).isSameInstanceAs(queue)
    }

    @Test
    fun `lines inside an mkv are remembered with their times, once`() {
        val file = javaClass.getResourceAsStream("/player/subtitles.mkv")!!.readBytes()
        val extractor = CatchUpMatroskaExtractor(
            IndexedMatroskaExtractor(lines.embedded(DefaultSubtitleParserFactory()), AssHandler(AssRenderType.CUES)), lines,
        ) { 0 }
        extractor.init(
            object : ExtractorOutput {
                override fun track(id: Int, type: Int): TrackOutput = DiscardingTrackOutput()
                override fun endTracks() = Unit
                override fun seekMap(seekMap: SeekMap) = Unit
            },
        )
        repeat(2) { round ->
            if (round > 0) extractor.seek(0, 0)
            val holder = PositionHolder()
            var result = Extractor.RESULT_SEEK
            while (result == Extractor.RESULT_SEEK) {
                var at = holder.position.toInt()
                val reader = DataReader { buffer, offset, length ->
                    if (at == file.size) return@DataReader C.RESULT_END_OF_INPUT
                    val n = minOf(length, file.size - at)
                    file.copyInto(buffer, offset, at, at + n)
                    at += n
                    n
                }
                val input = DefaultExtractorInput(reader, holder.position, file.size.toLong())
                do result = extractor.read(input, holder) while (result == Extractor.RESULT_CONTINUE)
            }
        }
        assertThat(lines.showing("3", 8_000_000, 8_000_000).map { it.startUs to it.endUs })
            .containsExactly(1_000_000L to 9_000_000L, 7_000_000L to 8_500_000L).inOrder()
        assertThat(lines.showing("4", 8_000_000, 8_000_000).map { it.startUs to it.endUs }).containsExactly(2_000_000L to 12_000_000L)
    }

    /** A sample queue with everything loaded. */
    private class Queue(private val samples: List<SubtitleLine>) : SampleStream {
        private var next = 0

        fun seek(ms: Long) {
            next = samples.indexOfLast { it.startUs <= ms * 1000 }.coerceAtLeast(0)
        }

        override fun isReady() = true
        override fun maybeThrowError() = Unit
        override fun skipData(positionUs: Long) = 0
        override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
            val sample = samples.getOrNull(next++) ?: return C.RESULT_NOTHING_READ
            buffer.timeUs = sample.startUs
            buffer.ensureSpaceForWrite(sample.data.size)
            buffer.data!!.put(sample.data)
            return C.RESULT_BUFFER_READ
        }
    }

    private companion object {
        const val OFFSET = 1_000_000_000_000L

        val OVERLAPPING = """
            1
            00:00:01,000 --> 00:00:09,000
            Long

            2
            00:00:03,000 --> 00:00:04,000
            Short

            3
            00:00:07,000 --> 00:00:08,500
            Two at once

            4
            00:00:13,000 --> 00:00:14,000
            Later

        """.trimIndent()
    }
}
