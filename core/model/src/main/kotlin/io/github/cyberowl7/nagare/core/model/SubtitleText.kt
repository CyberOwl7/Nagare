package io.github.cyberowl7.nagare.core.model

/** One line of dialogue in a subtitle file: when it shows, and its words without formatting. */
data class SubtitleLine(val startMs: Long, val text: String)

/** Reads and shifts the text subtitle formats the player takes (ASS/SSA, SubRip, WebVTT), as far as comparing them needs. */
object SubtitleText {
    enum class Format(val extension: String) { ASS("ass"), SRT("srt"), VTT("vtt") }

    fun formatOf(content: String): Format? = when {
        content.contains("[Script Info]", ignoreCase = true) || content.contains("[Events]", ignoreCase = true) -> Format.ASS
        content.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("WEBVTT") -> Format.VTT
        CUE_TIMES.containsMatchIn(content) -> Format.SRT
        else -> null
    }

    /**
     * The spoken lines of [content], in order of time. Signs, songs and drawings of an ASS file are left out: they say
     * nothing about how the dialogue was translated, and karaoke would drown it.
     */
    fun dialogue(content: String): List<SubtitleLine> = when (formatOf(content)) {
        Format.ASS -> assDialogue(content)
        Format.SRT, Format.VTT -> cueDialogue(content)
        null -> emptyList()
    }.distinct().sortedBy { it.startMs }

    /** [content] with every time moved by [byMs] (later when positive); times that would fall before the start stop at it. */
    fun shift(content: String, byMs: Long): String {
        if (byMs == 0L) return content
        return when (formatOf(content)) {
            Format.ASS -> content.lineSequence().joinToString("\n") { line ->
                if (!line.startsWith("Dialogue:") && !line.startsWith("Comment:")) return@joinToString line
                val fields = line.split(",", limit = 4)
                if (fields.size < 4) return@joinToString line
                val start = assTime(fields[1]) ?: return@joinToString line
                val end = assTime(fields[2]) ?: return@joinToString line
                listOf(fields[0], formatAss(start + byMs), formatAss(end + byMs), fields[3]).joinToString(",")
            }
            Format.SRT, Format.VTT -> CUE_TIMES.replace(content) { m ->
                val separator = if (',' in m.groupValues[1]) ',' else '.'
                formatCue(cueTime(m.groupValues[1]) + byMs, separator) + " --> " + formatCue(cueTime(m.groupValues[2]) + byMs, separator)
            }
            null -> content
        }
    }

    private fun assDialogue(content: String): List<SubtitleLine> {
        val free = assDialogue(content, placed = false)
        // Some services give every line a place, the dialogue too.
        return if (free.size >= FEW_LINES) free else assDialogue(content, placed = true)
    }

    /**
     * Whether an ASS [line] is a drawing or text placed over something in the picture. Some fansubs have tens of
     * thousands, one for each frame a sign moves in.
     */
    fun isPlaced(line: String): Boolean = line.startsWith("Dialogue:") && PLACED.containsMatchIn(line)

    private fun assDialogue(content: String, placed: Boolean): List<SubtitleLine> {
        // Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text. The text may hold commas.
        return content.lineSequence().filter { it.startsWith("Dialogue:") && if (placed) !DRAWING.containsMatchIn(it) else !isPlaced(it) }.mapNotNull { line ->
            val f = line.split(",", limit = 10)
            if (f.size < 10 || NOT_SPOKEN.containsMatchIn(f[3])) return@mapNotNull null
            line(assTime(f[1]) ?: return@mapNotNull null, f[9].replace(ASS_TAGS, "").replace("\\N", " ").replace("\\n", " ").replace("\\h", " "))
        }.toList()
    }

    private fun cueDialogue(content: String): List<SubtitleLine> {
        val out = mutableListOf<SubtitleLine>()
        val lines = content.lines()
        var i = 0
        while (i < lines.size) {
            val times = CUE_TIMES.find(lines[i++]) ?: continue
            val text = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) text.append(lines[i++]).append(' ')
            line(cueTime(times.groupValues[1]), text.replace(CUE_TAGS, ""))?.let { out += it }
        }
        return out
    }

    private fun line(startMs: Long, text: String): SubtitleLine? =
        text.replace(SPACES, " ").trim().takeIf { it.isNotEmpty() }?.let { SubtitleLine(startMs, it) }

    private fun assTime(s: String): Long? {
        val m = ASS_TIME.matchEntire(s.trim()) ?: return null
        val (h, min, sec, frac) = m.destructured
        return ((h.toLong() * 60 + min.toLong()) * 60 + sec.toLong()) * 1000 + frac.padEnd(3, '0').take(3).toLong()
    }

    /** "00:01:02,500", or "01:02.500" (WebVTT may leave the hours out). */
    private fun cueTime(s: String): Long {
        val (whole, frac) = s.replace(',', '.').split('.')
        return whole.split(':').fold(0L) { t, part -> t * 60 + part.toLong() } * 1000 + frac.toLong()
    }

    private fun formatAss(ms: Long): String {
        val cs = (ms.coerceAtLeast(0) + 5) / 10
        return "%d:%02d:%02d.%02d".format(java.util.Locale.ROOT, cs / 360_000, cs / 6000 % 60, cs / 100 % 60, cs % 100)
    }

    private fun formatCue(ms: Long, separator: Char): String {
        val t = ms.coerceAtLeast(0)
        return "%02d:%02d:%02d%c%03d".format(java.util.Locale.ROOT, t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, separator, t % 1000)
    }

    /** Fewer lines than this without a place aren't an episode's dialogue. */
    private const val FEW_LINES = 40

    // These run over whole files, up to 4 MB, that anyone may have made. So nothing here may look for its end from every
    // character of a long run (of digits, of "{"): that takes time with the square of its length, hours for such a file.
    private val ASS_TIME = Regex("""(\d{1,4}):(\d{1,2}):(\d{1,2})[.:](\d{1,3})""")
    private val CUE_TIMES = Regex("""((?:\d{1,4}:)?\d{1,2}:\d{2}[.,]\d{3})[ \t]{0,20}-->[ \t]{0,20}((?:\d{1,4}:)?\d{1,2}:\d{2}[.,]\d{3})""")
    private val ASS_TAGS = Regex("""\{[^{}]*\}""")
    private val CUE_TAGS = Regex("""<[^<>]*>|\{\\[^{}]*\}""")
    private val DRAWING = Regex("""\\p[1-9]""")
    private val PLACED = Regex("""\\(p[1-9]|(pos|move|org|clip|iclip)\()""")
    private val SPACES = Regex("""\s+""")
    private val NOT_SPOKEN = Regex("""sign|song|(?<!sub)title|caption|karaoke|credit|lyric|romaji|kanji|\b(op|ed|insert|ts)\b|^(op|ed)[\d_ -]""", RegexOption.IGNORE_CASE)
}
