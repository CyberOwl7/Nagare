package io.github.cyberowl7.nagare.ui.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** One airing on the schedule; [expected] when projected from the weekly rhythm rather than announced. */
data class Airing(val anime: Anime, val episode: Int, val atEpochSec: Long, val expected: Boolean)

data class ScheduleState(
    val days: List<Pair<LocalDate, List<Airing>>> = emptyList(),
    val muted: Set<Int> = emptySet(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val loaded: Boolean = false,
)

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    activity: ActivityRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state: StateFlow<ScheduleState> = combine(activity.feed, settings.mutedAlerts, settings.settings) { feed, muted, s ->
        val zone = ZoneId.systemDefault()
        val airings = feed.upcoming.flatMap { up -> project(up.anime, up.episode, up.airingAtEpochSec) }
        val days = airings.sortedBy { it.atEpochSec }
            .groupBy { Instant.ofEpochSecond(it.atEpochSec).atZone(zone).toLocalDate() }
            .toList()
        ScheduleState(days, muted, s.titleLanguage, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleState())

    fun toggleMuted(id: Int) = viewModelScope.launch { settings.setAlertsMuted(id, id !in state.value.muted) }

    private companion object {
        const val WEEK_SEC = 7 * 86_400L

        /** The announced episode plus the following ones for the next two weeks, assuming a weekly slot. */
        fun project(anime: Anime, episode: Int, atSec: Long): List<Airing> =
            (0..2).map { k -> Airing(anime, episode + k, atSec + k * WEEK_SEC, expected = k > 0) }
                .filter { a -> anime.episodes?.let { a.episode <= it } ?: (a.episode == episode) }
                .filter { it.atEpochSec - atSec < 15 * 86_400L }
    }
}

/** What airs when, over the next two weeks, for shows in the library. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(onOpen: (Int) -> Unit, onBack: () -> Unit, vm: ScheduleViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val formats = LocalFormats.current
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Schedule") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
        )
        if (state.loaded && state.days.isEmpty()) {
            MessageBox("Nothing scheduled. Airing shows you're watching or planning show up here.")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            state.days.forEach { (day, airings) ->
                item(key = "d$day") {
                    Text(
                        formats.day(day).let { label -> formats.date(day).let { date -> if (label == date) date else "$label · $date" } },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(airings, key = { "a${it.anime.id}-${it.episode}" }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(a.anime.id) }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            formats.time(a.atEpochSec * 1000),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.width(72.dp),
                        )
                        Artwork(
                            a.anime.coverUrl,
                            Modifier.width(40.dp).height(56.dp).clip(MaterialTheme.shapes.small),
                            a.anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(a.anime.title.preferred(state.titleLanguage), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Episode ${a.episode}" + if (a.expected) " · expected" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val muted = a.anime.id in state.muted
                        IconButton(onClick = { vm.toggleMuted(a.anime.id) }) {
                            Icon(
                                if (muted) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
                                contentDescription = if (muted) "Alerts off" else "Alerts on",
                                tint = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}
