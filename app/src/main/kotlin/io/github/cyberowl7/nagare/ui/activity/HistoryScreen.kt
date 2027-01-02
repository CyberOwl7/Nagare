package io.github.cyberowl7.nagare.ui.activity

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.HistoryItem
import io.github.cyberowl7.nagare.core.data.repo.HistoryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.describe
import io.github.cyberowl7.nagare.core.data.repo.message
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.HistoryCompare
import io.github.cyberowl7.nagare.core.model.HistoryTag
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.RemoteActivity
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.WatchEventType
import io.github.cyberowl7.nagare.core.model.WatchStats
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.components.EvenGrid
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.ListHeading
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.Pill
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.RowTime
import io.github.cyberowl7.nagare.ui.components.ShowRow
import io.github.cyberowl7.nagare.ui.components.formatTenths
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.select.selectableShow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
) {
    /** Each side by day, newest first: sorted out here, with the rest of the state, and not each time the list is laid out. */
    val localDays: Map<LocalDate, List<HistoryItem>> = local.groupBy { day(it.event.at / 1000) }
    val remoteDays: Map<LocalDate, List<RemoteActivity>> = remote.orEmpty().groupBy { day(it.createdAt) }
    val days: List<LocalDate> = (localDays.keys + remoteDays.keys).sortedDescending()
}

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

    val state: StateFlow<HistoryState> = combine(
        history.local,
        remote,
        loading,
        accounts.account.map { it != null }.distinctUntilChanged(),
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

/**
 * Activity › History: what Nagare recorded (episodes started, watched to the end, counted as watched at the
 * completion threshold, seasons finished, list changes) and what AniList knows, each alone or side by side, with
 * tags where the two differ.
 */
@Composable
fun HistoryScreen(onOpen: (Int) -> Unit, contentPadding: PaddingValues, vm: HistoryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    // Read in the card's own item below: a new number during playback mustn't sort the whole history into days again.
    val hasStats by remember { derivedStateOf { stats?.isEmpty == false } }
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(HistoryView.SPLIT) }
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (hasStats) item(key = "stats") { stats?.let { StatsCard(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) } }
        if (!state.linked) {
            item(key = "link") { Note("Log in to AniList to compare this with what AniList knows.") }
            localItems(state, onOpen)
            return@LazyColumn
        }
        item(key = "view") { ViewPicker(view, { view = it }, syncing, vm::sync) }
        when (view) {
            HistoryView.LOCAL -> localItems(state, onOpen)
            HistoryView.ANILIST -> remoteItems(state, onOpen)
            HistoryView.SPLIT -> bothItems(state, onOpen)
        }
    }
}

/** Which side to show, and next to it the button that syncs the two now. */
@Composable
private fun ViewPicker(view: HistoryView, onView: (HistoryView) -> Unit, syncing: Boolean, onSync: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            HistoryView.entries.forEachIndexed { i, v ->
                SegmentedButton(selected = view == v, onClick = { onView(v) }, shape = SegmentedButtonDefaults.itemShape(i, HistoryView.entries.size)) {
                    Text(v.label, maxLines = 1, softWrap = false)
                }
            }
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (syncing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else HintIconButton(Icons.Filled.Sync, "Sync with AniList", onSync)
        }
    }
}

private const val NOTHING_RECORDED = "Episodes you start, finish and mark show up here."

private fun LazyListScope.localItems(state: HistoryState, onOpen: (Int) -> Unit) {
    if (state.local.isEmpty()) item { MessageBox(NOTHING_RECORDED, Modifier.padding(top = 40.dp), icon = Icons.Filled.History, title = "No history yet") }
    state.localDays.forEach { (day, items) ->
        item(key = "ld$day", contentType = "day") { DayHeader(day) }
        items(items, key = { "l${it.event.id}" }, contentType = { "row" }) { LocalRow(it, state.localTags[it.event.id].orEmpty(), state.titleLanguage, compact = false, onOpen) }
    }
}

private fun LazyListScope.remoteItems(state: HistoryState, onOpen: (Int) -> Unit) {
    remoteNote(state)?.let { item { Note(it) } }
    state.remoteDays.forEach { (day, items) ->
        item(key = "rd$day", contentType = "day") { DayHeader(day) }
        items(items, key = { "r${it.id}" }, contentType = { "row" }) { RemoteRow(it, state.remoteTags[it.id].orEmpty(), state.titleLanguage, compact = false, onOpen) }
    }
}

