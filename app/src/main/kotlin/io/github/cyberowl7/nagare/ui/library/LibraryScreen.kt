package io.github.cyberowl7.nagare.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import io.github.cyberowl7.nagare.ui.components.AnimePoster
import io.github.cyberowl7.nagare.ui.components.MessageBox
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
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

private val statusTabs = listOf(
    ListStatus.CURRENT to "Watching",
    ListStatus.PLANNING to "Planning",
    ListStatus.COMPLETED to "Completed",
    ListStatus.PAUSED to "Paused",
    ListStatus.DROPPED to "Dropped",
    ListStatus.REPEATING to "Rewatching",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onOpen: (Int) -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Library") },
            actions = {
                if (state.account != null) {
                    IconButton(onClick = vm::syncNow) {
                        BadgedBox(badge = { if (state.pendingSync > 0) androidx.compose.material3.Badge { Text("${state.pendingSync}") } }) {
                            Icon(Icons.Filled.Sync, contentDescription = "Sync with AniList")
                        }
                    }
                } else {
                    Icon(Icons.Filled.CloudOff, contentDescription = "Not syncing", modifier = Modifier)
                }
            },
        )
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
            statusTabs.forEachIndexed { i, (status, label) ->
                val count = state.items.count { it.entry.status == status }
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(if (count > 0) "$label ($count)" else label) })
            }
        }
        val status = statusTabs[tab].first
        val items = state.items.filter { it.entry.status == status }
        if (items.isEmpty()) {
            MessageBox(
                if (state.account == null && state.items.isEmpty()) {
                    "Your list lives here. Watch something, or log in to AniList in Settings to bring your list over."
                } else {
                    "Nothing here yet"
                },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(items, key = { it.entry.anilistId }) { item ->
                    val anime = item.anime ?: return@items
                    val total = anime.episodes?.toString() ?: "?"
                    AnimePoster(anime, state.titleLanguage, onClick = { onOpen(anime.id) }, subtitle = "${item.entry.progress} / $total")
                }
            }
        }
    }
}
