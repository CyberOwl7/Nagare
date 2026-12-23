package io.github.cyberowl7.nagare.core.model

/**
 * Reads the chapters of a Matroska (MKV/WebM) file, which Media3 doesn't expose. It works on the file's bytes in
 * two steps, so a player only has to fetch small ranges of a stream:
 * 1. [locate] reads the file's start: chapters stored there are returned at once, otherwise the SeekHead says
 *    where they are.
 * 2. [parse] reads the Chapters element fetched from that offset.
 */
object MkvChapters {
    sealed interface Location {
        data class Found(val chapters: List<Chapter>) : Location

        /** The Chapters element starts at this byte offset of the file. */
        data class At(val offset: Long) : Location

        /** Not Matroska, or no chapters. */
        data object None : Location
    }

    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CLUSTER = 0x1F43B675L
    private const val CHAPTERS = 0x1043A770L
    private const val EDITION_ENTRY = 0x45B9L
    private const val EDITION_FLAG_DEFAULT = 0x45DBL
    private const val EDITION_FLAG_HIDDEN = 0x45BDL
    private const val EDITION_FLAG_ORDERED = 0x45DDL
    private const val CHAPTER_ATOM = 0xB6L
    private const val CHAPTER_TIME_START = 0x91L
    private const val CHAPTER_TIME_END = 0x92L
    private const val CHAPTER_FLAG_HIDDEN = 0x98L
    private const val CHAPTER_FLAG_ENABLED = 0x4598L
    private const val CHAPTER_SEGMENT_UID = 0x6E67L
    private const val CHAPTER_DISPLAY = 0x80L
    private const val CHAP_STRING = 0x85L

    /** How many bytes of the file's start [locate] wants. */
    const val HEAD_BYTES = 256 * 1024

    /** Finds the chapters from the file's first bytes ([head], ideally [HEAD_BYTES] of them). */
    fun locate(head: ByteArray): Location {
        val r = Reader(head)
        val ebml = r.element() ?: return Location.None
        if (ebml.id != EBML || ebml.unknownSize || ebml.end > head.size) return Location.None
        r.pos = ebml.end.toInt()
        val segment = r.element() ?: return Location.None
        if (segment.id != SEGMENT) return Location.None
        val segmentStart = r.pos
        var seekTarget: Long? = null
        while (r.pos < head.size) {
            val e = r.element() ?: break
            when (e.id) {
                CHAPTERS -> return if (e.end <= head.size) Location.Found(parseBody(head, r.pos, e.end)) else Location.At(e.start)
                SEEK_HEAD -> if (e.end <= head.size) seekTarget = seekTarget ?: chaptersSeek(head, r.pos, e.end)?.let { segmentStart + it }?.takeIf { it > 0 }
                CLUSTER -> break
            }
            if (e.unknownSize || e.end > head.size) break
            r.pos = e.end.toInt()
        }
        return seekTarget?.let { Location.At(it) } ?: Location.None
    }

    /** Parses the Chapters element at the start of [bytes]; empty when it isn't one, or is cut short. */
    fun parse(bytes: ByteArray): List<Chapter> {
        val r = Reader(bytes)
        val e = r.element() ?: return emptyList()
        if (e.id != CHAPTERS) return emptyList()
        return parseBody(bytes, r.pos, minOf(e.end, bytes.size.toLong()))
    }

    /** The size of the element at the start of [bytes] including its header, or null when it can't be read. */
    fun elementSize(bytes: ByteArray): Long? = Reader(bytes).element()?.takeUnless { it.unknownSize }?.end

    private fun chaptersSeek(b: ByteArray, from: Int, to: Long): Long? {
        for (seek in children(b, from, to).filter { it.second.id == SEEK }) {
            val (start, e) = seek
            var id: Long? = null
            var position: Long? = null
            for ((s, c) in children(b, start, e.end)) {
                when (c.id) {
                    SEEK_ID -> id = uint(b, s, c.end)
                    SEEK_POSITION -> position = uint(b, s, c.end)
                }
            }
            if (id == CHAPTERS && position != null) return position
        }
        return null
    }

