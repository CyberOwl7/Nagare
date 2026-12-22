package io.github.cyberowl7.nagare.ui.activity

import io.github.cyberowl7.nagare.ui.components.HintIconButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.github.cyberowl7.nagare.ui.components.ListHeading
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.abs

/** One airing on the schedule; [expected] when projected from the weekly rhythm rather than announced. */
data class Airing(val anime: Anime, val episode: Int, val atEpochSec: Long, val expected: Boolean)

/** Past airings, fetched only once the schedule is scrolled back to them. */
sealed interface PastAirings {
    data object NotLoaded : PastAirings
    data object Loading : PastAirings
    data object Failed : PastAirings
    data class Loaded(val airings: List<Airing>) : PastAirings
}

/** Every show's airings from the start of today, for "all shows": fetched when it's turned on. */
sealed interface AllAirings {
    data object Loading : AllAirings
    data object Failed : AllAirings
    data class Loaded(val airings: List<Airing>) : AllAirings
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
    /** Every airing show, not only the ones on the user's lists; then [onList] holds the ones that are. */
    val allShows: Boolean = false,
    /** The shows on the user's lists, when [allShows]; null when every airing listed is one. */
    val onList: Set<Int>? = null,
    /** All shows: still fetching ([AllAirings.Loading]) or failed; null once there or when showing only the lists. */
    val fetch: AllAirings? = null,
)

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val activity: ActivityRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val pastMine = MutableStateFlow<PastAirings>(PastAirings.NotLoaded)
    private val pastAll = MutableStateFlow<PastAirings>(PastAirings.NotLoaded)

    /** What aired earlier today: the schedule starts with today, not with the next airing. */
    private val airedToday = MutableStateFlow<List<Airing>>(emptyList())

    /** Every show's airings, once "all shows" has been turned on; null before. */
    private val all = MutableStateFlow<AllAirings?>(null)

    private data class Fetched(val pastMine: PastAirings, val pastAll: PastAirings, val airedToday: List<Airing>, val all: AllAirings?)

    private val fetched = combine(pastMine, pastAll, airedToday, all) { a, b, c, d -> Fetched(a, b, c, d) }

    val state: StateFlow<ScheduleState> = combine(activity.feed, settings.mutedAlerts, settings.settings, fetched) { feed, muted, s, f ->
        val base = ScheduleState(
            muted = muted, titleLanguage = s.titleLanguage, relative = s.scheduleRelative, bottomUp = s.scheduleBottomUp,
            pastDays = s.schedulePastDays, loaded = true, today = LocalDate.now(),
        )
        if (!s.scheduleAllShows) {
            val airings = feed.upcoming.flatMap { up -> project(up.anime, up.episode, up.airingAtEpochSec) }
            base.copy(days = byDay(airings), past = f.pastMine, airedToday = f.airedToday)
        } else {
            val onList = feed.upcoming.mapTo(HashSet()) { it.anime.id }
            when (val fetch = f.all) {
                is AllAirings.Loaded -> {
                    val nowSec = System.currentTimeMillis() / 1000
                    val (aired, upcoming) = fetch.airings.partition { it.atEpochSec <= nowSec }
                    base.copy(days = byDay(upcoming), past = f.pastAll, airedToday = aired, allShows = true, onList = onList)
                }
                else -> base.copy(allShows = true, onList = onList, fetch = fetch ?: AllAirings.Loading)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleState())

    init {
        viewModelScope.launch {
            airedToday.value = attempt {
                activity.airedSince(startOfToday()).map { Airing(it.anime, it.episode, it.airingAtSec, expected = false) }
            }.getOrDefault(emptyList())
        }
        // Every show's airings are fetched the first time "all shows" is on.
        viewModelScope.launch {
            settings.settings.map { it.scheduleAllShows }.distinctUntilChanged().filter { it }.collect { loadAll() }
        }
    }

    private fun startOfToday(): Long {
        val zone = ZoneId.systemDefault()
        return LocalDate.now(zone).atStartOfDay(zone).toEpochSecond()
    }

    /** Fetches every show's airings from the start of today for the coming week (again after a failure). */
    fun loadAll() {
        if (all.value == AllAirings.Loading || all.value is AllAirings.Loaded) return
        all.value = AllAirings.Loading
        viewModelScope.launch {
            val from = startOfToday()
            all.value = attempt {
                AllAirings.Loaded(activity.allAirings(from, from + ALL_SHOWS_DAYS * 86_400L).map { Airing(it.anime, it.episode, it.airingAtSec, expected = false) })
            }.getOrElse { AllAirings.Failed }
        }
    }

    /** Fetches the past airings once (again after a failure, when asked), for the shows listed now. */
    fun loadPast() {
        val allShows = state.value.allShows
        val past = if (allShows) pastAll else pastMine
        if (past.value == PastAirings.Loading || past.value is PastAirings.Loaded) return
        past.value = PastAirings.Loading
        viewModelScope.launch {
            past.value = attempt {
                val days = settings.current().schedulePastDays
                val aired = if (allShows) activity.allPastAirings(days) else activity.pastAirings(days)
                PastAirings.Loaded(aired.map { Airing(it.anime, it.episode, it.airingAtSec, expected = false) })
            }.getOrElse { PastAirings.Failed }
        }
    }

    fun setAllShows(on: Boolean) = viewModelScope.launch { settings.setScheduleAllShows(on) }

    fun toggleMuted(id: Int) = viewModelScope.launch { settings.setAlertsMuted(id, id !in state.value.muted) }

    internal companion object {
        const val WEEK_SEC = 7 * 86_400L
        /** How far ahead "all shows" looks: every show's airings run to hundreds a week. */
        const val ALL_SHOWS_DAYS = 8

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
    /**
     * Next to the closest airing: where past airings load, and what divides them from today once loaded. They go in
     * beyond it, so nothing between it and today moves when they come in.
     */
    data object Past : ScheduleRow {
        override val key = "past"
    }
    /** Between what already aired today and what's still to come. */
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
    if (loadedPast != null) {
        // Today's releases are under today, with the rest of today.
        addDays(ScheduleViewModel.byDay(loadedPast.filter { today == null || dayOf(it) < today }, zone), past = true)
    }
    if (state.pastDays > 0) rows += ScheduleRow.Past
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
 * What airs when, over the next two weeks, for shows in the library, or every show's over the coming week ("All
 * shows", in the bar); scrolled back, what aired over the past days (Settings → Schedule). It opens on today.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(onOpen: (Int) -> Unit, onBack: () -> Unit, vm: ScheduleViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val todayJumps = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Schedule") },
            navigationIcon = { HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack) },
            actions = {
                FilterChip(
                    selected = state.allShows,
                    onClick = { vm.setAllShows(!state.allShows) },
                    label = { Text("All shows") },
                    leadingIcon = if (state.allShows) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else null,
                )
                HintIconButton(Icons.Filled.Today, "Go to today", { todayJumps.tryEmit(Unit) })
            },
        )
        if (!state.loaded) return@Column
        when (state.fetch) {
            AllAirings.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            AllAirings.Failed -> {
                MessageBox("Couldn't load the schedule from AniList.", actionLabel = "Retry", onAction = vm::loadAll)
                return@Column
            }
            else -> Unit
        }
        val pastEmpty = state.pastDays <= 0 || (state.past as? PastAirings.Loaded)?.airings?.isEmpty() == true
        if (state.days.isEmpty() && state.airedToday.isEmpty() && pastEmpty) {
            MessageBox(
                if (state.allShows) "Nothing airing found on AniList."
                else "Nothing scheduled. Airing shows you're watching or planning show up here; turn on All shows to see every one.",
            )
            return@Column
        }
        var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
        if (state.relative) LaunchedEffect(Unit) {
            while (true) {
                delay(30_000)
                nowSec = System.currentTimeMillis() / 1000
            }
        }
        // A new list when the direction or the shows change, so it opens on today again.
        key(state.bottomUp, state.allShows) {
            ScheduleList(state, nowSec, onLoadPast = vm::loadPast, onOpen = onOpen, onToggleMuted = { vm.toggleMuted(it) }, todayJumps = todayJumps)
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
    todayJumps: Flow<Unit> = emptyFlow(),
) {
    val (rows, start) = remember(state) { scheduleRows(state) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val today by rememberUpdatedState(start)
    // Until it's scrolled by hand, the list stays on today while what aired earlier today comes in (it would stay
    // on the row it opened on otherwise, with today's first airings pushed out of view). Saved, so coming back from
    // a show doesn't move it.
    var scrolled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) scrolled = true }
    }
    val startKey = rows.getOrNull(start)?.key
    LaunchedEffect(startKey) {
        if (!scrolled && list.firstVisibleItemIndex != start) list.scrollToItem(start)
    }
    LaunchedEffect(list) { todayJumps.collect { list.animateScrollToItem(today) } }
    // Past airings load when their row comes into view: not while it only sits in the content padding next to the
    // closest airing, where the list opens.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == ScheduleRow.Past.key && it.offset + it.size > 0 } }
            .filter { it }
            .collect {
                scrolled = true
                onLoadPast()
            }
    }
    KeepPlace(list, rows)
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
                    onList = state.onList?.let { row.airing.anime.id in it },
                    onOpen = { onOpen(row.airing.anime.id) },
                    onToggleMuted = { onToggleMuted(row.airing.anime.id) },
                )
                ScheduleRow.Past -> PastRow(state.past, state.pastDays, onLoadPast)
                ScheduleRow.Now -> NowDivider()
                ScheduleRow.NothingToday -> Text(
                    "Nothing airs today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/**
 * Keeps the list where it is when many rows come in before the ones on screen. The list finds its first visible row
 * again by key, but only near its old index: every show's past airings run to hundreds, and it would lose its place.
 * Smaller changes are left to the list, as moving it from here stops a scroll in progress.
 */
@Composable
private fun KeepPlace(list: LazyListState, rows: List<ScheduleRow>) {
    val shown = remember(list) { arrayOf(rows) }
    // After composition and before the new rows are laid out, so no frame shows them out of place.
    SideEffect {
        val before = shown[0]
        if (before === rows) return@SideEffect
        shown[0] = rows
        val index = list.firstVisibleItemIndex
        val key = before.getOrNull(index)?.key ?: return@SideEffect
        val now = rows.indexOfFirst { it.key == key }
        if (now >= 0 && abs(now - index) > KEY_SEARCH_ROWS) list.requestScrollToItem(now, list.firstVisibleItemScrollOffset)
    }
}

/** How far a row can move with the list still finding it by key (Compose looks about 100 rows around). */
private const val KEY_SEARCH_ROWS = 50

@Composable
private fun DayHeading(day: LocalDate) {
    val formats = LocalFormats.current
    ListHeading(
        formats.day(day).let { label -> formats.date(day).let { date -> if (label == date) date else "$label · $date" } },
        // Only today stands out.
        color = if (day == LocalDate.now(formats.zone)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PastRow(past: PastAirings, days: Int, onRetry: () -> Unit) {
    // One height for every state, so the rows next to it don't move when the airings come in.
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        when (past) {
            PastAirings.NotLoaded, PastAirings.Loading -> CircularProgressIndicator(Modifier.size(32.dp))
            PastAirings.Failed -> TextButton(onClick = onRetry) { Text("Couldn't load earlier releases. Retry") }
            is PastAirings.Loaded ->
                if (past.airings.isEmpty()) {
                    Text(
                        "Nothing aired in the last ${dayCount(days)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LabelledDivider("Earlier · last ${dayCount(days)}", MaterialTheme.colorScheme.outline)
                }
        }
    }
}

private fun dayCount(days: Int) = if (days == 1) "day" else "$days days"

@Composable
private fun NowDivider() {
    LabelledDivider("Now", MaterialTheme.colorScheme.primary, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun LabelledDivider(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = color)
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, modifier = Modifier.padding(horizontal = 8.dp))
        HorizontalDivider(Modifier.weight(1f), color = color)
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
    /** All shows: whether it's on the user's lists (only those have alerts); null when every row is. */
    onList: Boolean?,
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
                    "on your list".takeIf { onList == true },
                    relativeLabel(a.atEpochSec, nowSec).takeIf { relative },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Alerts are about what's still to come.
        if (!past && onList != false) {
            // No hold-for-name hint: one per airing in a long list costs more than it tells.
            IconButton(onClick = onToggleMuted) {
                Icon(
                    if (muted) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
                    contentDescription = if (muted) "Alerts off" else "Alerts on",
                    tint = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
