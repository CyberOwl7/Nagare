package io.github.cyberowl7.nagare.ui.details

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.DownloadIndex
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Which of a show's episodes are on this device, for the marks in its list. */
@HiltViewModel
class DownloadedMarksViewModel @Inject constructor(private val index: DownloadIndex, private val engine: TorrentEngine) : ViewModel() {
    private val shows = HashMap<Int, Flow<Set<Int>>>()

    fun of(anilistId: Int): Flow<Set<Int>> = shows.getOrPut(anilistId) {
        index.entries.map { it.onDisk(anilistId) { hash -> engine.cachedBytes(hash) > 0 } }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }
}

/** The episodes of [anilistId] in this list whose torrent is still [kept]: clearing the cache leaves the entries behind. */
internal fun List<DownloadedEpisode>.onDisk(anilistId: Int, kept: (infoHash: String) -> Boolean): Set<Int> =
    filter { it.anilistId == anilistId && kept(it.infoHash) }.mapTo(HashSet()) { it.episode }