    private fun parseBody(b: ByteArray, from: Int, to: Long): List<Chapter> {
        val editions = children(b, from, to).filter { it.second.id == EDITION_ENTRY }.map { (start, e) ->
            var default = false
            var hidden = false
            var ordered = false
            val atoms = mutableListOf<Chapter>()
            var linked = false
            for ((s, c) in children(b, start, e.end)) {
                when (c.id) {
                    EDITION_FLAG_DEFAULT -> default = uint(b, s, c.end) == 1L
                    EDITION_FLAG_HIDDEN -> hidden = uint(b, s, c.end) == 1L
                    EDITION_FLAG_ORDERED -> ordered = uint(b, s, c.end) == 1L
                    CHAPTER_ATOM -> atom(b, s, c.end)?.let { (chapter, fromOtherFile) ->
                        if (fromOtherFile) linked = true else atoms += chapter
                    }
                }
            }
            Edition(default, hidden, ordered && linked, atoms)
        }
        // Ordered chapters that pull parts from other files make a timeline the player doesn't play: their times
        // wouldn't match. Prefer the default edition, then any visible one.
        val usable = editions.filterNot { it.linked }
        val pick = usable.firstOrNull { it.default && !it.hidden } ?: usable.firstOrNull { !it.hidden } ?: return emptyList()
        return pick.chapters.sortedBy { it.startMs }
    }

    private data class Edition(val default: Boolean, val hidden: Boolean, val linked: Boolean, val chapters: List<Chapter>)

    /** A chapter atom, and whether it plays from another file (ordered chapters with a segment UID). */
    private fun atom(b: ByteArray, from: Int, to: Long): Pair<Chapter, Boolean>? {
        var start: Long? = null
        var end: Long? = null
        var hidden = false
        var enabled = true
        var otherFile = false
        var title: String? = null
        for ((s, c) in children(b, from, to)) {
            when (c.id) {
                CHAPTER_TIME_START -> start = uint(b, s, c.end)
                CHAPTER_TIME_END -> end = uint(b, s, c.end)
                CHAPTER_FLAG_HIDDEN -> hidden = uint(b, s, c.end) == 1L
                CHAPTER_FLAG_ENABLED -> enabled = uint(b, s, c.end) != 0L
                CHAPTER_SEGMENT_UID -> otherFile = c.end > s
                CHAPTER_DISPLAY -> if (title == null) {
                    title = children(b, s, c.end).firstOrNull { it.second.id == CHAP_STRING }
                        ?.let { (ts, t) -> String(b, ts, (t.end - ts).toInt(), Charsets.UTF_8).trimEnd('\u0000').trim() }
                }
            }
        }
        // A damaged file's 8-byte time can read as a negative number.
        val startNs = start?.takeIf { it >= 0 } ?: return null
        if (hidden || !enabled) return null
        return Chapter(startNs / 1_000_000, end?.takeIf { it >= 0 }?.let { it / 1_000_000 }, title?.takeIf { it.isNotEmpty() } ?: "") to otherFile
    }

    /** The child elements between [from] and [to], each with the offset of its data. */
    private fun children(b: ByteArray, from: Int, to: Long): List<Pair<Int, Element>> {
        val out = mutableListOf<Pair<Int, Element>>()
        val r = Reader(b)
        r.pos = from
        val limit = minOf(to, b.size.toLong())
        while (r.pos < limit) {
            val e = r.element() ?: break
            if (e.unknownSize || e.end > limit) break
            out += r.pos to e
            r.pos = e.end.toInt()
        }
        return out
    }

    private fun uint(b: ByteArray, from: Int, to: Long): Long {
        var v = 0L
        for (i in from until minOf(to, b.size.toLong()).toInt()) v = (v shl 8) or (b[i].toLong() and 0xFF)
        return v
    }

    /** An element header: its id, where it starts, and where its data ends. */
    private class Element(val id: Long, val start: Long, val end: Long, val unknownSize: Boolean)

    private class Reader(val b: ByteArray) {
        var pos = 0

        /** Reads an element header at [pos], leaving [pos] at its data; null when the bytes end first. */
        fun element(): Element? {
            val start = pos
            val id = vint(keepMarker = true) ?: return null
            val (size, unknown) = sizeVint() ?: return null
            return Element(id, start.toLong(), if (unknown) Long.MAX_VALUE else pos + size, unknown)
        }

        private fun vint(keepMarker: Boolean): Long? {
            if (pos >= b.size) return null
            val first = b[pos].toInt() and 0xFF
            if (first == 0) return null
            val len = Integer.numberOfLeadingZeros(first) - 23
            if (len > 8 || pos + len > b.size) return null
            var v = (if (keepMarker) first else first and (0xFF shr len)).toLong()
            for (i in 1 until len) v = (v shl 8) or (b[pos + i].toLong() and 0xFF)
            pos += len
            return v
        }

        private fun sizeVint(): Pair<Long, Boolean>? {
            val at = pos
            val v = vint(keepMarker = false) ?: return null
            val len = pos - at
            val allOnes = (1L shl (7 * len)) - 1
            return v to (v == allOnes)
        }
    }
}
