package io.github.cyberowl7.nagare.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.MenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryItem
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRequester
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.PlanningPick
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Casino
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.TitleQuery
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.cyberowl7.nagare.ui.components.LocalUiDims
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.label
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryState(
    val items: List<LibraryItem> = emptyList(),
    val pendingSync: Int = 0,
    val account: Account? = null,
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    /** The genres watched most, for "Pick something for me". */
    val favouriteGenres: List<String> = emptyList(),
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    library: LibraryRepository,
    sync: SyncRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
    activity: ActivityRepository,
    private val syncRequester: SyncRequester,
) : ViewModel() {
    val state: StateFlow<LibraryState> = combine(
        library.library, sync.pendingCount, accounts.account, settings.settings, activity.stats.map { it.topGenres }.distinctUntilChanged().flowOn(Dispatchers.Default),
    ) { items, pending, account, s, genres ->
        LibraryState(items, pending, account, s.titleLanguage, genres)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    /**
     * Search within the lists (the header's search button on the Library tab): only the device's own data, no
     * network. Compose state, like Discover's, so typing never lags a keystroke behind.
     */
    var query by mutableStateOf("")
        private set

    fun onQueryChange(q: String) {
        query = q
    }

    /**
     * The library's matches for [query], worked out once (for the list counts and every page) off the main thread,
     * a moment after typing pauses: scoring a large library on each keystroke made typing stutter.
     */
    @OptIn(FlowPreview::class)
    val search: StateFlow<LibrarySearch> = combine(
        state.map { it.items }.distinctUntilChanged(),
        snapshotFlow { query.trim() }.distinctUntilChanged().debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MS },
    ) { items, q -> LibrarySearch.of(items, q) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibrarySearch())

    fun syncNow() = syncRequester.requestSync()
}

/**
 * A search within the lists: the library shows matching [query] (all of them when not [active]), each with how
 * closely its titles match. Not [active] for blank text or text that's only punctuation, which looks for nothing.
 */
data class LibrarySearch(
    val query: String = "",
    val active: Boolean = false,
    val matches: List<Pair<LibraryItem, Double>> = emptyList(),
) {
    companion object {
        /** Only shows whose details are cached: the rest can't be drawn, nor counted in the header. */
        fun of(items: List<LibraryItem>, query: String): LibrarySearch {
            val q = TitleQuery(query)
            if (q.isEmpty) return LibrarySearch(query, false, items.filter { it.anime != null }.map { it to 0.0 })
            val matches = items.mapNotNull { item -> item.anime?.let { q.score(it.title) }?.takeIf { it >= TitleQuery.MIN_SCORE }?.let { item to it } }
            return LibrarySearch(query, true, matches)
        }
    }
}

private const val SEARCH_DEBOUNCE_MS = 150L

enum class LibrarySort(val label: String) { UPDATED("Recently updated"), TITLE("Title"), SCORE("Score"), AIRING("Next episode") }

/** The library's lists, one page each in the header's pill. */
val libraryStatuses = ListStatus.entries

/** The Library tab's header actions: sorting, and syncing with AniList (or connecting it). */
@Composable
fun LibraryActions(sort: LibrarySort, onSort: (LibrarySort) -> Unit, onOpenAniList: () -> Unit, button: @Composable (ImageVector, String, () -> Unit) -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var sortMenu by remember { mutableStateOf(false) }
    Box {
        button(Icons.AutoMirrored.Filled.Sort, "Sort") { sortMenu = true }
        MenuSheet(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
            LibrarySort.entries.forEach { option ->
                MenuItem(
                    text = { Text(option.label) },
                    onClick = { onSort(option); sortMenu = false },
                    trailingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null) },
                )
            }
        }
    }
    if (state.account != null) {
        BadgedBox(badge = { if (state.pendingSync > 0) androidx.compose.material3.Badge { Text("${state.pendingSync}") } }) {
            button(Icons.Filled.Sync, "Sync with AniList", vm::syncNow)
        }
    } else {
        button(Icons.Filled.CloudOff, "Not syncing: connect AniList", onOpenAniList)
    }
}

/** How many shows a list holds (or, while searching, how many of them match), for its name in the header ("Watching 12"). */
@Composable
fun libraryCounts(vm: LibraryViewModel = hiltViewModel()): Map<ListStatus, Int> {
    val search by vm.search.collectAsStateWithLifecycle()
    return remember(search) { search.matches.groupingBy { it.first.entry.status }.eachCount() }
}

/** One of the library's lists ([page] indexes [libraryStatuses]). */
@Composable
fun LibraryPage(
    page: Int,
    sort: LibrarySort,
    onOpen: (Int) -> Unit,
    onDiscover: () -> Unit,
    onOpenAniList: () -> Unit,
    contentPadding: PaddingValues,
    /** While searching: shows the list at this index of [libraryStatuses] (another list with matches). */
    onSelectList: (Int) -> Unit = {},
    /** While searching: looks for the text on AniList instead. */
    onSearchDiscover: (String) -> Unit = {},
    vm: LibraryViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    StatusPage(state, search, page, sort, onOpen, onDiscover, onOpenAniList, contentPadding, onSelectList, onSearchDiscover)
}

