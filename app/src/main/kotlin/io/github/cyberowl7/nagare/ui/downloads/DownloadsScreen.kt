package io.github.cyberowl7.nagare.ui.downloads

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.downloads.DownloadIndex
import io.github.cyberowl7.nagare.downloads.DownloadTags
import io.github.cyberowl7.nagare.downloads.DownloadedEpisode
import io.github.cyberowl7.nagare.notify.DownloadWorker
import io.github.cyberowl7.nagare.player.PlaybackRequest
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.ListHeading
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.ShowRow
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.formatBytes
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A download that's queued or running. */
data class QueuedDownload(
    val id: UUID,
    val title: String,
    val anilistId: Int?,
    val episode: Int?,
    val running: Boolean,
    /** 0–1 while running, when known. */
    val progress: Float?,
    /** Asked for on a show page (else a background download of a new episode). */
    val manual: Boolean,
)

/**
 * An episode on disk: its own size ([bytes]), and what its torrent takes ([torrentBytes]) with [othersInTorrent] other
 * episodes listed from the same one (a batch); deleting it deletes the whole torrent.
 */
data class KeptDownload(val entry: DownloadedEpisode, val bytes: Long, val torrentBytes: Long = bytes, val othersInTorrent: Int = 0)

data class DownloadsState(
    val loaded: Boolean = false,
    val queued: List<QueuedDownload> = emptyList(),
    val kept: List<KeptDownload> = emptyList(),
    /** What the kept downloads take on disk, each torrent counted once. */
    val keptBytes: Long = 0,
    /** The shows listed, for their covers; one that isn't known on this device is missing. */
    val shows: Map<Int, Anime> = emptyMap(),
)

/**
 * The [entries] still on disk, where [onDisk] gives what a torrent takes (0 when it's gone), and what they take in all.
 * Episodes of one batch torrent share its folder: each shows its own recorded size, and the torrent counts once.
 */