/** Both sides, day by day: a day's heading stands above what each of them has for it. */
private fun LazyListScope.bothItems(state: HistoryState, onOpen: (Int) -> Unit) {
    item(key = "sides") { SideBySide({ ColumnTitle("Nagare") }, { ColumnTitle("AniList") }) }
    val localNote = NOTHING_RECORDED.takeIf { state.local.isEmpty() }
    val remoteNote = remoteNote(state)
    if (localNote != null || remoteNote != null) {
        item(key = "notes") { SideBySide({ localNote?.let { Note(it) } }, { remoteNote?.let { Note(it) } }) }
    }
    state.days.forEach { day ->
        val left = state.localDays[day].orEmpty()
        val right = state.remoteDays[day].orEmpty()
        item(key = "bd$day", contentType = "day") { DayHeader(day) }
        items(maxOf(left.size, right.size), key = { "b$day-$it" }, contentType = { "row" }) { i ->
            SideBySide(
                { left.getOrNull(i)?.let { LocalRow(it, state.localTags[it.event.id].orEmpty(), state.titleLanguage, compact = true, onOpen) } },
                { right.getOrNull(i)?.let { RemoteRow(it, state.remoteTags[it.id].orEmpty(), state.titleLanguage, compact = true, onOpen) } },
            )
        }
    }
}

@Composable
private fun SideBySide(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Box(Modifier.weight(1f)) { left() }
        Box(Modifier.weight(1f)) { right() }
    }
}

/** Why AniList's side is empty; null when it isn't. */
private fun remoteNote(state: HistoryState): String? = when {
    !state.remote.isNullOrEmpty() -> null
    state.remote != null -> "AniList has no list activity for you yet."
    state.remoteError != null -> "Couldn't load AniList's history: ${state.remoteError}"
    state.loadingRemote -> "Loading…"
    else -> "Nothing yet"
}

@Composable
private fun LocalRow(item: HistoryItem, tags: Set<HistoryTag>, lang: TitleLanguage, compact: Boolean, onOpen: (Int) -> Unit) {
    val e = item.event
    HistoryRow(
        anime = item.anime,
        title = item.anime?.title?.preferred(lang) ?: "Show ${e.anilistId}",
        line = localLine(item),
        atSec = e.at / 1000,
        tags = tags,
        highlight = e.type == WatchEventType.SEASON_FINISHED,
        compact = compact,
        onOpen = { onOpen(e.anilistId) },
    )
}

@Composable
private fun RemoteRow(a: RemoteActivity, tags: Set<HistoryTag>, lang: TitleLanguage, compact: Boolean, onOpen: (Int) -> Unit) {
    HistoryRow(
        anime = a.anime,
        title = a.anime.title.preferred(lang),
        line = remoteLine(a),
        atSec = a.createdAt,
        tags = tags,
        highlight = a.completes,
        compact = compact,
        onOpen = { onOpen(a.anime.id) },
    )
}

/** AniList says "watched episode" with "4" or, for several at once, "4 - 5". */
internal fun remoteLine(a: RemoteActivity): String {
    val several = a.progress?.contains(" - ") == true
    val what = if (several && a.status.endsWith("episode")) a.status + "s" else a.status
    return listOfNotNull(what.replaceFirstChar { it.uppercase() }, a.progress?.replace(" - ", "–")).joinToString(" ")
}

private fun localLine(item: HistoryItem): String {
    val e = item.event
    val episode = e.episode?.let { if (item.anime?.isMovie == true) null else "Episode $it" }
    val what = when (e.type) {
        WatchEventType.STATUS, WatchEventType.ADDED -> {
            val status = ListStatus.parse(e.detail)
            if (e.type == WatchEventType.ADDED) "Added to ${status?.label ?: "the library"}" else "Moved to ${status?.label ?: e.detail}"
        }
        // The share that counts as watched (its detail) is a setting, the same for nearly every episode.
        WatchEventType.COUNTED -> "Watched"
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
    ShowRow(
        anime,
        title,
        Modifier.selectableShow(anime, onOpen),
        compact = compact,
        trailing = { if (!compact) RowTime(atSec * 1000) },
    ) {
        QuietText(
            line,
            color = if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (compact) 2 else 1,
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
}

/** Time watched, episodes, the recent pace and favourite genres. */
@Composable
private fun StatsCard(stats: WatchStats, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            val numbers = listOf(
                formatWatchTime(stats.watchedMs) to "watched",
                stats.episodes.toString() to if (stats.episodes == 1) "episode" else "episodes",
                stats.shows.toString() to if (stats.shows == 1) "show" else "shows",
                formatTenths(stats.perWeek) to "a week lately",
            )
            val textScale = LocalDensity.current.fontScale
            BoxWithConstraints {
                // Large text on a small phone: two by two.
                EvenGrid(numbers.size, columns = if (maxWidth >= STATS_LINE * textScale) numbers.size else 2, gap = 8.dp) { i ->
                    Stat(numbers[i].first, numbers[i].second)
                }
            }
            if (stats.topGenres.isNotEmpty()) QuietText("Most watched: " + stats.topGenres.joinToString(", "), Modifier.padding(top = 8.dp))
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

@Composable
private fun DayHeader(day: LocalDate) {
    ListHeading(LocalFormats.current.day(day))
}

@Composable
private fun ColumnTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp, top = 12.dp))
}

@Composable
private fun Note(text: String) {
    QuietText(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/** The narrowest card, at normal text size, whose numbers go on one line. */
private val STATS_LINE = 280.dp

private fun day(epochSec: Long): LocalDate = Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).toLocalDate()
