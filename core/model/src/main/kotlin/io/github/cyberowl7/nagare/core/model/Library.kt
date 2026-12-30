package io.github.cyberowl7.nagare.core.model

/** AniList's list statuses; the local library uses the same vocabulary so syncing is lossless. */
enum class ListStatus {
    CURRENT, PLANNING, COMPLETED, PAUSED, DROPPED, REPEATING;

    companion object {
        fun parse(value: String?): ListStatus? = entries.firstOrNull { it.name == value }
    }
}

/** The user's list entry for one anime. [progress] is the number of episodes watched. */
data class LibraryEntry(
    val anilistId: Int,
    val status: ListStatus,
    val progress: Int,
    val score: Double? = null,
    /** Last change, epoch millis. */
    val updatedAt: Long,
) {
    /** The user's score out of 10, when they gave one (a cleared score waits as 0 until synced). */
    val rating: Double? get() = score?.takeIf { it > 0 }
}

/** Local playback state for one episode. */
data class EpisodeProgress(
    val anilistId: Int,
    val episode: Int,
    val positionMs: Long,
    val durationMs: Long,
    val watched: Boolean,
    val updatedAt: Long,
    /** The share that had to play to finish it, when it was last played: up to its ending ([ProgressRules.completionShare]). Null when not known. */
    val completionShare: Float? = null,
) {
    val fraction: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}
