package io.github.cyberowl7.nagare.ui.discover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.BrowseRoute
import io.github.cyberowl7.nagare.ui.components.LoadError
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.PosterGrid
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.metaLine
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseState(
    val title: String = "",
    val items: List<Anime> = emptyList(),
    val loading: Boolean = true,
    val hasMore: Boolean = true,
    val error: String? = null,
    /** Which list each library show is on, for the badges. */
    val statuses: Map<Int, ListStatus> = emptyMap(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    /** Shows fetched so far, hidden ones included: what paging counts (a page of only hidden shows still moves on). */
    val fetched: Int = 0,
)

/** Hidden shows stay out of "See all" too, as on Discover. */
internal fun BrowseState.withoutHidden(hidden: Set<Int>) = copy(items = items.filter { it.id !in hidden }, fetched = items.size)

@HiltViewModel
class BrowseViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val catalog: CatalogRepository,
    library: LibraryRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val route = handle.toRoute<BrowseRoute>()
    private val kind = BrowseKind.valueOf(route.kind)
    private val page = MutableStateFlow(BrowseState(title = if (kind == BrowseKind.GENRE) route.genre.orEmpty() else kind.title))
    private var nextPage = 1
    private var loading: Job? = null

    val state: StateFlow<BrowseState> = combine(
        page,
        library.statuses,
        settings.settings.map { it.titleLanguage }.distinctUntilChanged(),
        // Only a change to the hidden set re-filters the list (not one to the other flags).
        settings.showFlags.map { it.hidden }.distinctUntilChanged(),
    ) { p, statuses, lang, hidden -> p.withoutHidden(hidden).copy(statuses = statuses, titleLanguage = lang) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), page.value)

    init {
        loadMore()
    }

    fun loadMore() {
        if (!page.value.hasMore || loading?.isActive == true) return
        page.update { it.copy(loading = true, error = null) }
        loading = viewModelScope.launch {
            attempt {
                val result = kind.load(catalog, nextPage, route.genre)
                nextPage++
                page.update { s -> s.copy(items = (s.items + result.items).distinctBy { it.id }, loading = false, hasMore = result.hasNextPage) }
            }.onFailure { e -> page.update { it.copy(loading = false, error = e.message ?: "Couldn't reach AniList") } }
        }
    }
}

@Composable
fun BrowseScreen(onOpen: (Int) -> Unit, onBack: () -> Unit, vm: BrowseViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    // Load the next page when the last rows come into view.
    val nearEnd by remember {
        derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= grid.layoutInfo.totalItemsCount - NEXT_PAGE } ?: false }
    }
    // Also when a page arrived and the end is still in view (a short page, a tall screen).
    LaunchedEffect(nearEnd, state.fetched) { if (nearEnd && state.error == null) vm.loadMore() }
    Column(Modifier.fillMaxSize()) {
        ScreenBar(state.title, onBack)
        when {
            state.items.isEmpty() && state.error != null -> LoadError(state.error!!, vm::loadMore)
            else -> PosterGrid(
                PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                state = grid,
                placeholders = if (!state.loading) 0 else if (state.items.isEmpty()) FULL_PAGE else NEXT_PAGE,
            ) {
                items(state.items, key = { it.id }) { anime ->
                    PosterCard(
                        anime,
                        state.titleLanguage,
                        onClick = { onOpen(anime.id) },
                        subtitle = metaLine(anime),
                        badge = state.statuses[anime.id]?.label,
                    )
                }
                // A later page failed (offline, rate-limited): say so, instead of the list just ending.
                state.error?.let { error ->
                    item(span = { GridItemSpan(maxLineSpan) }) { MessageBox(error, actionLabel = "Retry", onAction = vm::loadMore) }
                }
            }
        }
    }
}

/** Placeholders shown while the first page loads, and at the end of the list while the next one does. */
private const val FULL_PAGE = 18
private const val NEXT_PAGE = 6
