package io.github.cyberowl7.nagare.player

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.EbmlProcessor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

/**
 * ass-media's `withAssMkvSupport`, with MKV files read by [CatchUpMatroskaExtractor], so a line already on screen where
 * playback resumes (or lands after a seek) shows at once, and its lines remembered in [lines]. [subtitleDelayUs] is how much later subtitles are shown.
 */
@OptIn(UnstableApi::class)
fun ExtractorsFactory.withSubtitleCatchUp(
    subtitleParsers: SubtitleParser.Factory,
    assHandler: AssHandler,
    lines: SubtitleLines,
    requests: CatchUpRequests,
    subtitleDelayUs: () -> Long,
): ExtractorsFactory = ExtractorsFactory {
    createExtractors().map { extractor ->
        if (extractor is MatroskaExtractor) {
            CatchUpMatroskaExtractor(IndexedMatroskaExtractor(lines.embedded(subtitleParsers), assHandler), lines, requests, subtitleDelayUs = subtitleDelayUs)
        } else {
            extractor
        }
    }.toTypedArray()
}

/** What the player and [CatchUpMatroskaExtractor] tell each other; used from several threads. */
class CatchUpRequests {
    /** Whether the video's own subtitles are on; there's nothing to go back for otherwise. */
    @Volatile var wanted = true

    /** Where the extractor reads next only for subtitles that playback can do without; -1 when it doesn't. */
    @Volatile internal var position = -1L

    /** Whether a request at [position] is only for such subtitles, and so shouldn't wait long for its data. */
    fun isOptional(position: Long) = position == this.position

    companion object {
        /** How long playback may be held up by going back for subtitles. */
        const val MAX_WAIT_MS = 5_000L
    }
}

/** A subtitle block as the file's index (Cues) lists it; [ticks] is its time in the file's own unit. */
internal data class SubtitleCue(
    val track: Long,
    val ticks: Long,
    val startUs: Long,
    /** Null when the index doesn't say how long it shows. */
    val endUs: Long?,
    /** Where its cluster starts in the file. */
    val clusterPosition: Long,
    /** Where the block is within the cluster's content. */
    val relativePosition: Long,
) {
    /** The earliest the block can start: after the cluster's ID (4 bytes) and its size (1 to 8 bytes). */
    val position: Long get() = clusterPosition + 5 + relativePosition
}

/** Which parts of a file to go back for, so no subtitle is missed when it's read from the middle. */
internal object SubtitleCatchUp {
    /** A block this close ahead is read through to; further needs a new request. */
    const val READ_THROUGH_BYTES = 256 * 1024L

    /** At most this many separate requests before playback starts, and this many blocks. */
    const val MAX_REQUESTS = 8
    const val MAX_BLOCKS = 200

    /** How far back a line with no known end is still looked for. */
    const val UNKNOWN_END_US = 10_000_000L
    const val LAST_LINE_US = 60_000_000L

    /** Without subtitles in the index: read from this much earlier, for at most this many bytes. */
    const val PREROLL_US = 6_000_000L
    const val PREROLL_BYTES = 8 * 1024 * 1024L

    /** The blocks of [cues] before [loadPosition] (so they won't be read) still to show at or after [fromUs], in file order. */
    fun missed(cues: List<SubtitleCue>, loadPosition: Long, fromUs: Long): List<SubtitleCue> {
        val skipped = cues.filter { it.clusterPosition < loadPosition }
        // Picture subtitles stay until the next block, whose start is all the index has.
        val last = skipped.filter { it.endUs == null && it.startUs <= fromUs }.groupBy { it.track }.values.map { t -> t.maxBy { it.startUs } }.toSet()
        val wanted = skipped.filter { cue ->
            when {
                cue.endUs != null -> cue.endUs > fromUs
                cue in last -> cue.startUs > fromUs - LAST_LINE_US
                else -> cue.startUs > fromUs - UNKNOWN_END_US
            }
        }.distinctBy { it.position }.sortedBy { it.position }.takeLast(MAX_BLOCKS)
        var requests = 1
        var first = wanted.size
        while (first > 0) {
            val gap = if (first < wanted.size) wanted[first].position - wanted[first - 1].position else 0
            if (gap > READ_THROUGH_BYTES && ++requests > MAX_REQUESTS) break
            first--
        }
        return wanted.drop(first)
    }

