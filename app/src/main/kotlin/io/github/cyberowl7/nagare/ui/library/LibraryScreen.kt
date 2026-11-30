package io.github.cyberowl7.nagare.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.cyberowl7.nagare.ui.components.LocalUiDims
import io.github.cyberowl7.nagare.ui.components.PosterCard
import io.github.cyberowl7.nagare.ui.components.label
import kotlinx.coroutines.flow.SharingStarted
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
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    library: LibraryRepository,
    sync: SyncRepository,
    accounts: AccountRepository,
    settings: SettingsRepository,
    private val syncRequester: SyncRequester,
) : ViewModel() {
    val state: StateFlow<LibraryState> = combine(library.library, sync.pendingCount, accounts.account, settings.settings) { items, pending, account, s ->
        LibraryState(items, pending, account, s.titleLanguage)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    fun syncNow() = syncRequester.requestSync()
}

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

/** How many shows a list holds, for its name in the header ("Watching 12"). */
@Composable
fun libraryCounts(vm: LibraryViewModel = hiltViewModel()): Map<ListStatus, Int> {
    val state by vm.state.collectAsStateWithLifecycle()
    return remember(state.items) { state.items.groupingBy { it.entry.status }.eachCount() }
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
    vm: LibraryViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    StatusPage(state, page, sort, onOpen, onDiscover, onOpenAniList, contentPadding)
}

@Composable
private fun StatusPage(
    state: LibraryState,
    page: Int,
    sort: LibrarySort,
    onOpen: (Int) -> Unit,
    onDiscover: () -> Unit,
    onOpenAniList: () -> Unit,
    contentPadding: PaddingValues,
) {
    val status = libraryStatuses[page]
    val items = remember(state.items, status, sort, state.titleLanguage) {
        val list = state.items.filter { it.entry.status == status && it.anime != null }
        when (sort) {
            LibrarySort.UPDATED -> list.sortedByDescending { it.entry.updatedAt }
            LibrarySort.TITLE -> list.map { it.anime!!.title.preferred(state.titleLanguage).lowercase() to it }
                .sortedBy { it.first }.map { it.second }
            LibrarySort.SCORE -> list.sortedByDescending { it.entry.score ?: it.anime!!.averageScore?.div(10.0) ?: 0.0 }
            LibrarySort.AIRING -> list.sortedBy { it.anime!!.nextAiringAtEpochSec ?: Long.MAX_VALUE }
        }
    }
    if (items.isEmpty()) {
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
