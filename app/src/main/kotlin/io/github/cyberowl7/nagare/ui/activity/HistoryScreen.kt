package io.github.cyberowl7.nagare.ui.activity

import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.describe
import io.github.cyberowl7.nagare.core.data.repo.message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.ui.select.selectionStripes
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.model.WatchStats
import androidx.compose.material3.Surface
import io.github.cyberowl7.nagare.core.data.repo.HistoryItem
import io.github.cyberowl7.nagare.core.data.repo.HistoryRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.HistoryCompare
import io.github.cyberowl7.nagare.core.model.HistoryTag
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.Pill
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.select.selectableShow
import io.github.cyberowl7.nagare.ui.home.COMPACT_ITEM
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Which side History shows: Nagare's own record, AniList's, or both side by side. */
enum class HistoryView(val label: String) { LOCAL("Nagare"), SPLIT("Both"), ANILIST("AniList") }

data class HistoryState(
    val local: List<HistoryItem> = emptyList(),
    /** Null until loaded, and without an account. */
    val remote: List<RemoteActivity>? = null,
    val linked: Boolean = false,
    val remoteError: String? = null,
    val loadingRemote: Boolean = false,
    val localTags: Map<Long, Set<HistoryTag>> = emptyMap(),
    val remoteTags: Map<Long, Set<HistoryTag>> = emptyMap(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val history: HistoryRepository,
    private val syncRepository: SyncRepository,
    activity: ActivityRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val remote = MutableStateFlow<Result<List<RemoteActivity>>?>(null)
    private val loading = MutableStateFlow(false)
    private val _syncing = MutableStateFlow(false)

    /** A sync with AniList ([sync]) is running. */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)

    /** How each sync went, to show once. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** An AniList account is linked. */
    val linked: StateFlow<Boolean> = accounts.account.map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val state: StateFlow<HistoryState> = combine(
        history.local,
        remote,
        loading,
        linked,
        settings.settings.map { it.titleLanguage }.distinctUntilChanged(),
    ) { local, r, busy, linked, lang ->
        val remoteList = r?.getOrNull()
        val events = local.map { it.event }
        HistoryState(
            local = local,
            remote = remoteList,
            linked = linked,
            remoteError = r?.exceptionOrNull()?.let { it.message ?: "Couldn't reach AniList" },
            loadingRemote = busy,
            localTags = HistoryCompare.localTags(events, if (linked) remoteList else null),
            remoteTags = remoteList?.let { HistoryCompare.remoteTags(it, events) }.orEmpty(),
            titleLanguage = lang,
        )
    }.flowOn(Dispatchers.Default) // Comparing with AniList's list scans every event: off the main thread.
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    /**
     * The numbers at the top; null until read. Apart from [state]: they change with every progress save during
     * playback, which mustn't compare the whole history with AniList's again.
     */
    val stats: StateFlow<WatchStats?> = activity.stats.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        refresh()
    }

    /** Syncs the library with AniList now (sends what's waiting, fetches what changed there), then reloads AniList's side. */
    fun sync() {
        if (_syncing.value) return
        _syncing.value = true
        viewModelScope.launch {
            val text = try {
                attempt { syncRepository.sync().message() }.getOrElse(::describe)
            } finally {
                _syncing.value = false
            }
            _messages.send(text)
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            loading.value = true
            remote.value = try {
                attempt { history.remote() }.fold({ it?.let { r -> Result.success(r) } }, { Result.failure(it) })
            } finally {
                loading.value = false
            }
        }
    }
}

/** History's header button: sync with AniList now (only with an account linked). */
@Composable
fun HistoryActions(button: @Composable (ImageVector, String, () -> Unit) -> Unit, vm: HistoryViewModel = hiltViewModel()) {
    val linked by vm.linked.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    if (!linked) return
    if (syncing) {
        Box(Modifier.size(COMPACT_ITEM), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    } else {
        button(Icons.Filled.Sync, "Sync with AniList", vm::sync)
    }
}

/**
 * Activity › History: what Nagare recorded (episodes started, watched to the end, counted as watched at the
 * completion threshold, seasons finished, list changes) and what AniList knows, each alone or side by side, with
 * tags where the two differ.
 */
@Composable
fun HistoryScreen(onOpen: (Int) -> Unit, contentPadding: PaddingValues, vm: HistoryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val watchStats by vm.stats.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(HistoryView.SPLIT) }
    val shown = if (state.linked) view else HistoryView.LOCAL
    val lang = state.titleLanguage
    Column(Modifier.fillMaxSize()) {
        val top = contentPadding.calculateTopPadding()
        val bottom = contentPadding.calculateBottomPadding()
        val stats = watchStats?.takeUnless { it.isEmpty }
        if (stats != null) StatsCard(stats, Modifier.padding(start = 16.dp, end = 16.dp, top = top, bottom = 4.dp))
        val rowTop = if (stats != null) 4.dp else top
        if (state.linked) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = rowTop, bottom = 4.dp)) {
                HistoryView.entries.forEachIndexed { i, v ->
                    SegmentedButton(selected = view == v, onClick = { view = v }, shape = SegmentedButtonDefaults.itemShape(i, HistoryView.entries.size)) {
                        Text(v.label)
                    }
                }
            }
        }
        val padding = PaddingValues(top = if (state.linked) 4.dp else rowTop, bottom = bottom)
        when (shown) {
            HistoryView.LOCAL -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (!state.linked) item { Note("Log in to AniList to compare this with what AniList knows.") }
                localItems(state, lang, compact = false, onOpen)
            }
            HistoryView.ANILIST -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                remoteItems(state, lang, compact = false, onOpen)
            }
            HistoryView.SPLIT -> Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = padding) {
                    item { ColumnTitle("Nagare") }
                    localItems(state, lang, compact = true, onOpen)
                }
                VerticalDivider()
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = padding) {
                    item { ColumnTitle("AniList") }
                    remoteItems(state, lang, compact = true, onOpen)
                }
            }
        }
    }
}

