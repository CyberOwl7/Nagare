package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayOutputStream

class ChaptersTest {
    @Test
    fun `classifies chapter titles`() {
        assertThat(Chapters.classify("Opening")).isEqualTo(SkipType.OPENING)
        assertThat(Chapters.classify("OP")).isEqualTo(SkipType.OPENING)
        assertThat(Chapters.classify("Intro")).isEqualTo(SkipType.OPENING)
        assertThat(Chapters.classify("ED 2")).isEqualTo(SkipType.ENDING)
        assertThat(Chapters.classify("Ending Credits")).isEqualTo(SkipType.ENDING)
        assertThat(Chapters.classify("Next Episode Preview")).isEqualTo(SkipType.PREVIEW)
        assertThat(Chapters.classify("Recap")).isEqualTo(SkipType.RECAP)
        assertThat(Chapters.classify("Part A")).isNull()
        assertThat(Chapters.classify("The Red Planet")).isNull()
        assertThat(Chapters.classify("Prologue")).isNull()
    }

    @Test
    fun `fills chapter ends and finds skippable parts`() {
        val chapters = listOf(
            Chapter(0, null, "Prologue"),
            Chapter(90_000, null, "Opening"),
            Chapter(180_000, null, "Part A"),
            Chapter(1_300_000, null, "Ending"),
            Chapter(1_390_000, null, "Preview"),
        )
        val segments = Chapters.skipSegments(chapters, durationMs = 1_420_000)
        assertThat(segments).containsExactly(
            SkipSegment(SkipType.OPENING, 90_000, 180_000),
            SkipSegment(SkipType.ENDING, 1_300_000, 1_390_000),
            SkipSegment(SkipType.PREVIEW, 1_390_000, 1_420_000),
        ).inOrder()
        assertThat(Chapters.skipAt(segments, 100_000)?.type).isEqualTo(SkipType.OPENING)
        assertThat(Chapters.skipAt(segments, 179_500)).isNull() // its last second
        assertThat(Chapters.skipAt(segments, 200_000)).isNull()
        assertThat(Chapters.at(Chapters.withEnds(chapters, 1_420_000), 200_000)?.title).isEqualTo("Part A")
    }

    @Test
    fun `aniskip fills in only what the chapters lack`() {
        val fromChapters = listOf(SkipSegment(SkipType.OPENING, 90_000, 180_000))
        val fromAniSkip = listOf(SkipSegment(SkipType.OPENING, 80_000, 170_000), SkipSegment(SkipType.ENDING, 1_300_000, 1_390_000))
        assertThat(Chapters.merge(fromChapters, fromAniSkip)).containsExactly(
            SkipSegment(SkipType.OPENING, 90_000, 180_000),
            SkipSegment(SkipType.ENDING, 1_300_000, 1_390_000),
        ).inOrder()
    }

    @Test
    fun `reads chapters stored in the file's start`() {
        val file = mkv(chaptersFirst = true)
        val location = MkvChapters.locate(file)
        assertThat(location).isEqualTo(
            MkvChapters.Location.Found(listOf(Chapter(0, 90_000, "Prologue"), Chapter(90_000, 180_000, "Opening"), Chapter(180_000, null, "Part A"))),
        )
    }

    @Test
    fun `follows the seek head to chapters stored later`() {
        val file = mkv(chaptersFirst = false)
        val head = file.copyOf(200) // only the start, like a ranged read
        val at = MkvChapters.locate(head) as MkvChapters.Location.At
        val tail = file.copyOfRange(at.offset.toInt(), file.size)
        assertThat(MkvChapters.elementSize(tail)).isEqualTo(tail.size.toLong())
        assertThat(MkvChapters.parse(tail).map { it.title }).containsExactly("Prologue", "Opening", "Part A").inOrder()
    }

    @Test
    fun `skips hidden chapters and editions from other files`() {
        val chapters = el(
            0x1043A770,
            el(0x45B9, el(0x45DD, u(1)), atom(0, "Opening", segmentUid = true)),
            el(0x45B9, el(0x45DB, u(1)), atom(0, "Part A"), atom(60_000, "Hidden", hidden = true)),
        )
        assertThat(MkvChapters.parse(chapters).map { it.title }).containsExactly("Part A")
    }

    @Test
    fun `not matroska`() {
        assertThat(MkvChapters.locate("....ftypisom".toByteArray())).isEqualTo(MkvChapters.Location.None)
        assertThat(MkvChapters.locate(ByteArray(0))).isEqualTo(MkvChapters.Location.None)
    }

