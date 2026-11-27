package io.github.cyberowl7.nagare.core.model

/** A chapter of the file being played; [endMs] is null when the file doesn't say (it ends where the next starts). */
data class Chapter(val startMs: Long, val endMs: Long?, val title: String)

/** Parts of an episode the player offers to skip. */
enum class SkipType(val label: String) {
    OPENING("opening"),
    ENDING("ending"),
    RECAP("recap"),
    PREVIEW("preview"),
}

/** A stretch of the episode to offer skipping: from the file's chapters, or from AniSkip. */
data class SkipSegment(val type: SkipType, val startMs: Long, val endMs: Long)

object Chapters {
    private val opening = Regex("""\b(op|opening|intro|ncop|op\s?\d+|opening\s+(song|theme|credits))\b""", RegexOption.IGNORE_CASE)
    private val ending = Regex("""\b(ed|ending|outro|credits|nced|ed\s?\d+|ending\s+(song|theme|credits))\b""", RegexOption.IGNORE_CASE)
    private val preview = Regex("""\b(preview|next\s+episode|next\s+time|yokoku)\b""", RegexOption.IGNORE_CASE)
    private val recap = Regex("""\b(recap|previously)\b""", RegexOption.IGNORE_CASE)

    /** What a chapter title says it is: "Opening", "OP", "ED 2", "Preview"... or null for story chapters. */
    fun classify(title: String): SkipType? = when {
        opening.containsMatchIn(title) -> SkipType.OPENING
        ending.containsMatchIn(title) -> SkipType.ENDING
        preview.containsMatchIn(title) -> SkipType.PREVIEW
        recap.containsMatchIn(title) -> SkipType.RECAP
        else -> null
    }

    /** [chapters] sorted, with every end filled in: the next chapter's start, the last one's the episode's end. */
    fun withEnds(chapters: List<Chapter>, durationMs: Long): List<Chapter> {
        val sorted = chapters.sortedBy { it.startMs }
        return sorted.mapIndexed { i, c ->
            val nextStart = sorted.getOrNull(i + 1)?.startMs
            val end = c.endMs?.takeIf { it > c.startMs } ?: nextStart ?: durationMs.takeIf { it > c.startMs } ?: c.startMs
            c.copy(endMs = end)
        }
    }

    /** The chapter playing at [positionMs]; null before the first one. */
    fun at(chapters: List<Chapter>, positionMs: Long): Chapter? = chapters.lastOrNull { it.startMs <= positionMs }

    /** Skippable parts named by the chapters (a chapter called "Opening" etc.), at least 5 s long. */
    fun skipSegments(chapters: List<Chapter>, durationMs: Long): List<SkipSegment> =
        withEnds(chapters, durationMs).mapNotNull { c ->
            val type = classify(c.title) ?: return@mapNotNull null
            val end = c.endMs ?: return@mapNotNull null
            SkipSegment(type, c.startMs, end).takeIf { end - c.startMs >= 5_000 }
        }

    /** Chapter segments first; AniSkip's fill in the types the chapters don't have. */
    fun merge(fromChapters: List<SkipSegment>, fromAniSkip: List<SkipSegment>): List<SkipSegment> {
        val have = fromChapters.map { it.type }.toSet()
        return (fromChapters + fromAniSkip.filter { it.type !in have }).sortedBy { it.startMs }
    }

    /**
     * The segment to offer skipping at [positionMs]: inside it, and not in its last second (skipping then would
     * only jump a moment ahead).
     */
    fun skipAt(segments: List<SkipSegment>, positionMs: Long): SkipSegment? =
        segments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - 1_000 }
}
