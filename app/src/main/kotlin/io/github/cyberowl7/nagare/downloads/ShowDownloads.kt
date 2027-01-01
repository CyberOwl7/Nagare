package io.github.cyberowl7.nagare.downloads

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.cyberowl7.nagare.notify.DownloadWorker
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** A download of one episode, as its show's page shows it; [progress] is 0 to 1 while it [running], when known. */
data class ShowDownload(val episode: Int, val running: Boolean, val progress: Float? = null)

/**
 * The downloads of one show: what's [queued] (running ones first), and the episodes that came in while the page was
 * open ([finished]).
 */
data class ShowDownloads(val queued: List<ShowDownload> = emptyList(), val finished: List<Int> = emptyList()) {
    /** One line for the page; null when there's nothing to say. */
    fun line(isMovie: Boolean): String? {
        fun name(episode: Int) = if (isMovie) "The movie" else "Episode $episode"
        val first = queued.firstOrNull()
        if (first == null) {
            return when (finished.size) {
                0 -> null
                1 -> "${name(finished[0])} is downloaded"
                else -> "${finished.size} episodes are downloaded"
            }
        }
        val now = when {
            !first.running -> "${name(first.episode)} is waiting to download"
            first.progress == null -> "${name(first.episode)} is starting to download"
            else -> "${name(first.episode)} is downloading · ${(first.progress * 100).roundToInt()}%"
        }
        return if (queued.size > 1) "$now · ${queued.size - 1} more" else now
    }

    /** With the queue as it is [now]: an episode no longer in it that's [onDisk] has come in. */
    fun next(now: List<ShowDownload>, onDisk: Set<Int>): ShowDownloads {
        val waiting = now.map { it.episode }.toSet()
        val gone = (finished + queued.map { it.episode }).distinct().filter { it !in waiting }
        return ShowDownloads(now.sortedWith(compareByDescending<ShowDownload> { it.running }.thenBy { it.episode }), gone.filter { it in onDisk })
    }

    companion object {
        /** What's queued or running for the show [anilistId], of both kinds of downloads. */
        fun queued(context: Context, anilistId: Int): Flow<List<ShowDownload>> {
            val work = WorkManager.getInstance(context)
            return combine(
                work.getWorkInfosByTagFlow(DownloadWorker.TAG_ALL),
                work.getWorkInfosByTagFlow(DownloadWorker.TAG_MANUAL),
            ) { auto, manual -> (auto + manual).mapNotNull { of(it, anilistId) }.sortedByDescending { it.running }.distinctBy { it.episode } }
                .distinctUntilChanged()
        }

        private fun of(info: WorkInfo, anilistId: Int): ShowDownload? {
            val tagged = DownloadTags.read(info.tags)?.takeIf { it.anilistId == anilistId && !info.state.isFinished } ?: return null
            val running = info.state == WorkInfo.State.RUNNING
            return ShowDownload(tagged.episode, running, if (running) info.progress.getFloat(DownloadWorker.KEY_PROGRESS, -1f).takeIf { it >= 0 } else null)
        }
    }
}
