package io.github.cyberowl7.nagare.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.anilist.BrowseFeed
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.DiscoverRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.Suggestion
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimePage
import io.github.cyberowl7.nagare.core.model.FeedLayout
import io.github.cyberowl7.nagare.core.model.FeedSection
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.TitleQuery
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.LoadError
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.PlaceholderRail
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.PosterGrid
import io.github.cyberowl7.nagare.ui.components.PosterRail
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SearchField
import io.github.cyberowl7.nagare.ui.components.SectionHeader
import io.github.cyberowl7.nagare.ui.components.SlideSheet
import io.github.cyberowl7.nagare.ui.components.heroHeight
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.metaLine
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.settings.SwitchRow
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Discover rows; each also has a full "See all" grid. */
enum class BrowseKind(val title: String) {
    TRENDING("Trending now"),
    SEASON("This season"),
    NEXT_SEASON("Coming next season"),
    TOP_RATED("Top rated"),
    POPULAR("All-time popular"),
    GENRE("Genre"),
    ;

    suspend fun load(catalog: CatalogRepository, page: Int, genre: String?): AnimePage = when (this) {
        TRENDING -> catalog.trending(page)
        SEASON -> catalog.currentSeason(page)
        NEXT_SEASON -> catalog.nextSeason(page)
        TOP_RATED -> catalog.topRated(page)
        POPULAR -> catalog.popular(page)
        GENRE -> catalog.byGenre(genre.orEmpty(), page)
    }
}

data class DiscoverRows(
    val rows: Map<BrowseKind, List<Anime>> = emptyMap(),
    /** Rows of the genres the user pinned to the feed; empty for one that has nothing to show or couldn't be loaded. */
    val genreRows: Map<String, List<Anime>> = emptyMap(),
    val suggestions: List<Suggestion> = emptyList(),
    val genres: List<String> = emptyList(),
    val loading: Boolean = true,
    /** Pulled down for, so the pull's circle turns until it's over. */
    val refreshing: Boolean = false,
    val error: String? = null,
)

/** Search results for [query] (the trimmed text they answer). */
data class SearchResults(val query: String = "", val loading: Boolean = false, val items: List<Anime> = emptyList(), val error: String? = null)

