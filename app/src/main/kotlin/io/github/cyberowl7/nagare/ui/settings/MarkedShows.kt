package io.github.cyberowl7.nagare.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.ShowFlag
import io.github.cyberowl7.nagare.core.data.ShowFlags
import io.github.cyberowl7.nagare.core.data.repo.CatalogRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SheetTitle
import io.github.cyberowl7.nagare.ui.components.ShowRow
import io.github.cyberowl7.nagare.ui.components.SlideSheet
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** A show the user hid or ignored; its [anime] is null until its name is known. */
data class MarkedShow(val id: Int, val title: String, val anime: Anime?, val hidden: Boolean, val ignored: Boolean) {
    val where: String
        get() = listOfNotNull("Hidden from Discover".takeIf { hidden }, "Ignored in Activity".takeIf { ignored }).joinToString(" · ")
}

/** Hidden and ignored shows: nothing else lists them, so nothing else can bring them back. */
@HiltViewModel
class MarkedShowsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val named = settings.showFlags.map { it.hidden + it.ignored }.distinctUntilChanged().transformLatest { ids ->
        suspend fun known() = ids.mapNotNull { catalog.cached(it) }.associateBy { it.id }
        val known = known()
        emit(known)
        // One hidden on Discover was never opened, so its name may not be on the device.
        val missing = ids - known.keys
        if (missing.isNotEmpty()) {
            attempt { catalog.refreshAll(missing, force = true) }
            emit(known())
        }
    }

    val shows: StateFlow<List<MarkedShow>> = combine(
        settings.showFlags,
        named,
        settings.settings.map { it.titleLanguage }.distinctUntilChanged(),
    ) { flags, known, lang -> flags.marked { id -> known[id]?.let { it to it.title.preferred(lang) } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun bringBack(id: Int) {
        viewModelScope.launch {
            settings.setShowFlag(ShowFlag.HIDDEN, listOf(id), on = false)
            settings.setShowFlag(ShowFlag.IGNORED, listOf(id), on = false)
        }
    }
}

/** The hidden and ignored shows by title, each once; [named] gives a show and its title, when they're known. */
internal fun ShowFlags.marked(named: (id: Int) -> Pair<Anime, String>?): List<MarkedShow> = (hidden + ignored).map { id ->
    val (anime, title) = named(id) ?: (null to "Show $id")
    MarkedShow(id, title, anime, hidden = id in hidden, ignored = id in ignored)
}.sortedBy { it.title.lowercase() }

/** How many shows are hidden or ignored; tapping it lists them, each with a way back. */
@Composable
internal fun MarkedShowsRow(vm: MarkedShowsViewModel = hiltViewModel()) {
    val shows by vm.shows.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    LinkRow("Hidden and ignored shows", markedHint(shows), onClick = { open = true })
    SlideSheet(open, onDismiss = { open = false }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SheetTitle("Hidden and ignored shows") }
            if (shows.isEmpty()) {
                item { QuietText("None. Hide or ignore a show from \"More actions\" on its page.", Modifier.padding(horizontal = 24.dp)) }
            }
            items(shows, key = { it.id }) { show ->
                ShowRow(show.anime, show.title, button = { TextButton(onClick = { vm.bringBack(show.id) }) { Text("Bring back") } }) {
                    QuietText(show.where)
                }
            }
        }
    }
}

internal fun markedHint(shows: List<MarkedShow>): String {
    val hidden = shows.count { it.hidden }
    val ignored = shows.count { it.ignored }
    return listOfNotNull("$hidden hidden".takeIf { hidden > 0 }, "$ignored ignored".takeIf { ignored > 0 }).joinToString(", ").ifEmpty { "None" }
}