    @Test
    fun `an EBML header of unknown size or longer than the head is no matroska`() {
        val ebmlId = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
        assertThat(MkvChapters.locate(ebmlId + byteArrayOf(0xFF.toByte(), 0x42))).isEqualTo(MkvChapters.Location.None)
        assertThat(MkvChapters.locate(ebmlId + byteArrayOf(0x88.toByte(), 0x42))).isEqualTo(MkvChapters.Location.None)
    }

    @Test
    fun `a damaged file's negative positions and times are left out`() {
        val minus = ByteArray(8) { 0xFF.toByte() }
        val seekHead = el(0x114D9B74, el(0x4DBB, el(0x53AB, byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70)), el(0x53AC, byteArrayOf(0x80.toByte()) + ByteArray(7))))
        val file = el(0x1A45DFA3, el(0x4282, "matroska".toByteArray())) + el(0x18538067, seekHead + el(0x1F43B675, ByteArray(400)))
        assertThat(MkvChapters.locate(file)).isEqualTo(MkvChapters.Location.None)

        val chapters = el(0x1043A770, el(0x45B9, el(0xB6, el(0x91, minus)), el(0xB6, el(0x91, u(0)) + el(0x92, minus)), atom(60_000, "Part A")))
        assertThat(MkvChapters.parse(chapters)).containsExactly(Chapter(0, null, ""), Chapter(60_000, null, "Part A")).inOrder()
    }

    // --- a tiny EBML writer ---

    private fun mkv(chaptersFirst: Boolean): ByteArray {
        val header = el(0x1A45DFA3, el(0x4282, "matroska".toByteArray()))
        val info = el(0x1549A966, el(0x2AD7B1, u(1_000_000)))
        val chapters = el(
            0x1043A770,
            el(0x45B9, el(0x45DB, u(1)), atom(0, "Prologue", endMs = 90_000), atom(90_000, "Opening", endMs = 180_000), atom(180_000, "Part A")),
        )
        val cluster = el(0x1F43B675, ByteArray(400))
        val body = if (chaptersFirst) {
            info + chapters + cluster
        } else {
            // SeekHead (fixed size) + Info + Cluster, then the chapters.
            val seekHeadSize = el(0x114D9B74, el(0x4DBB, el(0x53AB, byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70)), el(0x53AC, u8(0)))).size
            val position = seekHeadSize + info.size + cluster.size
            el(0x114D9B74, el(0x4DBB, el(0x53AB, byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70)), el(0x53AC, u8(position.toLong())))) +
                info + cluster + chapters
        }
        return header + el(0x18538067, body)
    }

    private fun atom(startMs: Long, title: String, endMs: Long? = null, hidden: Boolean = false, segmentUid: Boolean = false): ByteArray {
        var b = el(0x91, u(startMs * 1_000_000))
        if (endMs != null) b += el(0x92, u(endMs * 1_000_000))
        if (hidden) b += el(0x98, u(1))
        if (segmentUid) b += el(0x6E67, ByteArray(16) { 1 })
        b += el(0x80, el(0x85, title.toByteArray()), el(0x437C, "eng".toByteArray()))
        return el(0xB6, b)
    }

    private fun u(v: Long): ByteArray {
        if (v == 0L) return byteArrayOf(0)
        val out = ByteArrayOutputStream()
        var started = false
        for (shift in 56 downTo 0 step 8) {
            val byte = ((v shr shift) and 0xFF).toInt()
            if (byte != 0 || started) {
                out.write(byte)
                started = true
            }
        }
        return out.toByteArray()
    }

    /** Always 8 bytes, so sizes don't depend on the value. */
    private fun u8(v: Long): ByteArray = ByteArray(8) { i -> (v shr (56 - 8 * i)).toByte() }

    private fun el(id: Long, vararg children: ByteArray): ByteArray {
        val data = children.fold(ByteArray(0)) { acc, c -> acc + c }
        val idBytes = u(id)
        // 8-byte size: 0x01 marker then 7 bytes.
        val size = ByteArray(8) { i -> if (i == 0) 0x01 else (data.size.toLong() shr (8 * (7 - i))).toByte() }
        return idBytes + size + data
    }

    private fun el(id: Int, vararg children: ByteArray) = el(id.toLong(), *children)
}
