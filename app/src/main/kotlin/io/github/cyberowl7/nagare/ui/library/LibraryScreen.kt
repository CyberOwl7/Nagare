package io.github.cyberowl7.nagare.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.LibrarySort
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryItem
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRepository
import io.github.cyberowl7.nagare.core.data.repo.SyncRequester
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.PlanningPick
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.TitleQuery
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.MenuItem
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.PosterGrid
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.episodeCount
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.starScore
import io.github.cyberowl7.nagare.ui.home.BarButton
import io.github.cyberowl7.nagare.ui.home.StripItem
import io.github.cyberowl7.nagare.ui.home.TabStrip
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    private val settings: SettingsRepository,
    activity: ActivityRepository,
    private val syncRequester: SyncRequester,
) : ViewModel() {
    val state: StateFlow<LibraryState> = combine(
        library.library, sync.pendingCount, accounts.account,
        settings.settings.map { it.titleLanguage }.distinctUntilChanged(),
        activity.stats.map { it.topGenres }.distinctUntilChanged().flowOn(Dispatchers.Default),
    ) { items, pending, account, lang, genres ->
        LibraryState(items, pending, account, lang, genres)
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

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { settings.setLibrarySort(sort) }
    }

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
    /** [matches] list by list: sorted out once, with the search, for the header's counts and every page. */
    val byStatus: Map<ListStatus, List<Pair<LibraryItem, Double>>> = matches.groupBy { it.first.entry.status }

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

private val LibrarySort.label: String
    get() = when (this) {
        LibrarySort.UPDATED -> "Recently updated"
        LibrarySort.TITLE -> "Title"
        LibrarySort.SCORE -> "Score"
        LibrarySort.AIRING -> "Next episode"
    }

/** The library's lists, one page each in the header's pill. */
val libraryStatuses = ListStatus.entries

/** The library's lists by name, each with how many shows it holds (or, while searching, how many match), and the sort order. */
@Composable
fun LibraryListsBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    position: () -> Float,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    vm: LibraryViewModel,
    modifier: Modifier = Modifier,
) {
    val search by vm.search.collectAsStateWithLifecycle()
    val items = remember(search) {
        libraryStatuses.map { StripItem(it.label, search.byStatus[it].orEmpty().size) }
    }
    var sortMenu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TabStrip(items, selected, onSelect, position, Modifier.weight(1f).padding(end = 4.dp).clip(CircleShape))
        BarButton(Icons.AutoMirrored.Filled.Sort, "Sort") { sortMenu = true }
    }
    MenuSheet(expanded = sortMenu, onDismissRequest = { sortMenu = false }, title = "Sort by") {
        LibrarySort.entries.forEach { option ->
            MenuItem(
                text = { Text(option.label) },
                onClick = { onSort(option); sortMenu = false },
                trailingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            )
        }
    }
}

/** Syncing the library with AniList, with how many changes wait for it; or connecting it. */
@Composable
fun LibrarySyncButton(vm: LibraryViewModel, onOpenAniList: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.account != null) {
        BadgedBox(badge = { if (state.pendingSync > 0) Badge { Text("${state.pendingSync}") } }) {
            BarButton(Icons.Filled.Sync, "Sync with AniList", vm::syncNow)
        }
    } else {
        BarButton(Icons.Filled.CloudOff, "Not syncing: connect AniList", onOpenAniList)
    }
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
    val status = libraryStatuses[page]
    val searching = search.active
    val items = remember(search, status, sort, state.titleLanguage) {
        val inList = search.byStatus[status].orEmpty()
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
        NoMatches(search.query, status, search.byStatus, contentPadding, onSelectList, onSearchDiscover)
    } else if (state.items.isEmpty()) {
        val connect = state.account == null
        MessageBox(
            if (connect) "Shows you watch or add land here. Already on AniList? Bring your list over, with or without logging in."
            else "Shows you watch or add land here.",
            Modifier.padding(contentPadding),
            "Discover shows",
            onDiscover,
            icon = Icons.Outlined.VideoLibrary,
            title = "Your library is empty",
        ) {
            if (connect) OutlinedButton(onClick = onOpenAniList, modifier = Modifier.padding(top = 8.dp)) { Text("Bring my AniList list") }
        }
    } else if (items.isEmpty()) {
        MessageBox(
            when (status) {
                ListStatus.CURRENT -> "Start an episode, or add a show from Discover."
                ListStatus.PLANNING -> "Add shows from Discover to watch them later."
                ListStatus.COMPLETED -> "Shows land here once you've watched every episode."
                else -> "Move a show here from its page."
            },
            Modifier.padding(contentPadding),
            "Discover shows",
            onDiscover,
            icon = Icons.Outlined.VideoLibrary,
            title = "Nothing in ${status.label} yet",
        )
    } else {
        PosterGrid(
            PaddingValues(
                start = 16.dp, end = 16.dp,
                top = LIST_TOP + contentPadding.calculateTopPadding(), bottom = 16.dp + contentPadding.calculateBottomPadding(),
            ),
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
                PosterCard(
                    anime,
                    state.titleLanguage,
                    onClick = { onOpen(anime.id) },
                    subtitle = episodesLine(anime, watched),
                    // Only where new episodes are what's waited for: a planned show would count every one.
                    badge = if (behind > 0 && (status == ListStatus.CURRENT || status == ListStatus.PAUSED)) "$behind new" else null,
                    progress = anime.episodes?.takeIf { it > 0 }?.let { watched.toFloat() / it },
                )
            }
        }
    }
}