data class DiscoverState(
    val rows: DiscoverRows = DiscoverRows(),
    val search: SearchResults = SearchResults(),
    /** Which list each library show is on, for search results' badges. */
    val statuses: Map<Int, ListStatus> = emptyMap(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val feed: FeedLayout = FeedLayout(),
    /** What was searched for before, the latest first. */
    val recentSearches: List<String> = emptyList(),
    /** Rows scroll sideways; off, each shows what fits and "See all" opens the rest. */
    val rowScroll: Boolean = true,
)

private data class FeedPrefs(val lang: TitleLanguage, val feed: FeedLayout, val hidden: Set<Int>, val rowScroll: Boolean)

@OptIn(FlowPreview::class)
@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val discover: DiscoverRepository,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val rows = MutableStateFlow(DiscoverRows())
    private val search = MutableStateFlow(SearchResults())
    /** Counts the "Retry" taps, each of which searches for the same text again. */
    private val searchRetries = MutableStateFlow(0)

    /**
     * The search field's text. Compose state, updated as it's typed: a value that comes back through a flow lags a
     * keystroke behind, which drops characters and breaks IME composition.
     */
    var query by mutableStateOf("")
        private set

    val state: StateFlow<DiscoverState> = combine(
        rows,
        search,
        library.statuses,
        combine(settings.settings, settings.showFlags) { st, flags -> FeedPrefs(st.titleLanguage, st.discoverFeed, flags.hidden, st.discoverRowScroll) },
        settings.recentSearches,
    ) { r, s, statuses, p, recent ->
        val ids = statuses.keys
        // "Not yet in the library": rows leave out what's already there (unless the feed is set to show them), and
        // hidden shows always; search leaves out hidden shows.
        fun fresh(list: List<Anime>) = list.filter { (!p.feed.hideInLibrary || it.id !in ids) && it.id !in p.hidden }
        val rows = r.copy(rows = r.rows.mapValues { fresh(it.value) }, genreRows = r.genreRows.mapValues { fresh(it.value) })
        DiscoverState(rows, s.copy(items = s.items.filter { it.id !in p.hidden }), statuses, p.lang, p.feed, recent, p.rowScroll)
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverState())

    init {
        refresh()
        // Pinned genres load when added, without reloading the rest of the feed. Not the first value: refresh() loads
        // those, and loading them here too asked AniList twice and blanked the rows in between.
        viewModelScope.launch {
            settings.settings.map { s -> s.discoverFeed.rows.mapNotNull { it.genre } }.distinctUntilChanged().drop(1).collectLatest { genres ->
                loadGenreRows(genres.filter { it !in rows.value.genreRows })
            }
        }
        viewModelScope.launch {
            val typed = snapshotFlow { query }.debounce(350).map { it.trim() }.distinctUntilChanged()
            combine(typed, searchRetries) { q, _ -> q }.collectLatest { q ->
                if (!TitleQuery.isSearchable(q)) {
                    search.value = SearchResults()
                    return@collectLatest
                }
                // Shows already on the device (the library, anything opened before) show at once; AniList's answer
                // joins them, closest titles first. Offline, the local matches stay.
                search.value = SearchResults(q, loading = true)
                val local = attempt { catalog.searchLocal(q) }.getOrDefault(emptyList())
                search.value = SearchResults(q, loading = true, items = local)
                search.value = attempt {
                    val remote = catalog.search(q).items
                    val localIds = local.mapTo(HashSet()) { it.id }
                    // A show both on the device and in AniList's answer takes AniList's copy: the cached one may be old.
                    val fresh = remote.associateBy { it.id }
                    val merged = local.map { fresh[it.id] ?: it } + remote.filter { it.id !in localIds }
                    SearchResults(q, items = withContext(Dispatchers.Default) { CatalogRepository.rankByTitle(q, merged) })
                }.getOrElse { if (local.isNotEmpty()) SearchResults(q, items = local) else SearchResults(q, error = it.message ?: "Search failed") }
            }
        }
    }

    fun onQueryChange(q: String) {
        query = q
    }

    fun retrySearch() = searchRetries.update { it + 1 }

    /** A search counts once it led to a show: half-typed ones aren't worth keeping. */
    fun keepSearch() {
        val q = query
        viewModelScope.launch { settings.addRecentSearch(q) }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { settings.clearRecentSearches() }
    }

    fun editFeed(change: (FeedLayout) -> FeedLayout) {
        viewModelScope.launch { settings.setDiscoverFeed(change(settings.current().discoverFeed)) }
    }

    fun setRowScroll(v: Boolean) {
        viewModelScope.launch { settings.setDiscoverRowScroll(v) }
    }

    fun resetFeed() {
        viewModelScope.launch { settings.resetDiscoverFeed() }
    }

    private suspend fun loadGenreRows(genres: List<String>) {
        if (genres.isEmpty()) return
        val loaded = coroutineScope {
            genres.map { g -> async { g to runCatching { catalog.byGenre(g, 1).items }.getOrDefault(emptyList()) } }.map { it.await() }
        }
        rows.update { it.copy(genreRows = it.genreRows.withRows(loaded.toMap())) }
    }

    /** These rows with [loaded] over them. One that came back empty is known as such, but doesn't replace what's there. */
    private fun Map<String, List<Anime>>.withRows(loaded: Map<String, List<Anime>>) =
        this + loaded.filter { (genre, list) -> list.isNotEmpty() || this[genre].isNullOrEmpty() }

    private fun show(feed: BrowseFeed, pinned: List<String>, loading: Boolean) {
        val kinds = mapOf(
            BrowseKind.TRENDING to feed.trending,
            BrowseKind.SEASON to feed.currentSeason,
            BrowseKind.NEXT_SEASON to feed.nextSeason,
            BrowseKind.TOP_RATED to feed.topRated,
            BrowseKind.POPULAR to feed.popular,
        )
        val genreRows = pinned.associateWith { feed.genreRows[it]?.items.orEmpty() }
        rows.update {
            DiscoverRows(kinds.mapValues { it.value.items }, it.genreRows.withRows(genreRows), it.suggestions, feed.genres, loading)
        }
    }

    fun refresh(pulled: Boolean = false) {
        rows.update { it.copy(loading = true, refreshing = pulled, error = null) }
        viewModelScope.launch {
            // Suggestions need the library and are a separate, optional request; until they arrive, the old ones stay.
            launch {
                if (settings.current().discoverFeed.isVisible(FeedSection.FOR_YOU)) attempt {
                    // Asked for before the update, which runs again when the feed's rows land in the meantime.
                    val suggestions = discover.suggestions(library.library.first())
                    rows.update { it.copy(suggestions = suggestions) }
                }
            }
            attempt {
                // Every row, the pinned genres' rows and the genre list come in one request (AniList allows few a minute).
                val pinned = settings.current().discoverFeed.rows.mapNotNull { it.genre }
                // The rows of last time meanwhile, instead of placeholders; they stay when AniList can't be reached.
                if (rows.value.rows.isEmpty()) attempt { catalog.savedFeed(pinned) }.getOrNull()?.let { show(it, pinned, loading = true) }
                show(catalog.feed(pinned), pinned, loading = false)
            }.onFailure { e -> rows.update { it.copy(loading = false, refreshing = false, error = e.message ?: "Couldn't reach AniList") } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    onOpen: (Int) -> Unit,
    onBrowse: (BrowseKind, String?) -> Unit,
    /** The search box shows after the header's search button (or while it holds text). */
    searchOpen: Boolean = true,
    /** Text to search for, handed over from elsewhere (the library's search); [onSeedUsed] clears it once taken. */
    seedQuery: String? = null,
    onSeedUsed: () -> Unit = {},
    /** The header's "Customize feed" button opens the editor; [onEditDone] closes it. */
    editing: Boolean = false,
    onEditDone: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    vm: DiscoverViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(seedQuery) {
        if (seedQuery != null) {
            vm.onQueryChange(seedQuery)
            onSeedUsed()
        }
    }
    FeedEditor(editing, state.feed, state.rows.genres, vm::editFeed, vm::resetFeed, onEditDone, state.rowScroll, vm::setRowScroll)
    val scroll = state.rowScroll
    Column(Modifier.fillMaxSize()) {
        val showSearch = searchOpen || vm.query.isNotBlank()
        if (showSearch) {
            Box(Modifier.padding(top = contentPadding.calculateTopPadding())) { SearchField(vm.query, vm::onQueryChange) }
        }
        val padding = if (showSearch) PaddingValues(bottom = contentPadding.calculateBottomPadding()) else contentPadding
        if (TitleQuery.isSearchable(vm.query)) {
            val open = { id: Int -> vm.keepSearch(); onOpen(id) }
            SearchResultsGrid(state, vm.query, open, vm::retrySearch, padding)
            return@Column
        }
        // Above the feed rather than in it, where the list would stay at its first row and leave this out of sight.
        if (showSearch && vm.query.isBlank() && state.recentSearches.isNotEmpty()) {
            RecentSearches(state.recentSearches, vm::onQueryChange, vm::clearRecentSearches)
        }
        val r = state.rows
        val feed = state.feed
        val hero = remember(r, feed) { if (feed.isVisible(FeedSection.HERO)) heroShows(r.rows[BrowseKind.TRENDING].orEmpty()) else emptyList() }
        /** A row of shows under its [title], placeholders until it's there; nothing when it stays empty. */
        fun LazyListScope.rail(id: String, title: String, shows: List<Anime>, loading: Boolean, onAll: () -> Unit) {
            if (shows.isNotEmpty()) {
                item(key = "h$id", contentType = "heading") { SectionHeader(title, action = "See all", onAction = onAll) }
                item(key = "r$id", contentType = "rail") { PosterRail(shows, state.titleLanguage, { onOpen(it.id) }, subtitle = ::metaLine, scroll = scroll) }
            } else if (loading) {
                item(key = "h$id", contentType = "heading") { SectionHeader(title) }
                item(key = "p$id") { PlaceholderRail(scroll = scroll) }
            }
        }
        PullToRefreshBox(isRefreshing = r.refreshing, onRefresh = { vm.refresh(pulled = true) }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (r.error != null && r.rows.isEmpty()) {
                    item { LoadError(r.error, { vm.refresh() }, Modifier.padding(top = 48.dp)) }
                }
                // A slot that's always there, like the hero's below: it shows at the top when a refresh fails.
                item(key = "note") { if (r.error != null && r.rows.isNotEmpty()) SavedFeedNote { vm.refresh(pulled = true) } }
                for (row in feed.visibleRows) {
                    val genre = row.genre
                    if (genre != null) {
                        val loading = r.loading || genre !in r.genreRows && r.error == null
                        rail("g$genre", genre, r.genreRows[genre].orEmpty(), loading) { onBrowse(BrowseKind.GENRE, genre) }
                        continue
                    }
                    when (val section = row.section!!) {
                        // The hero and "For you" load after the rows below them. Their slots always exist, so the list
                        // stays anchored at the top instead of keeping the first row in view and hiding them above it.
                        FeedSection.HERO -> {
                            item(key = "hero") {
                                when {
                                    hero.isNotEmpty() -> HeroPager(hero, state.titleLanguage, onOpen, swipe = scroll)
                                    // Same size as the hero, so the list anchors on this slot from the first frame.
                                    r.loading -> Box(
                                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).heroSize()
                                            .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer),
                                    )
                                }
                            }
                        }
                        FeedSection.FOR_YOU -> item(key = "for-you") {
                            if (r.suggestions.isNotEmpty()) {
                                Column {
                                    SectionHeader("For you", subtitle = "Based on what you've watched")
                                    // No grid of its own to open: without sideways scrolling, all of them wrap.
                                    PosterRail(r.suggestions.map { it.anime }, state.titleLanguage, { onOpen(it.id) }, scroll = scroll, wrap = true) { anime ->
                                        r.suggestions.firstOrNull { it.anime.id == anime.id }?.let { "Like ${it.because.title.preferred(state.titleLanguage)}" }
                                    }
                                }
                            }
                        }
                        FeedSection.GENRES -> if (r.genres.isNotEmpty()) {
                            item(key = "genres-h", contentType = "heading") { SectionHeader("Genres") }
                            item(key = "genres") {
                                // Lines a little closer than the usual 48 dp a chip takes: there are many.
                                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
                                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        r.genres.forEach { g -> AssistChip(onClick = { onBrowse(BrowseKind.GENRE, g) }, label = { Text(g) }) }
                                    }
                                }
                            }
                        }
                        else -> {
                            val kind = section.browseKind
                            val list = r.rows[kind].orEmpty().let { if (kind == BrowseKind.TRENDING) withoutHero(it, hero) else it }
                            rail("$kind", kind.title, list, r.loading) { onBrowse(kind, null) }
                        }
                    }
                }
            }
        }
    }
}