internal fun keptDownloads(entries: List<DownloadedEpisode>, onDisk: (String) -> Long): Pair<List<KeptDownload>, Long> {
    val torrentBytes = entries.map { it.infoHash }.distinct().associateWith(onDisk).filterValues { it > 0 }
    val kept = entries.filter { it.infoHash in torrentBytes }
    val byTorrent = kept.groupBy { it.infoHash }
    val list = kept.map { e ->
        val total = torrentBytes.getValue(e.infoHash)
        val siblings = byTorrent.getValue(e.infoHash)
        val own = when {
            e.sizeBytes > 0 -> e.sizeBytes.coerceAtMost(total)
            // An older entry without a size: what the torrent holds beyond its episodes' known sizes, shared out.
            else -> {
                val known = siblings.sumOf { it.sizeBytes.coerceAtLeast(0) }
                (total - known).coerceAtLeast(0) / siblings.count { it.sizeBytes <= 0 }
            }
        }
        KeptDownload(e, own, total, siblings.size - 1)
    }
    return list to torrentBytes.values.sum()
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val engine: TorrentEngine,
    private val index: DownloadIndex,
    private val catalog: CatalogRepository,
) : ViewModel() {
    private val work = WorkManager.getInstance(context)

    private val listed: Flow<DownloadsState> = combine(
        work.getWorkInfosByTagFlow(DownloadWorker.TAG_ALL),
        work.getWorkInfosByTagFlow(DownloadWorker.TAG_MANUAL),
        index.entries,
    ) { auto, manual, entries ->
        val queued = (auto.map { it to false } + manual.map { it to true })
            .filter { (info, _) -> !info.state.isFinished }
            .distinctBy { (info, _) -> info.id }
            .map { (info, isManual) -> queuedOf(info, isManual) }
            .sortedWith(compareByDescending<QueuedDownload> { it.running }.thenBy { it.title })
        // What the cache trim or Clear cache deleted isn't listed (and is forgotten).
        val (kept, keptBytes) = keptDownloads(entries, engine::cachedBytes)
        if (kept.size != entries.size) {
            val present = kept.map { it.entry.infoHash }.toSet()
            index.prune { it in present }
        }
        DownloadsState(loaded = true, queued = queued, kept = kept.sortedByDescending { it.entry.downloadedAt }, keptBytes = keptBytes)
    }

    /** With the shows looked up only when others are listed, not at each step of a download. */
    val state: StateFlow<DownloadsState> = flow {
        var shows = emptyMap<Int, Anime>()
        var ids = emptySet<Int>()
        listed.collect { s ->
            val now = (s.queued.mapNotNull { it.anilistId } + s.kept.map { it.entry.anilistId }).toSet()
            if (now != ids) shows = now.mapNotNull { catalog.cached(it) }.associateBy { it.id }
            ids = now
            emit(s.copy(shows = shows))
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsState())

    private fun queuedOf(info: WorkInfo, manual: Boolean): QueuedDownload {
        val tagged = DownloadTags.read(info.tags)
        val running = info.state == WorkInfo.State.RUNNING
        return QueuedDownload(
            id = info.id,
            title = tagged?.title ?: "New episode",
            anilistId = tagged?.anilistId,
            episode = tagged?.episode,
            running = running,
            progress = if (running) info.progress.getFloat(DownloadWorker.KEY_PROGRESS, -1f).takeIf { it >= 0 } else null,
            manual = manual,
        )
    }

    fun cancel(id: UUID) {
        work.cancelWorkById(id)
    }

    /** Deletes [d]'s files; false when its torrent is in use (playing, say) and stays. */
    fun delete(d: KeptDownload, done: (Boolean) -> Unit) = viewModelScope.launch {
        val deleted = withContext(Dispatchers.IO) {
            engine.deleteCached(d.entry.infoHash).also { ok ->
                // Other episodes of the same torrent (a season batch) went with it. The index writes its file: off
                // the main thread.
                if (ok) index.prune { it != d.entry.infoHash }
            }
        }
        done(deleted)
    }
}

/**
 * Downloads: what's queued or downloading (background downloads of new episodes, and episodes asked for on a show
 * page), and the episodes on disk, to play or delete.
 */
@Composable
fun DownloadsScreen(onBack: () -> Unit, onPlay: (anilistId: Int, episode: Int) -> Unit, vm: DownloadsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<KeptDownload?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Downloads", onBack)
        if (state.loaded && state.queued.isEmpty() && state.kept.isEmpty()) {
            MessageBox(
                "Use the download button next to Play on a show's page, or turn on automatic downloads of new episodes in " +
                    "Settings → Notifications.",
                icon = Icons.Outlined.Download,
                title = "Nothing downloaded yet",
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (state.queued.isNotEmpty()) {
                item(key = "h-queued") { ListHeading("Downloading") }
                items(state.queued, key = { "q-${it.id}" }) { q -> QueuedRow(q, state.shows[q.anilistId], onCancel = { vm.cancel(q.id) }) }
            }
            if (state.kept.isNotEmpty()) {
                item(key = "h-kept") { ListHeading("On this device · ${formatBytes(state.keptBytes)}") }
                items(state.kept, key = { "k-${it.entry.infoHash}-${it.entry.anilistId}-${it.entry.episode}" }) { k ->
                    KeptRow(k, state.shows[k.entry.anilistId], onPlay = { onPlay(k.entry.anilistId, k.entry.episode) }, onDelete = { deleting = k })
                }
                item(key = "note") {
                    QuietText("Downloads live in the torrent cache: its limit (Settings → Storage) applies, oldest first.", Modifier.padding(16.dp))
                }
            }
        }
    }

    deleting?.let { d ->
        SlideAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete download?") },
            text = {
                val what = if (d.othersInTorrent == 0) "${d.entry.title} (${formatBytes(d.bytes)}) is deleted"
                else "${d.entry.title} comes in one download with ${d.othersInTorrent} other " +
                    "episode${if (d.othersInTorrent == 1) "" else "s"} listed here: all of it (${formatBytes(d.torrentBytes)}) is deleted"
                Text("$what from this device. Watching it later streams it again.")
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.delete(d) { ok -> if (!ok) Toast.makeText(context, "It's in use right now; try again after watching", Toast.LENGTH_LONG).show() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun QueuedRow(q: QueuedDownload, show: Anime?, onCancel: () -> Unit) {
    val (title, episode) = PlaybackRequest.split(q.title)
    val state = when {
        q.running && q.progress != null -> "${(q.progress * 100).toInt()}%"
        q.running -> "Starting…"
        q.manual -> "Waiting for a connection"
        else -> "Waiting for Wi-Fi"
    }
    ShowRow(show, title, button = { HintIconButton(Icons.Filled.Close, "Cancel download", onCancel) }) {
        QuietText(listOfNotNull(episode, state).joinToString(" · "))
        if (q.running) {
            val line = Modifier.fillMaxWidth().padding(top = 6.dp)
            if (q.progress != null) LinearProgressIndicator(progress = { q.progress }, modifier = line, gapSize = 0.dp, drawStopIndicator = {}) else LinearProgressIndicator(line)
        }
    }
}

@Composable
private fun KeptRow(k: KeptDownload, show: Anime?, onPlay: () -> Unit, onDelete: () -> Unit) {
    val (title, episode) = PlaybackRequest.split(k.entry.title)
    ShowRow(
        show,
        title,
        Modifier.clickable(onClickLabel = "Play", onClick = onPlay),
        button = { HintIconButton(Icons.Outlined.Delete, "Delete download", onDelete, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    ) {
        QuietText(listOfNotNull(episode, formatBytes(k.bytes)).joinToString(" · "))
    }
}
