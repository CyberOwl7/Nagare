package io.github.cyberowl7.nagare.downloads

import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.player.PlaybackRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/** An episode downloaded whole: which torrent ([infoHash]) holds it, for the Downloads screen. */
@Serializable
data class DownloadedEpisode(
    val infoHash: String,
    val anilistId: Int,
    val episode: Int,
    /** As the player shows it: "Show · Episode 3". */
    val title: String,
    val sizeBytes: Long,
    val downloadedAt: Long,
    /** The stream it was downloaded from, to play it without asking the addons; null for one from before 0.7.32. */
    val request: PlaybackRequest? = null,
    /** Asked for on a show page, else a background download; null for one from before 0.7.32. */
    val asked: Boolean? = null,
)

/**
 * The episodes downloaded in the background, by torrent: the torrent cache itself only knows info hashes. Kept in
 * a small JSON file; an entry whose files the cache trim (or Clear cache) deleted is left out by the screen.
 */
@Singleton
class DownloadIndex @Inject constructor(backups: AutoBackups) {
    private val file = backups.json("downloads.json", "list of downloads", ListSerializer(DownloadedEpisode.serializer()))

    /** Read on first use, not in the constructor: the Downloads screen's view model is created on the main thread. */
    private val _entries by lazy { MutableStateFlow(file.read().orEmpty()) }

    /** The recorded episodes; collecting it reads the file first, on the collector's dispatcher. */
    val entries: Flow<List<DownloadedEpisode>> = flow { emitAll(_entries) }

    fun record(entry: DownloadedEpisode) = change { list ->
        list.filterNot { it.anilistId == entry.anilistId && it.episode == entry.episode } + entry
    }

    fun remove(infoHash: String, anilistId: Int, episode: Int) = change { list ->
        list.filterNot { it.infoHash == infoHash && it.anilistId == anilistId && it.episode == episode }
    }

    /** Drops entries whose torrent is gone from the cache. */
    fun prune(kept: (infoHash: String) -> Boolean) = change { list -> list.filter { kept(it.infoHash) } }

    @Synchronized
    private fun change(edit: (List<DownloadedEpisode>) -> List<DownloadedEpisode>) {
        val before = _entries.value
        val after = edit(before)
        if (after == before) return
        _entries.update { after }
        file.write(after)
    }
}
