package io.github.cyberowl7.nagare.downloads

import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.player.PlaybackRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The downloaded episodes ([DownloadIndex]) and their files: playing one straight from disk, and deleting one. */
@Singleton
class Downloads internal constructor(
    private val index: DownloadIndex,
    private val engine: TorrentEngine,
    private val library: LibraryRepository,
    /** Replaced in tests, where libtorrent can't load. */
    private val isOnDisk: (StreamSource.Torrent, Int) -> Boolean,
) {
    @Inject constructor(index: DownloadIndex, engine: TorrentEngine, library: LibraryRepository) :
        this(index, engine, library, engine::isOnDisk)

    /**
     * [request] plays a downloaded episode from disk. Not [preferred] when another stream of it was played since: then
     * that one is meant, and the download is for when it can't be had (offline).
     */
    data class Found(val request: PlaybackRequest, val preferred: Boolean)

    /** The download of [episode], called [title], if all of it is on disk. */
    suspend fun find(anilistId: Int, episode: Int, title: String): Found? = withContext(Dispatchers.IO) {
        val entry = index.entries.first().firstOrNull { it.anilistId == anilistId && it.episode == episode } ?: return@withContext null
        val request = requestOf(entry)?.copy(title = title) ?: return@withContext null
        val source = request.source as? StreamSource.Torrent ?: return@withContext null
        if (!isOnDisk(source, episode)) return@withContext null
        val last = library.lastStreamKey(anilistId, episode)
        Found(request, preferred = last == null || last == request.streamKey)
    }

    /** A finished download. The torrent the episode was downloaded from before, if it was another one, may go. */
    suspend fun record(entry: DownloadedEpisode) = withContext(Dispatchers.IO) {
        val before = index.entries.first()
        index.record(entry)
        val listed = index.entries.first().map { it.infoHash }.toSet()
        before.map { it.infoHash }.distinct().filter { it !in listed }.forEach(engine::forgetDownload)
    }

    /**
     * Deletes [entry]'s files; only its own when its torrent (a season batch) has other downloads ([alone] false).
     * False when the torrent is in use (playing, say) and stays.
     */
    suspend fun delete(entry: DownloadedEpisode, alone: Boolean): Boolean = withContext(Dispatchers.IO) {
        val source = if (alone) null else entry.request?.source as? StreamSource.Torrent
        if (source != null) {
            engine.deleteEpisode(source, entry.episode).also { if (it) index.remove(entry.infoHash, entry.anilistId, entry.episode) }
        } else {
            engine.deleteCached(entry.infoHash).also { ok -> if (ok) index.prune { it != entry.infoHash } }
        }
    }

    /**
     * Once, as the app starts: downloads from before the ones asked for were told apart all count as asked for, so
     * none is deleted by the cache limit that the user counted on.
     */
    suspend fun keepOlder() = withContext(Dispatchers.IO) {
        index.entries.first().filter { it.asked == null }.forEach { engine.keepDownload(it.infoHash) }
    }

    /**
     * An older entry names only its torrent; which of its files the episode is was remembered as the stream last used.
     * Unknown there too, it isn't guessed.
     */
    private suspend fun requestOf(entry: DownloadedEpisode): PlaybackRequest? {
        entry.request?.let { return it }
        val key = library.lastStreamKey(entry.anilistId, entry.episode)?.takeIf { it.startsWith("bt:${entry.infoHash}:") } ?: return null
        val fileIdx = key.substringAfterLast(':').toIntOrNull()?.takeIf { it >= 0 }
        return PlaybackRequest(entry.anilistId, entry.episode, entry.title, key, infoHash = entry.infoHash, fileIdx = fileIdx)
    }
}