    /** Where to start reading instead of [loadPosition], among the index's [points] (time to position); null for there. */
    fun prerollStart(points: List<Pair<Long, Long>>, loadPosition: Long, fromUs: Long): Long? {
        val before = points.filter { (_, position) -> position in (loadPosition - PREROLL_BYTES) until loadPosition }
        return (before.lastOrNull { (timeUs, _) -> timeUs <= fromUs - PREROLL_US } ?: before.firstOrNull())?.second
    }
}

/** A block found in the bytes at [SubtitleCue.position]: [offset] into them, [length] bytes long. */
internal class FoundBlock(val offset: Int, val length: Int, val relativeTicks: Int)

/** Just enough EBML to find one block and hand it over as a cluster of its own. */
internal object MkvBlocks {
    /** Bytes that surely hold a block's headers, wherever within them it starts. */
    const val HEADER_WINDOW = 40
    const val MAX_BLOCK_BYTES = 4 * 1024 * 1024

    private const val BLOCK_GROUP = 0xA0
    private const val BLOCK = 0xA1
    private const val SIMPLE_BLOCK = 0xA3

    private class Varint(val value: Long, val length: Int)

    private fun varint(data: ByteArray, at: Int): Varint? {
        if (at >= data.size) return null
        val first = data[at].toInt() and 0xFF
        if (first == 0) return null
        val length = Integer.numberOfLeadingZeros(first) - 23
        if (at + length > data.size) return null
        var value = (first and (0xFF shr length)).toLong()
        for (i in 1 until length) value = (value shl 8) or (data[at + i].toLong() and 0xFF)
        return Varint(value, length)
    }

    /**
     * The block of [track] in [window], the bytes at [SubtitleCue.position]. The size field of its cluster is 1 to 8 bytes
     * long and wasn't read, so the block starts at one of the first 8 bytes: the one whose headers fit together.
     */
    fun find(window: ByteArray, track: Long): FoundBlock? = (0 until 8).firstNotNullOfOrNull { at(window, it, track) }

    private fun at(window: ByteArray, offset: Int, track: Long): FoundBlock? {
        val id = window.getOrNull(offset)?.toInt()?.and(0xFF) ?: return null
        if (id != BLOCK_GROUP && id != SIMPLE_BLOCK) return null
        val size = varint(window, offset + 1) ?: return null
        if (size.value !in 4..MAX_BLOCK_BYTES) return null
        var content = offset + 1 + size.length
        val length = 1 + size.length + size.value.toInt()
        if (id == BLOCK_GROUP) {
            if (window.getOrNull(content)?.toInt()?.and(0xFF) != BLOCK) return null
            val block = varint(window, content + 1) ?: return null
            if (block.value < 4 || 1 + block.length + block.value > size.value) return null
            content += 1 + block.length
        }
        val number = varint(window, content)?.takeIf { it.value == track } ?: return null
        val time = content + number.length
        if (time + 1 >= window.size) return null
        return FoundBlock(offset, length, (window[time].toInt() shl 8) or (window[time + 1].toInt() and 0xFF))
    }

    /** [block] (a whole BlockGroup or SimpleBlock element) in a cluster whose time is [clusterTicks]. */
    fun cluster(clusterTicks: Long, block: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(block.size + 24)
        fun long(v: Long, first: Int = 0) { for (i in first until 8) out.write((v ushr (56 - 8 * i)).toInt() and 0xFF) }
        out.write(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75))
        out.write(0x01)
        long(10L + block.size, first = 1)
        out.write(0xE7)
        out.write(0x88)
        long(clusterTicks)
        out.write(block)
        return out.toByteArray()
    }
}

/**
 * ass-media's MKV extractor, which also keeps what the file's index says about subtitles, and seeks by the video's index
 * entries alone: Media3 1.8 mixes in every track's, and one of a subtitle can lead to a cluster without a keyframe, where
 * the picture has to wait for the next.
 */
