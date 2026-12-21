package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueEncoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/** A subtitle line as Media3's text renderer reads it: its time, and its encoded cues ([CueEncoder]). */
internal class SubtitleLine(val startUs: Long, val endUs: Long, val data: ByteArray) {
    /** The same line read again, whatever its end: a sample queue's copy doesn't say. */
    override fun equals(other: Any?) = other is SubtitleLine && startUs == other.startUs && data.contentEquals(other.data)

    override fun hashCode() = 31 * startUs.hashCode() + data.contentHashCode()
}

/**
 * The lines loaded so far of subtitles drawn by Media3 (SRT, WebVTT, ASS in the Static mode), per track.
 *
 * After a seek within what's buffered, Media3 reads a track on from the last line that started before it, so an earlier
 * one still showing is lost when lines overlap. [CatchUpStream] gives it those from here. libass (the other ASS modes)
 * keeps every line itself. Written on the loading threads, read on the playback thread.
 */
@OptIn(UnstableApi::class)
class SubtitleLines {
    private class Track {
        /** In the order they were loaded. */
        val lines = LinkedHashSet<SubtitleLine>()
        var bytes = 0L
    }

    private val tracks = mutableMapOf<String, Track>()

    /** How long the line being written out shows; see [embedded]. */
    private var writingDurationUs = C.TIME_UNSET

    /** Forgets every line, for another video or subtitle file: their tracks can have the same IDs. */
    @Synchronized
    fun clear() = tracks.clear()

    @Synchronized
    internal fun clear(track: String) {
        tracks -= track
    }

    @Synchronized
    internal fun add(track: String, line: SubtitleLine) {
        val t = tracks.getOrPut(track) { Track() }
        // False when it's read again after a seek.
        if (!t.lines.add(line)) return
        t.bytes += line.data.size
        val oldest = t.lines.iterator()
        while (t.bytes > MAX_TRACK_BYTES && t.lines.size > 1) {
            t.bytes -= oldest.next().data.size
            oldest.remove()
        }
    }

    /** The lines of [track] that started before [beforeUs] and still show after [fromUs], in order. */
    @Synchronized
    internal fun showing(track: String, fromUs: Long, beforeUs: Long): List<SubtitleLine> =
        tracks[track]?.lines.orEmpty().filter { it.startUs < beforeUs && it.endUs > fromUs }.sortedBy { it.startUs }

    /** [parsers] for subtitle files of their own (from the phone, online), whose lines are remembered. */
    fun external(parsers: SubtitleParser.Factory): SubtitleParser.Factory = object : SubtitleParser.Factory by parsers {
        override fun create(format: Format): SubtitleParser {
            val parser = parsers.create(format)
            val track = format.id?.let(::trackKey)
            if (track == null || parsers.getCueReplacementBehavior(format) != Format.CUE_REPLACEMENT_BEHAVIOR_MERGE) return parser
            clear(track)
            val encoder = CueEncoder()
            return parser.onEach { cues ->
                if (cues.startTimeUs != C.TIME_UNSET && cues.durationUs != C.TIME_UNSET) {
                    add(track, SubtitleLine(cues.startTimeUs, cues.endTimeUs, encoder.encode(cues.cues, cues.durationUs)))
                }
            }
        }
    }

    /** [parsers] for the subtitles inside a video file; [recording] remembers the lines, whose time only it knows. */
    internal fun embedded(parsers: SubtitleParser.Factory): SubtitleParser.Factory = object : SubtitleParser.Factory by parsers {
        override fun create(format: Format): SubtitleParser = parsers.create(format).onEach { writingDurationUs = it.durationUs }
    }

    /** [output] of a subtitle track inside a video file, with the lines written to it remembered. */
    internal fun recording(output: TrackOutput): TrackOutput = RecordingTrack(output)

    private inner class RecordingTrack(private val output: TrackOutput) : TrackOutput {
        private var track: String? = null
        private var known = false
        private var data = ByteArray(0)

        override fun durationUs(durationUs: Long) = output.durationUs(durationUs)

        override fun format(format: Format) {
            val id = format.id?.let(::trackKey)
            // A new output is a file opened afresh.
            if (!known && id != null) clear(id)
            known = true
            track = id.takeIf {
                format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES &&
                    format.cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
            }
            output.format(format)
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            output.sampleData(input, length, allowEndOfInput, sampleDataPart)

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            // Media3 writes each line's cues in one piece, right before its time.
            if (track != null) this.data = data.data.copyOfRange(data.position, data.position + length)
            output.sampleData(data, length, sampleDataPart)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val durationUs = writingDurationUs
            writingDurationUs = C.TIME_UNSET
            track?.takeIf { durationUs != C.TIME_UNSET && data.size == size }?.let { add(it, SubtitleLine(timeUs, timeUs + durationUs, data)) }
            output.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }
    }

    internal companion object {
        const val MAX_TRACK_BYTES = 4 * 1024 * 1024L

        /** Media3 puts "0:" and the like before a track's ID once a subtitle file is loaded next to the video. */
        fun trackKey(formatId: String) = formatId.substringAfterLast(':')
    }
}

/** This parser, with [action] called for each line before it's passed on. */
@OptIn(UnstableApi::class)
private fun SubtitleParser.onEach(action: (CuesWithTiming) -> Unit): SubtitleParser {
    val parser = this
    return object : SubtitleParser {
        override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) =
            parser.parse(data, offset, length, outputOptions) { cues ->
                action(cues)
                output.accept(cues)
            }

        override fun getCueReplacementBehavior(): Int = parser.cueReplacementBehavior

        override fun reset() = parser.reset()
    }
}

/**
 * [stream] of the subtitle track [track], which after a start at some position ([startAt]) first gives the lines of
 * [lines] already showing there. Those [stream] has as well are left out of it, so none shows twice.
 */
@OptIn(UnstableApi::class)
internal class CatchUpStream(
    val stream: SampleStream,
    private val track: String,
    private val lines: SubtitleLines,
    private val delayUs: () -> Long,
) : SampleStream by stream {
    private var startUs = 0L
    private var pending = ArrayDeque<SubtitleLine>()
    private val given = mutableListOf<SubtitleLine>()

    /** Reading goes on from [positionUs], in the stream's own time. */
    fun startAt(positionUs: Long) {
        startUs = positionUs
        given.clear()
        // Subtitles shown later than the picture: the ones of that much earlier are still to come.
        pending = ArrayDeque(lines.showing(track, positionUs - delayUs().coerceAtLeast(0), positionUs))
    }

    override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
        if (readFlags != 0) return stream.readData(formatHolder, buffer, readFlags)
        pending.removeFirstOrNull()?.let { line ->
            given += line
            buffer.setFlags(C.BUFFER_FLAG_KEY_FRAME)
            buffer.timeUs = line.startUs
            buffer.ensureSpaceForWrite(line.data.size)
            buffer.data!!.put(line.data)
            return C.RESULT_BUFFER_READ
        }
        val result = stream.readData(formatHolder, buffer, readFlags)
        if (result == C.RESULT_BUFFER_READ && !buffer.isEndOfStream && buffer.timeUs < startUs && given.isNotEmpty()) {
            val written = buffer.data!!.duplicate().apply { flip() }
            val line = SubtitleLine(buffer.timeUs, C.TIME_UNSET, ByteArray(written.remaining()).also(written::get))
            if (line in given) {
                buffer.clear()
                return C.RESULT_NOTHING_READ
            }
        }
        return result
    }
}
