package io.github.cyberowl7.nagare.core.model

/** A stretch of the episode that a refresher shows. */
data class Scene(val startMs: Long, val endMs: Long)

/**
 * A quick look back at the previous episode before the next one: short scenes from all through it, in order, and how
 * it ended. Pure functions so the rules are unit-tested.
 */
object Refresher {
    const val DEFAULT_AFTER_HOURS = 12

    /** Not offered any more this far into the episode. */
    const val OFFER_UNTIL_MS = 30_000L

    /** A whole refresher takes this share of the episode's story, at most [LONGEST_MS]. */
    private const val SHARE = 10
    private const val LONGEST_MS = 120_000L
    private const val SCENE_MS = 10_000L

    /** The last scene, which runs to the story's end. */
    private const val LAST_SCENE_MS = 20_000L

    /** Without a known ending, this last share of the file is taken for the credits and the preview. */
    private const val CREDITS_SHARE = 0.1

    /** What follows the ending is a preview of the next episode, unless it's longer than this. */
    private const val LONGEST_PREVIEW_MS = 45_000L

    /**
     * How long ago [previous], the row of the episode before the one starting, was watched, when that's at least
     * [afterHours] ago; null when no refresher is due: it's turned off (0), or the episode wasn't watched.
     */
    fun due(previous: EpisodeProgress?, afterHours: Int, now: Long): Long? {
        if (afterHours <= 0 || previous == null || !previous.watched || previous.updatedAt <= 0) return null
        return (now - previous.updatedAt).takeIf { it >= afterHours * 3_600_000L }
    }

    /**
     * The scenes of an episode of [durationMs], leaving out [skips] (opening, ending, recap, preview): spread evenly over
     * the story, then its last moments.
     */
    fun scenes(durationMs: Long, skips: List<SkipSegment>): List<Scene> {
        val story = story(durationMs, skips)
        val total = story.sumOf { it.endMs - it.startMs }
        if (total <= 0) return emptyList()
        val budget = minOf(total / SHARE, LONGEST_MS)
        val last = story.last().let { Scene(maxOf(it.startMs, it.endMs - LAST_SCENE_MS), it.endMs) }
        val count = ((budget - LAST_SCENE_MS) / SCENE_MS).toInt().coerceAtLeast(1)
        val spread = total - (last.endMs - last.startMs)
        val scenes = (0 until count).mapNotNull { i ->
            // [i]'s place in the story, counted without what's left out.
            var at = spread * i / count
            val part = story.firstOrNull { p -> (at < p.endMs - p.startMs).also { if (!it) at -= p.endMs - p.startMs } } ?: return@mapNotNull null
            // Whole, also where the part ends soon after.
            val start = minOf(part.startMs + at, part.endMs - SCENE_MS).coerceAtLeast(part.startMs)
            Scene(start, minOf(start + SCENE_MS, part.endMs))
        }
        // Moved back, a scene can run into the one before it or the last one.
        return (scenes + last).fold(emptyList()) { done, s ->
            val before = done.lastOrNull()
            if (before == null || s.startMs > before.endMs) done + s else done.dropLast(1) + Scene(before.startMs, maxOf(before.endMs, s.endMs))
        }
    }

    /** The parts of the episode between [skips], without the credits and the preview at its end. */
    private fun story(durationMs: Long, skips: List<SkipSegment>): List<Scene> {
        // One in the first half isn't the episode's end: an ending song can open a show.
        val ending = skips.filter { it.type == SkipType.ENDING && it.startMs in durationMs / 2 until durationMs }.maxByOrNull { it.endMs }
        val end = when {
            ending == null -> (durationMs * (1 - CREDITS_SHARE)).toLong()
            durationMs - ending.endMs <= LONGEST_PREVIEW_MS -> ending.startMs
            else -> durationMs
        }.coerceAtMost(durationMs)
        val parts = mutableListOf<Scene>()
        var from = 0L
        for (s in skips.sortedBy { it.startMs }) {
            if (s.startMs > from) parts += Scene(from, minOf(s.startMs, end))
            from = maxOf(from, s.endMs)
        }
        parts += Scene(from, end)
        // Slivers between two markers aren't scenes.
        val real = parts.filter { it.endMs - it.startMs >= SCENE_MS / 2 }
        return real.ifEmpty { listOf(Scene(0, durationMs)).filter { durationMs > 0 } }
    }

    /** What a refresher does at a position. */
    sealed interface Step {
        /** Inside a scene: plays on. */
        data object Play : Step

        /** Between two scenes: on to the next one, at [ms]. */
        data class Jump(val ms: Long) : Step

        /** Past the last scene. */
        data object Done : Step
    }

    fun step(scenes: List<Scene>, positionMs: Long): Step {
        val scene = scenes.firstOrNull { positionMs < it.endMs } ?: return if (scenes.isEmpty()) Step.Play else Step.Done
        return if (positionMs >= scene.startMs) Step.Play else Step.Jump(scene.startMs)
    }

    /** How much of the [scenes] has been shown at [positionMs], from 0 to 1. */
    fun progress(scenes: List<Scene>, positionMs: Long): Float {
        val total = scenes.sumOf { it.endMs - it.startMs }
        if (total <= 0) return 0f
        return scenes.sumOf { (positionMs - it.startMs).coerceIn(0, it.endMs - it.startMs) }.toFloat() / total
    }
}