@OptIn(UnstableApi::class)
internal class IndexedMatroskaExtractor(
    subtitleParsers: SubtitleParser.Factory,
    assHandler: AssHandler,
) : AssMatroskaExtractor(subtitleParsers, assHandler) {
    private class TrackPosition(var track: Long = 0, var cluster: Long = -1, var relative: Long = -1, var duration: Long = -1)
    private class Point(var ticks: Long = 0, val positions: MutableList<TrackPosition> = mutableListOf())

    private val points = mutableListOf<Point>()
    private val trackTypes = mutableMapOf<Long, Long>()
    private var trackNumber = 0L
    private var trackType = 0L
    private var segmentStart = 0L
    private var nsPerTick = 1_000_000L

    /** Subtitle blocks the index can lead to; empty when it lists none. */
    var subtitleCues: List<SubtitleCue> = emptyList()
        private set

    /** Time (µs) and file position of the index entries used for seeking. */
    var seekPoints: List<Pair<Long, Long>> = emptyList()
        private set

    val hasSubtitles: Boolean get() = SUBTITLE in trackTypes.values

    private fun toUs(ticks: Long) = ticks * nsPerTick / 1000

    override fun getElementType(id: Int): Int = when (id) {
        ID_CUE_TRACK, ID_CUE_RELATIVE_POSITION, ID_CUE_DURATION -> EbmlProcessor.ELEMENT_TYPE_UNSIGNED_INT
        else -> super.getElementType(id)
    }

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        when (id) {
            // Passed on at the end of the index (see passOnIndex).
            ID_CUE_POINT -> { points += Point(); return }
            ID_CUE_TRACK_POSITIONS -> { points.lastOrNull()?.positions?.add(TrackPosition()); return }
            ID_CUES -> points.clear()
            ID_SEGMENT -> segmentStart = contentPosition
            ID_TRACK_ENTRY -> { trackNumber = 0; trackType = 0 }
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun integerElement(id: Int, value: Long) {
        val point = points.lastOrNull()
        val position = point?.positions?.lastOrNull()
        when (id) {
            ID_CUE_TIME -> { point?.ticks = value; return }
            ID_CUE_TRACK -> { position?.track = value; return }
            ID_CUE_CLUSTER_POSITION -> { position?.cluster = value; return }
            ID_CUE_RELATIVE_POSITION -> { position?.relative = value; return }
            ID_CUE_DURATION -> { position?.duration = value; return }
            ID_TIMECODE_SCALE -> nsPerTick = value
            ID_TRACK_NUMBER -> trackNumber = value
            ID_TRACK_TYPE -> trackType = value
        }
        super.integerElement(id, value)
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_CUE_POINT, ID_CUE_TRACK_POSITIONS -> return
            ID_TRACK_ENTRY -> trackTypes[trackNumber] = trackType
            ID_CUES -> passOnIndex()
        }
        super.endMasterElement(id)
    }

    private fun passOnIndex() {
        val usable = points.mapNotNull { p ->
            val positions = p.positions.filter { it.cluster >= 0 }
            val used = positions.firstOrNull { trackTypes[it.track] == VIDEO } ?: positions.firstOrNull() ?: return@mapNotNull null
            p.ticks to used
        }
        val seekable = usable.filter { (_, p) -> trackTypes[p.track] == VIDEO }.ifEmpty { usable }
        for ((ticks, p) in seekable) {
            super.startMasterElement(ID_CUE_POINT, 0, 0)
            super.integerElement(ID_CUE_TIME, ticks)
            super.integerElement(ID_CUE_CLUSTER_POSITION, p.cluster)
        }
        seekPoints = seekable.map { (ticks, p) -> toUs(ticks) to segmentStart + p.cluster }
        subtitleCues = points.flatMap { point ->
            point.positions.filter { trackTypes[it.track] == SUBTITLE && it.cluster >= 0 && it.relative >= 0 }.map {
                SubtitleCue(
                    track = it.track,
                    ticks = point.ticks,
                    startUs = toUs(point.ticks),
                    endUs = if (it.duration > 0) toUs(point.ticks + it.duration) else null,
                    clusterPosition = segmentStart + it.cluster,
                    relativePosition = it.relative,
                )
            }
        }
        points.clear()
    }

    private companion object {
        const val VIDEO = 1L
        const val SUBTITLE = 17L

        const val ID_SEGMENT = 0x18538067
        const val ID_TIMECODE_SCALE = 0x2AD7B1
        const val ID_TRACK_ENTRY = 0xAE
        const val ID_TRACK_NUMBER = 0xD7
        const val ID_TRACK_TYPE = 0x83
        const val ID_CUES = 0x1C53BB6B
        const val ID_CUE_POINT = 0xBB
        const val ID_CUE_TIME = 0xB3
        const val ID_CUE_TRACK_POSITIONS = 0xB7
        const val ID_CUE_TRACK = 0xF7
        const val ID_CUE_CLUSTER_POSITION = 0xF1
        const val ID_CUE_RELATIVE_POSITION = 0xF0
        const val ID_CUE_DURATION = 0xB2
    }
}

