package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import com.google.common.truth.Truth.assertThat
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.type.AssRenderType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.EOFException

/**
 * `player/subtitles.mkv` (ffmpeg): 20 s, a keyframe every 5 s, clusters of at most 2 s, AAC, and two subtitle tracks:
 * SRT at 1-9, 3-4, 7-8.5 and 13-14 s, ASS at 2-12 s.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MkvSubtitleCatchUpTest {
    private val file = javaClass.getResourceAsStream("/player/subtitles.mkv")!!.readBytes()

    /** The file with its index saying nothing usable about subtitles: CueRelativePosition renamed to Void. */
    private val withoutIndex = file.copyOf().also { bytes ->
        val cues = bytes.lastIndexOfId(0x1C, 0x53, 0xBB, 0x6B)
        for (i in cues until bytes.size - 1) {
            if (bytes[i] == 0xF0.toByte() && bytes[i + 1] in byteArrayOf(0x81.toByte(), 0x82.toByte(), 0x83.toByte())) bytes[i] = 0xEC.toByte()
        }
    }

    private fun ByteArray.lastIndexOfId(vararg id: Int) =
        (size - id.size downTo 0).first { i -> id.indices.all { this[i + it] == id[it].toByte() } }

    @Test
    fun `lines on screen where playback resumes are read`() {
        val p = Loader(file)
        p.seek(8_000)
        assertThat(p.starts(SRT).filter { it < 13_000 }).containsExactly(1_000L, 7_000L)
        assertThat(p.starts(ASS)).containsExactly(2_000L)
        assertThat(p.text(SRT, 1_000)).contains("A long line")
        assertThat(p.text(ASS, 2_000)).contains("A sign")
        // Two lines a few hundred bytes from each other, then back to the keyframe.
        assertThat(p.opened).hasSize(3)
    }

    @Test
    fun `the picture and sound start at the keyframe as before`() {
        for (bytes in listOf(file, withoutIndex)) {
            val p = Loader(bytes)
            p.seek(8_000)
            assertThat(p.video().first().timeMs).isEqualTo(5_000)
            assertThat(p.video()).hasSize(15 * 12)
            assertThat(p.starts(AUDIO).first()).isAtLeast(3_900)
            assertThat(p.starts(AUDIO)).isInStrictOrder()
        }
    }

    @Test
    fun `seeking goes by the video's index entries`() {
        val p = Loader(file)
        // The ASS and SRT lines are in the index too, in clusters without a keyframe.
        assertThat(p.seekMap!!.getSeekPoints(4_000_000).first.timeUs).isEqualTo(0)
        assertThat(p.seekMap!!.getSeekPoints(8_000_000).first.timeUs).isEqualTo(5_000_000)
    }

    @Test
    fun `lines that are over aren't fetched`() {
        val p = Loader(file)
        p.seek(16_000)
        assertThat(p.starts(SRT)).isEmpty()
        assertThat(p.starts(ASS)).isEmpty()
        assertThat(p.opened).hasSize(1)
    }

    @Test
    fun `subtitles shown later still need the lines of that much earlier`() {
        val p = Loader(file, delayMs = 3_000)
        p.seek(16_000)
        assertThat(p.starts(SRT)).containsExactly(13_000L)
    }

    @Test
    fun `without subtitles in the index the seconds before are read`() {
        val p = Loader(withoutIndex)
        p.seek(8_000)
        assertThat(p.starts(SRT).filter { it < 13_000 }).containsExactly(1_000L, 3_000L, 7_000L).inOrder()
        assertThat(p.starts(ASS)).containsExactly(2_000L)
    }

    @Test
    fun `a dropped connection on the way loses nothing`() {
        for (bytes in listOf(file, withoutIndex)) {
            val p = Loader(bytes, dropEvery = 700)
            p.seek(8_000)
            assertThat(p.starts(SRT)).containsAtLeast(1_000L, 7_000L, 13_000L)
            assertThat(p.starts(ASS)).containsExactly(2_000L)
            assertThat(p.video()).hasSize(15 * 12)
        }
    }

    @Test
    fun `playback goes on without lines whose data doesn't come`() {
        for (bytes in listOf(file, withoutIndex)) {
            // Every read of what's before the keyframe hangs for a while, then fails.
            val p = Loader(bytes)
            p.missingBefore = p.seekMap!!.getSeekPoints(8_000_000).first.position
            p.seek(8_000)
            assertThat(p.starts(SRT)).containsExactly(7_000L, 13_000L).inOrder()
            assertThat(p.video().first().timeMs).isEqualTo(5_000)
            assertThat(p.video()).hasSize(15 * 12)
            assertThat(p.failures).isEqualTo(2)
        }
    }

    @Test
    fun `nothing is fetched with the video's subtitles off`() {
        for (bytes in listOf(file, withoutIndex)) {
            val p = Loader(bytes)
            p.requests.wanted = false
            p.seek(8_000)
            assertThat(p.opened).hasSize(1)
            assertThat(p.video()).hasSize(15 * 12)
        }
    }

    @Test
    fun `only the requests for earlier lines are marked as optional`() {
        val p = Loader(file)
        p.seek(8_000)
        assertThat(p.optional).containsExactly(false, true, false).inOrder()
    }

    @Test
    fun `seeking again starts over`() {
        val p = Loader(file)
        p.seek(8_000, reads = 1)
        p.seek(0)
        assertThat(p.starts(SRT)).containsExactly(1_000L, 3_000L, 7_000L, 13_000L).inOrder()
        assertThat(p.video()).hasSize(20 * 12)
    }

    @Test
    fun `only so many requests are made, for the latest lines`() {
        val cues = (0 until 20).map { SubtitleCue(1, it.toLong(), it * 1000L, 100_000_000, it * 1_000_000L, 0) }
        val missed = SubtitleCatchUp.missed(cues, loadPosition = 19_000_000, fromUs = 50_000_000)
        assertThat(missed).isEqualTo(cues.subList(19 - SubtitleCatchUp.MAX_REQUESTS, 19))
    }

    @Test
    fun `a picture subtitle without an end stays until the next`() {
        val cues = listOf(5L, 20L, 30L).map { SubtitleCue(1, it, it * 1_000_000, null, it, 0) }
        assertThat(SubtitleCatchUp.missed(cues, loadPosition = 100, fromUs = 45_000_000)).containsExactly(cues[2])
    }

    private class Sample(val timeMs: Long, val flags: Int, val data: ByteArray)

    /** Loads like Media3's ProgressiveMediaPeriod: opened again wherever the extractor asks, or where a load failed. */
    private class Loader(private val bytes: ByteArray, delayMs: Long = 0, private val dropEvery: Int = Int.MAX_VALUE) : ExtractorOutput {
        val samples = mutableMapOf<Int, MutableList<Sample>>()
        val opened = mutableListOf<Long>()
        val optional = mutableListOf<Boolean>()
        var seekMap: SeekMap? = null
        val requests = CatchUpRequests()

        /** Data before this place never comes: a read of it fails after 3 s. */
        var missingBefore = 0L
        var failures = 0
        private var clockMs = 0L

        private val extractor = CatchUpMatroskaExtractor(
            IndexedMatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, AssHandler(AssRenderType.OVERLAY_OPEN_GL)),
            SubtitleLines(),
            requests,
            { clockMs },
        ) { delayMs * 1000 }

        init {
            extractor.init(this)
            load(0, Int.MAX_VALUE) { seekMap != null }
        }

        fun seek(ms: Long, reads: Int = Int.MAX_VALUE) {
            samples.values.forEach { it.clear() }
            opened.clear()
            optional.clear()
            val position = seekMap!!.getSeekPoints(ms * 1000).first.position
            extractor.seek(position, ms * 1000)
            load(position, reads) { false }
        }

        fun starts(track: Int) = samples[track].orEmpty().map { it.timeMs }

        /** What a SampleQueue keeps: nothing before the first keyframe. */
        fun video() = samples.getValue(VIDEO).dropWhile { it.flags and C.BUFFER_FLAG_KEY_FRAME == 0 }

        fun text(track: Int, ms: Long) = samples.getValue(track).first { it.timeMs == ms }.data.decodeToString()

        private fun load(from: Long, reads: Int, until: () -> Boolean) {
            val holder = PositionHolder().apply { position = from }
            var left = reads
            while (true) {
                opened += holder.position
                optional += requests.isOptional(holder.position)
                var at = holder.position.toInt()
                val end = if (dropEvery == Int.MAX_VALUE) Int.MAX_VALUE else at + dropEvery + opened.size
                val reader = DataReader { buffer, offset, length ->
                    if (at >= bytes.size) return@DataReader C.RESULT_END_OF_INPUT
                    if (at < missingBefore) {
                        clockMs += 3_000
                        failures++
                        throw java.io.IOException("no data")
                    }
                    if (at >= end) throw java.io.IOException("dropped")
                    val n = minOf(length, bytes.size - at, 50)
                    bytes.copyInto(buffer, offset, at, at + n)
                    at += n
                    n
                }
                val input = DefaultExtractorInput(reader, holder.position, bytes.size.toLong())
                var result = Extractor.RESULT_CONTINUE
                try {
                    while (result == Extractor.RESULT_CONTINUE && !until()) {
                        if (left-- == 0) return
                        result = extractor.read(input, holder)
                    }
                } catch (e: EOFException) {
                    throw e
                } catch (_: java.io.IOException) {
                    holder.position = input.position
                    continue
                }
                if (result != Extractor.RESULT_SEEK) return
            }
        }

        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private var pending = ByteArray(0)

            override fun format(format: Format) = Unit

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val buffer = ByteArray(length)
                val n = input.read(buffer, 0, length)
                if (n > 0) pending += buffer.copyOf(n)
                return n
            }

            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                val buffer = ByteArray(length)
                data.readBytes(buffer, 0, length)
                pending += buffer
            }

            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                val end = pending.size - offset
                samples.getOrPut(id) { mutableListOf() } += Sample(timeUs / 1000, flags, pending.copyOfRange(end - size, end))
            }
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    private companion object {
        const val VIDEO = 1
        const val AUDIO = 2
        const val SRT = 3
        const val ASS = 4
    }
}