private fun LazyListScope.localItems(state: HistoryState, lang: TitleLanguage, compact: Boolean, onOpen: (Int) -> Unit) {
    if (state.local.isEmpty()) {
        item { Note("Episodes you start, finish and mark show up here.") }
        return
    }
    val byDay = state.local.groupBy { day(it.event.at / 1000) }
    byDay.forEach { (day, items) ->
        item(key = "ld$day") { DayHeader(day) }
        items(items, key = { "l${it.event.id}" }) { item ->
            val e = item.event
            HistoryRow(
                anime = item.anime,
                title = item.anime?.title?.preferred(lang) ?: "Show ${e.anilistId}",
                line = localLine(item),
                atSec = e.at / 1000,
                tags = state.localTags[e.id].orEmpty(),
                highlight = e.type == WatchEventType.SEASON_FINISHED,
                compact = compact,
                onOpen = { onOpen(e.anilistId) },
            )
        }
    }
}

private fun LazyListScope.remoteItems(state: HistoryState, lang: TitleLanguage, compact: Boolean, onOpen: (Int) -> Unit) {
    val remote = state.remote
    when {
        !state.linked -> item { Note("Log in to AniList to see its history here.") }
        state.remoteError != null && remote == null -> item { Note("Couldn't load AniList's history: ${state.remoteError}") }
        remote == null -> item { Note(if (state.loadingRemote) "Loading…" else "Nothing yet") }
        remote.isEmpty() -> item { Note("AniList has no list activity for you yet.") }
        else -> remote.groupBy { day(it.createdAt) }.forEach { (day, items) ->
            item(key = "rd$day") { DayHeader(day) }
            items(items, key = { "r${it.id}" }) { a ->
                HistoryRow(
                    anime = a.anime,
                    title = a.anime.title.preferred(lang),
                    line = listOfNotNull(a.status.replaceFirstChar { it.uppercase() }, a.progress).joinToString(" "),
                    atSec = a.createdAt,
                    tags = state.remoteTags[a.id].orEmpty(),
                    highlight = a.completes,
                    compact = compact,
                    onOpen = { onOpen(a.anime.id) },
                )
            }
        }
    }
}

private fun localLine(item: HistoryItem): String {
    val e = item.event
    val episode = e.episode?.let { if (item.anime?.isMovie == true) null else "Episode $it" }
    val what = when (e.type) {
        WatchEventType.STATUS, WatchEventType.ADDED -> {
            val status = ListStatus.parse(e.detail)
            if (e.type == WatchEventType.ADDED) "Added to ${status?.label ?: "the library"}" else "Moved to ${status?.label ?: e.detail}"
        }
        WatchEventType.COUNTED -> listOfNotNull(e.type.label, e.detail).joinToString(" ")
        WatchEventType.SEASON_FINISHED -> listOfNotNull(e.type.label, e.detail?.let { "($it)" }).joinToString(" ")
        else -> e.type.label
    }
    return listOfNotNull(episode, what).joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(
    anime: Anime?,
    title: String,
    line: String,
    atSec: Long,
    tags: Set<HistoryTag>,
    highlight: Boolean,
    compact: Boolean,
    onOpen: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().selectableShow(anime, onOpen).padding(horizontal = if (compact) 8.dp else 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            anime?.coverUrl,
            Modifier.width(if (compact) 32.dp else 44.dp).height(if (compact) 46.dp else 62.dp).clip(MaterialTheme.shapes.small)
                .selectionStripes(anime),
            anime?.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh) ?: MaterialTheme.colorScheme.surfaceContainerHigh,
        )
        Column(Modifier.weight(1f).padding(start = if (compact) 8.dp else 14.dp)) {
            Text(title, style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tags.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tags.forEach { tag ->
                        val warn = tag == HistoryTag.NOT_ON_ANILIST || tag == HistoryTag.NOT_IN_NAGARE
                        Pill(
                            tag.label,
                            container = if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                            content = if (warn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (!compact) Text(LocalFormats.current.time(atSec * 1000), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Time watched, episodes, the recent pace and favourite genres, in one line each way it fits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsCard(stats: WatchStats, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Stat(formatWatchTime(stats.watchedMs), "watched")
                Stat(stats.episodes.toString(), if (stats.episodes == 1) "episode" else "episodes")
                Stat(stats.shows.toString(), if (stats.shows == 1) "show" else "shows")
                Stat(formatPerWeek(stats.perWeek), "a week lately")
            }
            if (stats.topGenres.isNotEmpty()) {
                Text(
                    "Most watched: " + stats.topGenres.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "45 min", "12 h", "3 d 4 h". */
internal fun formatWatchTime(ms: Long): String {
    val minutes = ms / 60_000
    val hours = minutes / 60
    return when {
        hours >= 48 -> "${hours / 24} d ${hours % 24} h"
        hours >= 1 -> "$hours h"
        else -> "$minutes min"
    }
}

/** "2", "1.5", "0.3" episodes. */
internal fun formatPerWeek(perWeek: Double): String {
    val tenths = (perWeek * 10 + 0.5).toLong()
    return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
}

@Composable
private fun DayHeader(day: LocalDate) {
    Text(
        LocalFormats.current.day(day),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ColumnTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
}

@Composable
private fun Note(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

private fun day(epochSec: Long): LocalDate = Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).toLocalDate()