@Composable
private fun StatusPage(
    state: LibraryState,
    search: LibrarySearch,
    page: Int,
    sort: LibrarySort,
    onOpen: (Int) -> Unit,
    onDiscover: () -> Unit,
    onOpenAniList: () -> Unit,
    contentPadding: PaddingValues,
    onSelectList: (Int) -> Unit,
    onSearchDiscover: (String) -> Unit,
) {
    val status = libraryStatuses[page]
    val searching = search.active
    val items = remember(search, status, sort, state.titleLanguage) {
        val inList = search.matches.filter { it.first.entry.status == status }
        // While searching, the closest titles come first (ties keep the chosen order).
        val list = inList.map { it.first }
        val sorted = when (sort) {
            LibrarySort.UPDATED -> list.sortedByDescending { it.entry.updatedAt }
            LibrarySort.TITLE -> list.map { it.anime!!.title.preferred(state.titleLanguage).lowercase() to it }
                .sortedBy { it.first }.map { it.second }
            LibrarySort.SCORE -> list.sortedByDescending { it.entry.rating ?: it.anime!!.averageScore?.div(10.0) ?: 0.0 }
            LibrarySort.AIRING -> list.sortedBy { it.anime!!.nextAiringAtEpochSec ?: Long.MAX_VALUE }
        }
        if (searching) {
            val score = inList.associate { it.first.entry.anilistId to it.second }
            sorted.sortedByDescending { score[it.entry.anilistId] ?: 0.0 }
        } else {
            sorted
        }
    }
    if (items.isEmpty() && searching) {
        NoMatches(search.query, status, search.matches, contentPadding, onSelectList, onSearchDiscover)
    } else if (items.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(contentPadding).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (state.items.isEmpty()) "Your library is empty" else "Nothing ${libraryStatuses[page].label.lowercase()} yet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (state.account == null && state.items.isEmpty()) {
                    "Shows you watch or add land here. Already on AniList? Bring your list over, with or without logging in."
                } else {
                    "Shows you add from Discover land here. Swipe sideways for the other lists."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
            Button(onClick = onDiscover, modifier = Modifier.padding(top = 16.dp)) { Text("Discover shows") }
            if (state.account == null && state.items.isEmpty()) {
                androidx.compose.material3.OutlinedButton(onClick = onOpenAniList, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Bring my AniList list")
                }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(LocalUiDims.current.gridMin),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = 16.dp + contentPadding.calculateTopPadding(), bottom = 16.dp + contentPadding.calculateBottomPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (status == ListStatus.PLANNING && !searching && items.size > 1) {
                item(key = "pick", span = { GridItemSpan(maxLineSpan) }) {
                    PickForMe(items.mapNotNull { it.anime }, state.favouriteGenres, state.titleLanguage, onOpen)
                }
            }
            items(items, key = { it.entry.anilistId }) { item ->
                val anime = item.anime!!
                val watched = item.entry.progress
                val behind = ((anime.availableEpisodes ?: 0) - watched).coerceAtLeast(0)
                val total = anime.episodes
                PosterCard(
                    anime,
                    state.titleLanguage,
                    onClick = { onOpen(anime.id) },
                    subtitle = when {
                        total != null -> "$watched / $total episodes"
                        else -> "$watched watched"
                    },
                    badge = if (behind > 0 && status != ListStatus.COMPLETED) "$behind new" else null,
                    progress = total?.takeIf { it > 0 }?.let { watched.toFloat() / it },
                )
            }
        }
    }
}

/** A search that found nothing in this list: the other lists that have matches, and a way on to AniList. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoMatches(
    query: String,
    status: ListStatus,
    matches: List<Pair<LibraryItem, Double>>,
    contentPadding: PaddingValues,
    onSelectList: (Int) -> Unit,
    onSearchDiscover: (String) -> Unit,
) {
    val elsewhere = remember(matches) { matches.groupingBy { it.first.entry.status }.eachCount() }
    Column(
        Modifier.fillMaxSize().padding(contentPadding).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No match for \"$query\" in ${status.label}", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (elsewhere.isNotEmpty()) {
            Text(
                "Found in your other lists:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                libraryStatuses.forEachIndexed { i, s ->
                    val n = elsewhere[s] ?: return@forEachIndexed
                    AssistChip(onClick = { onSelectList(i) }, label = { Text("${s.label} $n") })
                }
            }
        }
        Button(onClick = { onSearchDiscover(query) }, modifier = Modifier.padding(top = 16.dp)) { Text("Search AniList") }
    }
}

/** "Pick something for me": a show from the list at random, weighted by its score and the user's favourite genres. */
@Composable
private fun PickForMe(shows: List<Anime>, favouriteGenres: List<String>, lang: TitleLanguage, onOpen: (Int) -> Unit) {
    var picked by remember { mutableStateOf<Anime?>(null) }
    androidx.compose.material3.OutlinedButton(onClick = { picked = PlanningPick.pick(shows, favouriteGenres) }, modifier = Modifier.fillMaxWidth()) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Casino, null)
        Text("Pick something for me", modifier = Modifier.padding(start = 8.dp))
    }
    val show = picked ?: return
    io.github.cyberowl7.nagare.ui.components.SlideAlertDialog(
        onDismissRequest = { picked = null },
        title = { Text("How about this?") },
        text = {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                io.github.cyberowl7.nagare.ui.components.Artwork(
                    show.coverUrl,
                    Modifier.size(width = 72.dp, height = 102.dp).clip(MaterialTheme.shapes.small),
                    show.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Column(Modifier.padding(start = 14.dp)) {
                    Text(show.title.preferred(lang), style = MaterialTheme.typography.titleMedium)
                    val line = listOfNotNull(
                        show.averageScore?.let { "★ ${it / 10.0}" },
                        show.episodes?.let { if (it == 1) "1 episode" else "$it episodes" },
                    ).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (show.genres.isNotEmpty()) {
                        Text(show.genres.take(4).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                picked = null
                onOpen(show.id)
            }) { Text("Open") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { picked = PlanningPick.pick(shows, favouriteGenres, avoid = show.id) }) { Text("Another") }
        },
    )
}