/** What's under a poster: "5 / 24 episodes", "24 episodes" before the first one, or "Movie". */
internal fun episodesLine(anime: Anime, watched: Int): String {
    val total = anime.episodes
    return when {
        anime.isMovie -> anime.format.label
        total != null && watched == 0 -> episodeCount(total)
        total != null -> "$watched / ${episodeCount(total)}"
        watched > 0 -> "$watched watched"
        else -> anime.format.label
    }
}

/** Above a list's first posters. */
private val LIST_TOP = 8.dp

/** A search that found nothing in this list: the other lists that have matches, and a way on to AniList. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoMatches(
    query: String,
    status: ListStatus,
    elsewhere: Map<ListStatus, List<Pair<LibraryItem, Double>>>,
    contentPadding: PaddingValues,
    onSelectList: (Int) -> Unit,
    onSearchDiscover: (String) -> Unit,
) {
    MessageBox(
        if (elsewhere.isEmpty()) "None of your lists has it. It may still be on AniList." else "Found in your other lists:",
        Modifier.padding(contentPadding),
        icon = Icons.Filled.SearchOff,
        title = "No match for \"$query\" in ${status.label}",
    ) {
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            libraryStatuses.forEachIndexed { i, s ->
                val n = elsewhere[s]?.size ?: return@forEachIndexed
                AssistChip(onClick = { onSelectList(i) }, label = { Text("${s.label} $n") })
            }
        }
        Button(onClick = { onSearchDiscover(query) }, modifier = Modifier.padding(top = 12.dp)) { Text("Search AniList") }
    }
}

/** "Pick something for me": a show from the list at random, weighted by its score and the user's favourite genres. */
@Composable
private fun PickForMe(shows: List<Anime>, favouriteGenres: List<String>, lang: TitleLanguage, onOpen: (Int) -> Unit) {
    var picked by remember { mutableStateOf<Anime?>(null) }
    OutlinedButton(onClick = { picked = PlanningPick.pick(shows, favouriteGenres) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Casino, null)
        Text("Pick something for me", modifier = Modifier.padding(start = 8.dp))
    }
    val show = picked ?: return
    SlideAlertDialog(
        onDismissRequest = { picked = null },
        title = { Text("How about this?") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(
                    show.coverUrl,
                    Modifier.size(width = 72.dp, height = 102.dp).clip(MaterialTheme.shapes.small),
                    show.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Column(Modifier.padding(start = 14.dp)) {
                    Text(show.title.preferred(lang), style = MaterialTheme.typography.titleMedium)
                    val line = listOfNotNull(
                        show.starScore,
                        show.episodes?.let(::episodeCount),
                    ).joinToString(" · ")
                    if (line.isNotEmpty()) QuietText(line)
                    if (show.genres.isNotEmpty()) QuietText(show.genres.take(4).joinToString(", "))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                picked = null
                onOpen(show.id)
            }) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = { picked = PlanningPick.pick(shows, favouriteGenres, avoid = show.id) }) { Text("Another") }
        },
    )
}