/**
 * Reads an MKV with [mkv], and after a seek first goes back for the subtitles that started before the place it seeks to.
 *
 * An MKV stores a line once, where it starts. Playback from the middle reads from the last keyframe on, so a line that
 * started before it and is still on screen was never read, and showed only after skipping back past its start. The index
 * of most files lists every line, so just those blocks are fetched, a few hundred bytes each. For a file whose index
 * doesn't, the few seconds before the keyframe are read too, for their subtitles only. Playback goes on without them
 * when they take more than [CatchUpRequests.MAX_WAIT_MS] (a torrent's piece no peer has).
 */
@OptIn(UnstableApi::class)
internal class CatchUpMatroskaExtractor(
    private val mkv: IndexedMatroskaExtractor,
    private val lines: SubtitleLines,
    private val requests: CatchUpRequests = CatchUpRequests(),
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
    private val subtitleDelayUs: () -> Long,
) : Extractor {
    private var output: PausableOutput? = null
    private var seekTimeUs = 0L

    /** Blocks still to go back for. */
    private val missed = ArrayDeque<SubtitleCue>()

    /** Where to read earlier from, until that's been reached. */
    private var prerollFrom = UNSET

    /** Reading the seconds before [resumeAt] for their subtitles. */
    private var prerolling = false

    /** Where the seek was to, until reading is back there. */
    private var resumeAt = UNSET

    /** When going back for subtitles started. */
    private var startedMs = UNSET

    override fun sniff(input: ExtractorInput): Boolean = mkv.sniff(input)

    override fun init(output: ExtractorOutput) = mkv.init(PausableOutput(output, lines).also { this.output = it })

    override fun getUnderlyingImplementation(): Extractor = mkv

    override fun release() = mkv.release()

    override fun seek(position: Long, timeUs: Long) {
        mkv.seek(position, timeUs)
        seekTimeUs = timeUs
        stopCatchingUp()
        resumeAt = UNSET
        startedMs = UNSET
        requests.position = UNSET
        if (!requests.wanted) return
        // Subtitles shown later than the picture: the ones of that much earlier are still to come.
        val fromUs = timeUs - subtitleDelayUs().coerceAtLeast(0)
        if (mkv.subtitleCues.isNotEmpty()) {
            missed += SubtitleCatchUp.missed(mkv.subtitleCues, position, fromUs)
            if (missed.isNotEmpty()) resumeAt = position
        } else if (mkv.hasSubtitles) {
            prerollFrom = SubtitleCatchUp.prerollStart(mkv.seekPoints, position, fromUs) ?: return
            resumeAt = position
        }
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (resumeAt == UNSET) return mkv.read(input, seekPosition)
        if (startedMs == UNSET) startedMs = nowMs()
        if (tookTooLong()) stopCatchingUp()
        return try {
            catchUp(input, seekPosition)
        } catch (e: IOException) {
            if (resumeAt == UNSET) throw e
            if (e !is ParserException && !tookTooLong()) {
                // Loaded again from here.
                requests.position = input.position
                throw e
            }
            Log.w(TAG, "Playing on without the subtitles before $resumeAt", e)
            stopCatchingUp()
            seekPosition.to(resumeAt)
        }
    }

    private fun tookTooLong() = nowMs() - startedMs >= CatchUpRequests.MAX_WAIT_MS

    /** Leaves out what's still to go back for; reading goes on at [resumeAt]. */
    private fun stopCatchingUp() {
        missed.clear()
        prerollFrom = UNSET
        setPrerolling(false)
    }

    private fun catchUp(input: ExtractorInput, seekPosition: PositionHolder): Int {
        missed.firstOrNull()?.let { return readMissed(it, input, seekPosition) }
        if (prerollFrom != UNSET) {
            if (input.position != prerollFrom) return seekPosition.to(prerollFrom)
            prerollFrom = UNSET
            setPrerolling(true)
        }
        if (!(prerolling && input.position < resumeAt)) {
            // A clean start there, whatever was read last.
            setPrerolling(false)
            mkv.seek(resumeAt, seekTimeUs)
            if (input.position != resumeAt) return seekPosition.to(resumeAt)
            resumeAt = UNSET
        }
        return mkv.read(input, seekPosition)
    }

    private fun PositionHolder.to(position: Long): Int {
        this.position = position
        requests.position = if (position == resumeAt) UNSET else position
        return Extractor.RESULT_SEEK
    }

    private fun setPrerolling(on: Boolean) {
        prerolling = on
        output?.paused = on
    }

    private fun readMissed(cue: SubtitleCue, input: ExtractorInput, seekPosition: PositionHolder): Int {
        val ahead = cue.position - input.position
        if (ahead !in 0..SubtitleCatchUp.READ_THROUGH_BYTES) return seekPosition.to(cue.position)
        try {
            input.skipFully(ahead.toInt())
            val window = ByteArray(MkvBlocks.HEADER_WINDOW)
            input.peekFully(window, 0, window.size)
            input.resetPeekPosition()
            val found = MkvBlocks.find(window, cue.track)
            if (found != null && cue.ticks >= found.relativeTicks) {
                input.skipFully(found.offset)
                val block = ByteArray(found.length)
                input.readFully(block, 0, block.size)
                feed(MkvBlocks.cluster(cue.ticks - found.relativeTicks, block))
            }
        } catch (e: EOFException) {
            // An index that points past the end: play on without it.
            Log.w(TAG, "No subtitle at ${cue.position}", e)
        } catch (e: ParserException) {
            Log.w(TAG, "Unreadable subtitle at ${cue.position}", e)
        }
        missed.removeFirst()
        return Extractor.RESULT_CONTINUE
    }

    /** Reads [cluster] as if it were in the file here. */
    private fun feed(cluster: ByteArray) {
        mkv.seek(0, seekTimeUs)
        var at = 0
        val reader = DataReader { buffer, offset, length ->
            if (at == cluster.size) return@DataReader C.RESULT_END_OF_INPUT
            val n = minOf(length, cluster.size - at)
            cluster.copyInto(buffer, offset, at, at + n)
            at += n
            n
        }
        val input = DefaultExtractorInput(reader, 0, cluster.size.toLong())
        val unused = PositionHolder()
        while (mkv.read(input, unused) == Extractor.RESULT_CONTINUE) { }
    }

    private companion object {
        const val TAG = "SubtitleCatchUp"
        const val UNSET = -1L
    }
}

/** Passes everything on, except that while [paused] only the subtitles are. */
@OptIn(UnstableApi::class)
private class PausableOutput(private val output: ExtractorOutput, private val lines: SubtitleLines) : ExtractorOutput {
    var paused = false

    override fun track(id: Int, type: Int): TrackOutput =
        output.track(id, type).let { if (type == C.TRACK_TYPE_TEXT) lines.recording(it) else PausableTrack(it) }

    override fun endTracks() = output.endTracks()

    override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)

    private inner class PausableTrack(private val track: TrackOutput) : TrackOutput {
        private val nowhere = DiscardingTrackOutput()
        private val target: TrackOutput get() = if (paused) nowhere else track

        override fun durationUs(durationUs: Long) = track.durationUs(durationUs)

        override fun format(format: Format) = track.format(format)

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            target.sampleData(input, length, allowEndOfInput, sampleDataPart)

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) =
            target.sampleData(data, length, sampleDataPart)

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) =
            target.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }
}