/** AniList couldn't be reached; the rows are the ones of last time. */
@Composable
private fun SavedFeedNote(onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        QuietText("Couldn't refresh. These are from last time.", Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

/** What was searched for before, to search again at a tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentSearches(searches: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recent searches", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), maxLines = 2) {
            searches.forEach { q ->
                AssistChip(onClick = { onPick(q) }, label = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }
    }
}

/** The trending shows on the banners: the first ones that have a banner. */
internal fun heroShows(trending: List<Anime>): List<Anime> = trending.filter { it.bannerUrl != null }.take(6)

/** The trending row without the shows on the banners just above it, unless that leaves too few to be a row. */
internal fun withoutHero(trending: List<Anime>, hero: List<Anime>): List<Anime> {
    val onBanners = hero.map { it.id }.toSet()
    return trending.filter { it.id !in onBanners }.takeIf { it.size >= MIN_ROW } ?: trending
}

private const val MIN_ROW = 6

private val FeedSection.browseKind: BrowseKind
    get() = when (this) {
        FeedSection.SEASON -> BrowseKind.SEASON
        FeedSection.NEXT_SEASON -> BrowseKind.NEXT_SEASON
        FeedSection.TOP_RATED -> BrowseKind.TOP_RATED
        FeedSection.POPULAR -> BrowseKind.POPULAR
        else -> BrowseKind.TRENDING
    }

/** Show, hide and reorder the feed's rows, and pin genre rows. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FeedEditor(
    visible: Boolean,
    feed: FeedLayout,
    genres: List<String>,
    onChange: ((FeedLayout) -> FeedLayout) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    rowScroll: Boolean,
    onRowScroll: (Boolean) -> Unit,
) {
    SlideSheet(visible, onDismiss = onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Customize Discover", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onReset) { Text("Reset") }
                }
            }
            item { SwitchRow("Hide shows already in my library", feed.hideInLibrary) { v -> onChange { it.copy(hideInLibrary = v) } } }
            item {
                SwitchRow(
                    "Scroll rows sideways",
                    rowScroll,
                    hint = "Off: each row shows what fits, \"See all\" opens the rest, and sideways swipes always change tabs",
                    onChange = onRowScroll,
                )
            }
            item { SectionHeader("Rows", subtitle = "Tick to show; arrows to reorder") }
            itemsIndexed(feed.rows, key = { _, row -> row.key }) { i, row ->
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = row.visible, onCheckedChange = { onChange { it.toggle(row.key) } })
                    Text(
                        row.title + if (row.genre != null) " (genre)" else "",
                        modifier = Modifier.weight(1f),
                        color = if (row.visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HintIconButton(Icons.Filled.KeyboardArrowUp, "Move up", { onChange { it.move(row.key, -1) } }, enabled = i > 0)
                    HintIconButton(Icons.Filled.KeyboardArrowDown, "Move down", { onChange { it.move(row.key, 1) } }, enabled = i < feed.rows.lastIndex)
                    if (row.genre != null) {
                        HintIconButton(Icons.Filled.Close, "Remove", { onChange { it.removeGenre(row.genre!!) } })
                    }
                }
            }
            val unpinned = genres.filter { g -> feed.rows.none { it.genre == g } }
            if (unpinned.isNotEmpty()) {
                item { SectionHeader("Add a genre row") }
                item {
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        unpinned.forEach { g -> AssistChip(onClick = { onChange { it.addGenre(g) } }, label = { Text("+ $g") }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsGrid(state: DiscoverState, query: String, onOpen: (Int) -> Unit, onRetry: () -> Unit, padding: PaddingValues) {
    val s = state.search
    when {
        s.error != null -> MessageBox(s.error, actionLabel = "Retry", onAction = onRetry, icon = Icons.Filled.CloudOff, title = "Couldn't search")
        s.query == query.trim() && s.items.isEmpty() && !s.loading -> MessageBox(
            "Try part of the title, in English or Japanese.",
            icon = Icons.Filled.SearchOff,
            title = "Nothing found for \"${s.query}\"",
        )
        else -> Box {
            PosterGrid(
                PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + padding.calculateBottomPadding()),
                placeholders = if (s.loading && s.items.isEmpty()) SEARCH_PLACEHOLDERS else 0,
            ) {
                items(s.items, key = { it.id }) { anime ->
                    PosterCard(
                        anime,
                        state.titleLanguage,
                        onClick = { onOpen(anime.id) },
                        subtitle = metaLine(anime),
                        badge = state.statuses[anime.id]?.label,
                    )
                }
            }
            // The shows on the device are up; AniList's answer is still on its way.
            if (s.loading && s.items.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
    }
}

/** The hero's shape: 16:10 on a phone, no taller than [HERO_MAX_HEIGHT] or a share of the screen on wider ones, where it would fill the page. */
@Composable
private fun Modifier.heroSize(): Modifier = heroSize(heroHeight(HERO_MAX_HEIGHT))

private fun Modifier.heroSize(max: Dp): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = minOf(width * 10 / 16, max.roundToPx())
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}

private val HERO_MAX_HEIGHT = 320.dp
private const val SEARCH_PLACEHOLDERS = 18

/** Swipeable banners of what's trending, with title, genres and score over the artwork. */
@Composable
private fun HeroPager(items: List<Anime>, lang: TitleLanguage, onOpen: (Int) -> Unit, swipe: Boolean = true) {
    val pager = rememberPagerState { items.size }
    // Without swiping, the banners turn by themselves (and the dots pick one).
    if (!swipe && items.size > 1) {
        LaunchedEffect(pager, items.size) {
            while (true) {
                delay(HERO_TURN_MS)
                // In a job of its own: a dot tapped mid-turn cancels this scroll, which would end the loop for good.
                launch { pager.animateScrollToPage((pager.currentPage + 1) % items.size) }.join()
            }
        }
    }
    val scope = rememberCoroutineScope()
    Column {
        HorizontalPager(
            state = pager,
            userScrollEnabled = swipe,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.padding(top = 12.dp),
        ) { page ->
            val anime = items[page]
            Box(Modifier.heroSize().clip(MaterialTheme.shapes.large).clickable { onOpen(anime.id) }) {
                Artwork(anime.bannerUrl ?: anime.coverUrl, Modifier.fillMaxSize(), anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    // Over a picture: light in either theme.
                    Text("TRENDING", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                    Text(
                        anime.title.preferred(lang),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (listOf(metaLine(anime)) + anime.genres.take(3)).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
            repeat(items.size) { i ->
                Box(
                    Modifier.clip(CircleShape).clickable(enabled = !swipe, onClickLabel = "Show banner ${i + 1}") { scope.launch { pager.animateScrollToPage(i) } }
                        .padding(3.dp).size(width = if (i == pager.currentPage) 18.dp else 6.dp, height = 6.dp).clip(CircleShape).background(
                            if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                )
            }
        }
    }
}

private const val HERO_TURN_MS = 6_000L
