package io.github.cyberowl7.nagare.ui.activity

import io.github.cyberowl7.nagare.ui.components.HintIconButton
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.cyberowl7.nagare.ui.components.relativeLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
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
import io.github.cyberowl7.nagare.core.model.attempt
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

/** Past airings, fetched only once the schedule is scrolled back to them. */
sealed interface PastAirings {
    data object NotLoaded : PastAirings
    data object Loading : PastAirings
    data object Failed : PastAirings
    data class Loaded(val airings: List<Airing>) : PastAirings
}

data class ScheduleState(
    val days: List<Pair<LocalDate, List<Airing>>> = emptyList(),
    val past: PastAirings = PastAirings.NotLoaded,
    val muted: Set<Int> = emptySet(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val relative: Boolean = false,
    val bottomUp: Boolean = true,
    val pastDays: Int = 7,
    val loaded: Boolean = false,
    /** The day the schedule starts on, with what already aired on it; null leaves today out (no own section). */
    val today: LocalDate? = null,
    val airedToday: List<Airing> = emptyList(),
)

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val activity: ActivityRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val past = MutableStateFlow<PastAirings>(PastAirings.NotLoaded)

    /** What aired earlier today: the schedule starts with today, not with the next airing. */
    private val airedToday = MutableStateFlow<List<Airing>>(emptyList())

    val state: StateFlow<ScheduleState> = combine(activity.feed, settings.mutedAlerts, settings.settings, past, airedToday) { feed, muted, s, past, aired ->
        val airings = feed.upcoming.flatMap { up -> project(up.anime, up.episode, up.airingAtEpochSec) }
        ScheduleState(
            days = byDay(airings), past = past, muted = muted, titleLanguage = s.titleLanguage,
            relative = s.scheduleRelative, bottomUp = s.scheduleBottomUp, pastDays = s.schedulePastDays, loaded = true,
            today = LocalDate.now(), airedToday = aired,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleState())

    init {
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toEpochSecond()
            airedToday.value = attempt {
                activity.airedSince(startOfDay).map { Airing(it.anime, it.episode, it.airingAtSec, expected = false) }
            }.getOrDefault(emptyList())
        }
    }

    /** Fetches the past airings once (again after a failure, when asked). */
    fun loadPast() {
        if (past.value == PastAirings.Loading || past.value is PastAirings.Loaded) return
        past.value = PastAirings.Loading
        viewModelScope.launch {
            past.value = attempt {
                val days = settings.current().schedulePastDays
                PastAirings.Loaded(activity.pastAirings(days).map { Airing(it.anime, it.episode, it.airingAtSec, expected = false) })
            }.getOrElse { PastAirings.Failed }
        }
    }

    fun toggleMuted(id: Int) = viewModelScope.launch { settings.setAlertsMuted(id, id !in state.value.muted) }

    internal companion object {
        const val WEEK_SEC = 7 * 86_400L

        fun byDay(airings: List<Airing>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Airing>>> =
            airings.sortedBy { it.atEpochSec }.groupBy { Instant.ofEpochSecond(it.atEpochSec).atZone(zone).toLocalDate() }.toList()

        /** The announced episode plus the following ones for the next two weeks, assuming a weekly slot. */
        fun project(anime: Anime, episode: Int, atSec: Long): List<Airing> =
            (0..2).map { k -> Airing(anime, episode + k, atSec + k * WEEK_SEC, expected = k > 0) }
                .filter { a -> anime.episodes?.let { a.episode <= it } ?: (a.episode == episode) }
                .filter { it.atEpochSec - atSec < 15 * 86_400L }
    }
}

/** A line of the schedule list. */
internal sealed interface ScheduleRow {
    val key: String

    data class Day(val day: LocalDate, val past: Boolean) : ScheduleRow {
        override val key = (if (past) "pd" else "d") + day
    }
    data class Item(val airing: Airing, val past: Boolean) : ScheduleRow {
        override val key = (if (past) "p" else "a") + "${airing.anime.id}-${airing.episode}"
    }
    /** Where past airings load, or a note on them once loaded. */
    data object Past : ScheduleRow {
        override val key = "past"
    }
    /** Between past and upcoming airings. */
    data object Now : ScheduleRow {
        override val key = "now"
    }
    /** Under today's heading when nothing airs today at all. */
    data object NothingToday : ScheduleRow {
        override val key = "nothing-today"
    }
}

/**
 * The schedule's lines oldest first; the list shows them top down, or bottom up (reversed layout, so the closest
 * airing sits at the bottom and later ones above it). A day's heading always sits above its airings: before them top
 * down, after them bottom up. Returns the lines and the index of the closest upcoming one, where the list starts.
 */
internal fun scheduleRows(state: ScheduleState, zone: ZoneId = ZoneId.systemDefault()): Pair<List<ScheduleRow>, Int> {
    val rows = mutableListOf<ScheduleRow>()
    fun addDay(day: LocalDate, items: List<ScheduleRow>, past: Boolean) {
        if (state.bottomUp) {
            rows += items
            rows += ScheduleRow.Day(day, past)
        } else {
            rows += ScheduleRow.Day(day, past)
            rows += items
        }
    }
    fun addDays(days: List<Pair<LocalDate, List<Airing>>>, past: Boolean) = days.forEach { (day, airings) ->
        addDay(day, airings.map { ScheduleRow.Item(it, past) }, past)
    }
    fun dayOf(a: Airing) = Instant.ofEpochSecond(a.atEpochSec).atZone(zone).toLocalDate()
    val today = state.today
    val loadedPast = (state.past as? PastAirings.Loaded)?.airings
    if (state.pastDays > 0) rows += ScheduleRow.Past
    if (loadedPast != null) {
        // Today's releases are under today, with the rest of today.
        addDays(ScheduleViewModel.byDay(loadedPast.filter { today == null || dayOf(it) < today }, zone), past = true)
        if (today == null) rows += ScheduleRow.Now
    }
    val start = rows.size
    if (today == null) {
        addDays(state.days, past = false)
    } else {
        // Today always comes first, with what already aired on it, even when the next airing is days away.
        // Read when the screen opened: past midnight, what it found aired yesterday, not today.
        val aired = (state.airedToday + loadedPast.orEmpty()).filter { dayOf(it) == today }
            .distinctBy { it.anime.id to it.episode }.sortedBy { it.atEpochSec }
        val later = state.days.filter { it.first == today }.flatMap { it.second }
            .filter { a -> aired.none { it.anime.id == a.anime.id && it.episode == a.episode } }
        val todayRows = buildList {
            aired.forEach { add(ScheduleRow.Item(it, past = true)) }
            if (aired.isNotEmpty() && later.isNotEmpty()) add(ScheduleRow.Now)
            later.forEach { add(ScheduleRow.Item(it, past = false)) }
            if (isEmpty()) add(ScheduleRow.NothingToday)
        }
        addDay(today, todayRows, past = false)
        addDays(state.days.filter { it.first > today }, past = false)
    }
    return rows to start.coerceAtMost((rows.size - 1).coerceAtLeast(0))
}

/**
 * What airs when, over the next two weeks, for shows in the library; scrolled back, what aired over the past days
 * (Settings → Schedule). It opens on the closest airing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(onOpen: (Int) -> Unit, onBack: () -> Unit, vm: ScheduleViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Schedule") },
            navigationIcon = { HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack) },
        )
        if (!state.loaded) return@Column
        val pastEmpty = state.pastDays <= 0 || (state.past as? PastAirings.Loaded)?.airings?.isEmpty() == true
        if (state.days.isEmpty() && state.airedToday.isEmpty() && pastEmpty) {
            MessageBox("Nothing scheduled. Airing shows you're watching or planning show up here.")
            return@Column
        }
        var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
        if (state.relative) LaunchedEffect(Unit) {
            while (true) {
                delay(30_000)
                nowSec = System.currentTimeMillis() / 1000
            }
        }
        // A new list when the direction changes, so it opens on the closest airing again.
        key(state.bottomUp) {
            ScheduleList(state, nowSec, onLoadPast = vm::loadPast, onOpen = onOpen, onToggleMuted = { vm.toggleMuted(it) })
        }
    }
}

/** The schedule's lines ([scheduleRows]), opening on the closest airing. */
@Composable
internal fun ScheduleList(
    state: ScheduleState,
    nowSec: Long,
    onLoadPast: () -> Unit,
    onOpen: (Int) -> Unit,
    onToggleMuted: (Int) -> Unit,
) {
    val (rows, start) = remember(state) { scheduleRows(state) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    // Past airings load when their row comes into view: not while it only sits in the content padding next to the
    // closest airing, where the list opens.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == ScheduleRow.Past.key && it.offset + it.size > 0 } }
            .filter { it }
            .collect { onLoadPast() }
    }
    // When they load, show the most recent one at the edge that was scrolled to, next to the upcoming ones. Only then:
    // a list that comes back with them already loaded (from a show, or turned around) stays where it was.
    val pastAtStart = remember { state.past is PastAirings.Loaded }
    val loadedPast = state.past is PastAirings.Loaded
    LaunchedEffect(loadedPast) {
        if (loadedPast && !pastAtStart) {
            rows.indexOfLast { it is ScheduleRow.Item && it.past }.takeIf { it >= 0 }?.let { list.scrollToItem(it) }
        }
    }
    LazyColumn(
        state = list,
        reverseLayout = state.bottomUp,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        items(rows.size, key = { rows[it].key }) { i ->
            when (val row = rows[i]) {
                is ScheduleRow.Day -> DayHeading(row.day)
                is ScheduleRow.Item -> AiringRow(
                    row.airing,
                    past = row.past,
                    relative = state.relative,
                    nowSec = nowSec,
                    lang = state.titleLanguage,
                    muted = row.airing.anime.id in state.muted,
                    onOpen = { onOpen(row.airing.anime.id) },
                    onToggleMuted = { onToggleMuted(row.airing.anime.id) },
                )
                ScheduleRow.Past -> PastRow(state.past, state.pastDays, onLoadPast)
                ScheduleRow.Now -> NowDivider()
                ScheduleRow.NothingToday -> Text(
                    "Nothing airs today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DayHeading(day: LocalDate) {
    val formats = LocalFormats.current
    Text(
        formats.day(day).let { label -> formats.date(day).let { date -> if (label == date) date else "$label · $date" } },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PastRow(past: PastAirings, days: Int, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        when (past) {
            PastAirings.NotLoaded, PastAirings.Loading -> CircularProgressIndicator()
            PastAirings.Failed -> TextButton(onClick = onRetry) { Text("Couldn't load earlier releases. Retry") }
            is PastAirings.Loaded -> Text(
                if (past.airings.isEmpty()) "Nothing aired in the last ${dayCount(days)}" else "Releases of the last ${dayCount(days)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun dayCount(days: Int) = if (days == 1) "day" else "$days days"

@Composable
private fun NowDivider() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Text("Now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp))
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun AiringRow(
    a: Airing,
    past: Boolean,
    relative: Boolean,
    nowSec: Long,
    lang: TitleLanguage,
    muted: Boolean,
    onOpen: () -> Unit,
    onToggleMuted: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            LocalFormats.current.time(a.atEpochSec * 1000),
            style = MaterialTheme.typography.titleSmall,
            color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(72.dp),
        )
        Artwork(
            a.anime.coverUrl,
            Modifier.width(40.dp).height(56.dp).clip(MaterialTheme.shapes.small),
            a.anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.anime.title.preferred(lang), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    "Episode ${a.episode}",
                    "expected".takeIf { a.expected },
                    relativeLabel(a.atEpochSec, nowSec).takeIf { relative },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Alerts are about what's still to come.
        if (!past) {
            // No hold-for-name hint: one per airing in a long list costs more than it tells.
            IconButton(onClick = onToggleMuted) {
                Icon(
                    if (muted) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
                    contentDescription = if (muted) "Alerts off" else "Alerts on",
                    tint = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
