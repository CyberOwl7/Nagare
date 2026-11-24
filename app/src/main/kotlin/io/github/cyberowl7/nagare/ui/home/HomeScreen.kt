package io.github.cyberowl7.nagare.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.data.repo.AddonRepository
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.data.repo.ContinueItem
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.components.InfoCard
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.PosterRow
import io.github.cyberowl7.nagare.ui.components.SectionTitle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Catalog(
    val trending: List<Anime> = emptyList(),
    val season: List<Anime> = emptyList(),
    val popular: List<Anime> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

data class HomeState(
    val catalog: Catalog = Catalog(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val hasAddons: Boolean = true,
    val needsReauth: Boolean = false,
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalogRepo: CatalogRepository,
    library: LibraryRepository,
    addons: AddonRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val catalog = MutableStateFlow(Catalog())

    val state: StateFlow<HomeState> = combine(
        catalog,
        library.continueWatching,
        addons.addons.map { it.isNotEmpty() },
        accounts.account.map { it?.needsReauth == true },
        settings.settings.map { it.titleLanguage },
    ) { c, cw, hasAddons, reauth, lang -> HomeState(c, cw, hasAddons, reauth, lang) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    init {
        refresh()
    }

    fun refresh() {
        catalog.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                // coroutineScope: a failed request is rethrown here and caught below. A bare async in launch would
                // also cancel the launch and crash the app (offline, AniList down).
                catalog.value = coroutineScope {
                    val trending = async { catalogRepo.trending() }
                    val season = async { catalogRepo.currentSeason() }
                    val popular = async { catalogRepo.popular() }
                    Catalog(trending.await().items, season.await().items, popular.await().items, loading = false)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                catalog.update { it.copy(loading = false, error = e.message ?: "Couldn't reach AniList") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpen: (Int, Int?) -> Unit,
    onAddSources: () -> Unit,
    onOpenSettings: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Nagare") })
        PullToRefreshBox(isRefreshing = state.catalog.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (!state.hasAddons) {
                    item {
                        InfoCard(
                            "Add a stream source",
                            "Nagare finds streams through Stremio addons you choose. Paste an addon's manifest URL to start watching.",
                            "Add source",
                            onAddSources,
                        )
                    }
                }
                if (state.needsReauth) {
                    item {
                        InfoCard("AniList needs you to log in again", "Progress is saved and will sync after you log in.", "Settings", onOpenSettings)
                    }
                }
                if (state.continueWatching.isNotEmpty()) {
                    item { SectionTitle("Continue watching") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.continueWatching, key = { it.anime.id }) { item ->
                                ContinueCard(item, state.titleLanguage) { onOpen(item.anime.id, item.episode) }
                            }
                        }
                    }
                }
                val c = state.catalog
                if (c.error != null && c.trending.isEmpty()) {
                    item { MessageBox(c.error, Modifier.padding(top = 48.dp), "Retry", vm::refresh) }
                }
                if (c.trending.isNotEmpty()) {
                    item { SectionTitle("Trending now") }
                    item { PosterRow(c.trending, state.titleLanguage) { onOpen(it.id, null) } }
                }
                if (c.season.isNotEmpty()) {
                    item { SectionTitle("This season") }
                    item { PosterRow(c.season, state.titleLanguage) { onOpen(it.id, null) } }
                }
                if (c.popular.isNotEmpty()) {
                    item { SectionTitle("All-time popular") }
                    item { PosterRow(c.popular, state.titleLanguage) { onOpen(it.id, null) } }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(item: ContinueItem, lang: TitleLanguage, onClick: () -> Unit) {
    Column(Modifier.width(220.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
            AsyncImage(
                model = item.anime.bannerUrl ?: item.anime.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                if (item.progress != null) "Resume ep ${item.episode}" else "Episode ${item.episode}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
            item.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p.fraction },
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                )
            }
        }
        Text(
            item.anime.title.preferred(lang),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
