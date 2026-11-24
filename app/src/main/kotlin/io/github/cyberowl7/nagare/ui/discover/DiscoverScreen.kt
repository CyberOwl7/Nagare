package io.github.cyberowl7.nagare.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.DiscoverRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.data.repo.Suggestion
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimePage
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.TabHeader
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.PlaceholderRail
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.PosterRail
import io.github.cyberowl7.nagare.ui.components.SectionHeader
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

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
    val suggestions: List<Suggestion> = emptyList(),
    val genres: List<String> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

data class SearchResults(val loading: Boolean = false, val items: List<Anime> = emptyList(), val error: String? = null)

data class DiscoverState(
    val rows: DiscoverRows = DiscoverRows(),
    val query: String = "",
    val search: SearchResults = SearchResults(),
    val inLibrary: Set<Int> = emptySet(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val discover: DiscoverRepository,
    private val library: LibraryRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val rows = MutableStateFlow(DiscoverRows())
    private val query = MutableStateFlow("")
    private val search = MutableStateFlow(SearchResults())

    val state: StateFlow<DiscoverState> = combine(
        rows,
        query,
        search,
        library.library.map { items -> items.map { it.entry.anilistId }.toSet() },
        settings.settings.map { it.titleLanguage },
    ) { r, q, s, ids, lang -> DiscoverState(r, q, s, ids, lang) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverState())

    init {
        refresh()
        viewModelScope.launch {
            query.debounce(350).map { it.trim() }.distinctUntilChanged().collectLatest { q ->
                if (q.length < 2) {
                    search.value = SearchResults()
                    return@collectLatest
                }
                search.value = SearchResults(loading = true)
                search.value = try {
                    SearchResults(items = catalog.search(q).items)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    SearchResults(error = e.message ?: "Search failed")
                }
            }
        }
    }

    fun setQuery(q: String) {
        query.value = q
    }

    fun refresh() {
        rows.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                // coroutineScope: one failing request is caught below instead of cancelling (and crashing) the launch.
                val loaded = coroutineScope {
                    val kinds = BrowseKind.entries.filter { it != BrowseKind.GENRE }
                        .associateWith { kind -> async { kind.load(catalog, 1, null).items } }
                    val genres = async { runCatching { catalog.genres() }.getOrDefault(emptyList()) }
                    DiscoverRows(kinds.mapValues { it.value.await() }, emptyList(), genres.await(), loading = false)
                }
                rows.value = loaded
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                rows.update { it.copy(loading = false, error = e.message ?: "Couldn't reach AniList") }
            }
            // Suggestions come second: they need the library and are a separate, optional request.
            try {
                val items = library.library.first()
                rows.update { it.copy(suggestions = discover.suggestions(items)) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }
        }
    }
}

@Composable
fun DiscoverScreen(
    onOpen: (Int) -> Unit,
    onBrowse: (BrowseKind, String?) -> Unit,
    onOpenSettings: () -> Unit,
    vm: DiscoverViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TabHeader("Discover", onOpenSettings)
        SearchField(state.query, vm::setQuery)
        if (state.query.isNotBlank()) {
            SearchResultsGrid(state, onOpen)
            return@Column
        }
        val r = state.rows
        // "Not yet in the library": rows leave out what's already there.
        fun fresh(list: List<Anime>?) = list.orEmpty().filter { it.id !in state.inLibrary }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (r.error != null && r.rows.isEmpty()) {
                item { MessageBox(r.error, Modifier.padding(top = 48.dp), "Retry", vm::refresh) }
            }
            // The hero and "For you" load after the rows below them. Their slots always exist, so the list stays
            // anchored at the top instead of keeping the first row in view and hiding them above it.
            val hero = fresh(r.rows[BrowseKind.TRENDING]).filter { it.bannerUrl != null }.take(6)
            item(key = "hero") {
                when {
                    hero.isNotEmpty() -> HeroPager(hero, state.titleLanguage, onOpen)
                    // Same size as the hero, so the list anchors on this slot from the first frame.
                    r.loading -> Box(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().aspectRatio(16f / 10f)
                            .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
            }
            item(key = "for-you") {
                if (r.suggestions.isNotEmpty()) {
                    Column {
                        SectionHeader("For you", subtitle = "Based on what you've watched")
                        PosterRail(r.suggestions.map { it.anime }, state.titleLanguage, { onOpen(it.id) }) { anime ->
                            r.suggestions.firstOrNull { it.anime.id == anime.id }?.let { "Like ${it.because.title.preferred(state.titleLanguage)}" }
                        }
                    }
                }
            }
            for (kind in listOf(BrowseKind.TRENDING, BrowseKind.SEASON, BrowseKind.NEXT_SEASON, BrowseKind.TOP_RATED, BrowseKind.POPULAR)) {
                val list = fresh(r.rows[kind])
                if (r.loading && list.isEmpty()) {
                    item(key = "h$kind") { SectionHeader(kind.title) }
                    item(key = "p$kind") { PlaceholderRail() }
                } else if (list.isNotEmpty()) {
                    item(key = "h$kind") { SectionHeader(kind.title, action = "See all", onAction = { onBrowse(kind, null) }) }
                    item(key = "r$kind") { PosterRail(list, state.titleLanguage, { onOpen(it.id) }, subtitle = ::metaLine) }
                }
            }
            if (r.genres.isNotEmpty()) {
                item { SectionHeader("Genres") }
                item {
                    FlowRow(
                        Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        r.genres.forEach { g -> AssistChip(onClick = { onBrowse(BrowseKind.GENRE, g) }, label = { Text(g) }) }
                    }
                }
            }
        }
    }
}

/** "2024 · TV · ★ 86" */
fun metaLine(anime: Anime): String = listOfNotNull(
    anime.seasonYear?.toString(),
    anime.format.name.replace('_', ' ').takeIf { anime.format.name != "UNKNOWN" },
    anime.averageScore?.let { "★ $it" },
).joinToString(" · ")

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Search anime") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun SearchResultsGrid(state: DiscoverState, onOpen: (Int) -> Unit) {
    val s = state.search
    when {
        s.loading && s.items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 16.dp)) { PlaceholderRail() }
        s.error != null -> MessageBox(s.error)
        state.query.trim().length >= 2 && s.items.isEmpty() && !s.loading -> MessageBox("Nothing found for \"${state.query.trim()}\"")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(112.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(s.items, key = { it.id }) { anime ->
                PosterCard(
                    anime,
                    state.titleLanguage,
                    onClick = { onOpen(anime.id) },
                    subtitle = metaLine(anime),
                    badge = if (anime.id in state.inLibrary) "In library" else null,
                )
            }
        }
    }
}

/** Swipeable banners of what's trending, with title, genres and score over the artwork. */
@Composable
private fun HeroPager(items: List<Anime>, lang: TitleLanguage, onOpen: (Int) -> Unit) {
    val pager = rememberPagerState { items.size }
    Column {
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.padding(top = 12.dp),
        ) { page ->
            val anime = items[page]
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(MaterialTheme.shapes.large).clickable { onOpen(anime.id) }) {
                Artwork(anime.bannerUrl ?: anime.coverUrl, Modifier.fillMaxSize(), anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    Text(
                        "TRENDING",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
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
                    Modifier.padding(3.dp).size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape).background(
                        if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
                )
            }
        }
    }
}
