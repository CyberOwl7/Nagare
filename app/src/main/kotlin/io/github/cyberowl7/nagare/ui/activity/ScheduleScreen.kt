package io.github.cyberowl7.nagare.ui.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.anilist.AiredEpisode
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.ListHeading
import io.github.cyberowl7.nagare.ui.components.LoadError
import io.github.cyberowl7.nagare.ui.components.LoadingBox
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.ShowRow
import io.github.cyberowl7.nagare.ui.components.relativeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.abs
import io.github.cyberowl7.nagare.ui.saving
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One airing on the schedule; [expected] when projected from the weekly rhythm rather than announced. */
data class Airing(val anime: Anime, val episode: Int, val atEpochSec: Long, val expected: Boolean)

/** Airings fetched only once they're needed: past ones when scrolled back to, every show's when "all shows" is on. */
sealed interface Airings {
    data object NotLoaded : Airings
    data object Loading : Airings
    data object Failed : Airings
    data class Loaded(val airings: List<Airing>) : Airings
}

private fun Airings.orEmpty(): List<Airing> = (this as? Airings.Loaded)?.airings.orEmpty()

private fun AiredEpisode.toAiring() = Airing(anime, episode, airingAtSec, expected = false)

data class ScheduleState(
    val days: List<Pair<LocalDate, List<Airing>>> = emptyList(),
    val past: Airings = Airings.NotLoaded,
    val muted: Set<Int> = emptySet(),
    val titleLanguage: TitleLanguage = TitleLanguage.ROMAJI,
    val relative: Boolean = false,
    val bottomUp: Boolean = true,
    val pastDays: Int = 7,
    val loaded: Boolean = false,
    /** The day the schedule starts on, with what already aired on it; null leaves today out (no own section). */
    val today: LocalDate? = null,
    val airedToday: List<Airing> = emptyList(),
    /** Whether what already aired today is still on its way. */
    val todayLoading: Boolean = false,
    /** The shows on the user's lists, when [allShows]; null when every airing listed is one. */
    val onList: Set<Int>? = null,
    /** All shows: today still fetching ([Airings.Loading]) or failed; null once there or when showing only the lists. */
    val fetch: Airings? = null,
    /** All shows: the days after today still fetching or failed, with today already there; null otherwise. */
    val later: Airings? = null,
) {
    /** Every airing show, not only the ones on the user's lists. */
    val allShows: Boolean get() = onList != null
}

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val activity: ActivityRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val pastMine = MutableStateFlow<Airings>(Airings.NotLoaded)
    private val pastAll = MutableStateFlow<Airings>(Airings.NotLoaded)

    /** What aired earlier today: the schedule starts with today, not with the next airing. */
    private val airedToday = MutableStateFlow<Airings>(Airings.NotLoaded)

    /** Every show's airings today, and on the days after it, once "all shows" has been turned on. */
    private val allToday = MutableStateFlow<Airings>(Airings.NotLoaded)
    private val allLater = MutableStateFlow<Airings>(Airings.NotLoaded)

    /** The day [allToday] is about; [allLater] goes on from it, also when it's tried again after midnight. */
    private var allDay: LocalDate = LocalDate.now()

    private data class Fetched(val pastMine: Airings, val pastAll: Airings, val airedToday: Airings, val allToday: Airings, val allLater: Airings)

    private val fetched = combine(pastMine, pastAll, airedToday, allToday, allLater, ::Fetched)

    val state: StateFlow<ScheduleState> = combine(activity.feed, settings.mutedAlerts, settings.settings, fetched) { feed, muted, s, f ->
        val base = ScheduleState(
            muted = muted, titleLanguage = s.titleLanguage, relative = s.scheduleRelative, bottomUp = s.scheduleBottomUp,
            pastDays = s.schedulePastDays, loaded = true, today = LocalDate.now(),
        )
        if (!s.scheduleAllShows) {
            val airings = feed.upcoming.flatMap { up -> project(up.anime, up.episode, up.airingAtEpochSec) }
            base.copy(
                days = byDay(airings),
                past = f.pastMine,
                airedToday = f.airedToday.orEmpty(),
                todayLoading = f.airedToday == Airings.NotLoaded || f.airedToday == Airings.Loading,
            )
        } else {
            val onList = feed.upcoming.mapTo(HashSet()) { it.anime.id }
            when (val fetch = f.allToday) {
                is Airings.Loaded -> {
                    val nowSec = System.currentTimeMillis() / 1000
                    val (aired, upcoming) = (fetch.airings + f.allLater.orEmpty()).partition { it.atEpochSec <= nowSec }
                    base.copy(
                        days = byDay(upcoming),
                        past = f.pastAll,
                        airedToday = aired,
                        onList = onList,
                        later = when (f.allLater) {
                            is Airings.Loaded -> null
                            Airings.Failed -> Airings.Failed
                            Airings.NotLoaded, Airings.Loading -> Airings.Loading
                        },
                    )
                }
                Airings.Failed -> base.copy(onList = onList, fetch = fetch)
                Airings.NotLoaded, Airings.Loading -> base.copy(onList = onList, fetch = Airings.Loading)
            }
        }
    }.flowOn(Dispatchers.Default) // "All shows" sorts hundreds of airings into days.
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleState())

    init {
        // What the shown schedule starts with is the first thing asked for; the other one's waits until it's turned to.
        viewModelScope.launch {
            settings.settings.map { it.scheduleAllShows }.distinctUntilChanged().collect { allShows ->
                if (allShows) loadAll() else launch { load(airedToday) { activity.airedSince(startOf(LocalDate.now())) } }
            }
        }
    }

    /** The second before [day] starts: AniList is asked for what airs after a time, and midnight itself counts. */
    private fun startOf(day: LocalDate): Long = day.atStartOfDay(ZoneId.systemDefault()).toEpochSecond() - 1

    /**
     * Fetches every show's airings: today's first, which are shown at once, then the coming week's (again after a
     * failure, from where it stopped).
     */
    fun loadAll() {
        viewModelScope.launch {
            load(allToday) {
                allDay = LocalDate.now()
                activity.allAirings(startOf(allDay), startOf(allDay.plusDays(1)) + 1)
            }
            if (allToday.value is Airings.Loaded) {
                load(allLater) { activity.allAirings(startOf(allDay.plusDays(1)), startOf(allDay.plusDays(ALL_SHOWS_DAYS)) + 1) }
            }
        }
    }

    /** Fetches the past airings once (again after a failure, when asked), for the shows listed now. */
    fun loadPast() {
        val allShows = state.value.allShows
        viewModelScope.launch {
            if (allShows) {
                load(pastAll) { activity.allPastAirings(settings.current().schedulePastDays) }
            } else {
                load(pastMine) { activity.pastAirings(settings.current().schedulePastDays) }
            }
        }
    }

    private suspend fun load(into: MutableStateFlow<Airings>, fetch: suspend () -> List<AiredEpisode>) {
        if (into.value == Airings.Loading || into.value is Airings.Loaded) return
        into.value = Airings.Loading
        into.value = attempt { Airings.Loaded(fetch().map { it.toAiring() }) }.getOrElse { Airings.Failed }
    }

    fun setAllShows(on: Boolean) = saving { settings.setScheduleAllShows(on) }

    fun toggleMuted(id: Int) = saving { settings.setAlertsMuted(id, id !in state.value.muted) }

    internal companion object {
        const val WEEK_SEC = 7 * 86_400L
        /** How far ahead "all shows" looks: every show's airings run to hundreds a week. */
        const val ALL_SHOWS_DAYS = 8L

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
    /** Under today's heading when nothing airs today at all, or nothing is known to yet ([loading]). */
    data class NothingToday(val loading: Boolean) : ScheduleRow {
        override val key = "nothing-today"
    }
    /** After the last day: where the days after today load. */
    data object Later : ScheduleRow {
        override val key = "later"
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
    val loadedPast = (state.past as? Airings.Loaded)?.airings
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
            if (isEmpty()) add(ScheduleRow.NothingToday(state.todayLoading))
        }
        addDay(today, todayRows, past = false)
        addDays(state.days.filter { it.first > today }, past = false)
    }
    if (state.later != null) rows += ScheduleRow.Later
    return rows to start.coerceAtMost((rows.size - 1).coerceAtLeast(0))
}

/**
 * What airs when, over the next two weeks, for shows in the library, or every show's over the coming week ("All
 * shows", in the bar); scrolled back, what aired over the past days (Settings → Schedule). It opens on today.
 */
@Composable
fun ScheduleScreen(onOpen: (Int) -> Unit, onBack: () -> Unit, vm: ScheduleViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val todayJumps = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Schedule", onBack) {
            FilterChip(
                selected = state.allShows,
                onClick = { vm.setAllShows(!state.allShows) },
                label = { Text("All shows", maxLines = 1, softWrap = false) },
                leadingIcon = if (state.allShows) {
                    { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                } else null,
            )
            HintIconButton(Icons.Filled.Today, "Go to today", { todayJumps.tryEmit(Unit) })
        }
        if (!state.loaded) return@Column
        when (state.fetch) {
            Airings.Loading -> {
                LoadingBox()
                return@Column
            }
            Airings.Failed -> {
                LoadError("The schedule didn't come through from AniList.", vm::loadAll)
                return@Column
            }
            else -> Unit
        }
        val pastEmpty = state.pastDays <= 0 || (state.past as? Airings.Loaded)?.airings?.isEmpty() == true
        if (state.days.isEmpty() && state.airedToday.isEmpty() && pastEmpty && !state.todayLoading && state.later == null) {
            MessageBox(
                if (state.allShows) "AniList has nothing airing over the coming week."
                else "Airing shows you're watching or planning show up here.",
                actionLabel = if (state.allShows) null else "See all shows",
                onAction = { vm.setAllShows(true) },
                icon = Icons.Outlined.CalendarMonth,
                title = "Nothing scheduled",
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
            ScheduleList(state, nowSec, onLoadPast = vm::loadPast, onLoadLater = vm::loadAll, onOpen = onOpen, onToggleMuted = { vm.toggleMuted(it) }, todayJumps = todayJumps)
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
    onLoadLater: () -> Unit = {},
) {
    val (rows, start) = remember(state) { scheduleRows(state) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val today by rememberUpdatedState(start)
    // Until it's scrolled, the list stays on today while what aired earlier today and the days after it come
    // in (it would stay on the row it opened on otherwise, with today's first airings pushed out of view). Saved, so coming back from
    // a show doesn't move it.
    var scrolled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(list) {
        // Not only drags: a screen reader or a mouse wheel scrolls too.
        snapshotFlow { list.isScrollInProgress }.filter { it }.collect { scrolled = true }
    }
    LaunchedEffect(list) {
        todayJumps.collect {
            // On its own: a drag that interrupts the jump cancels it, and only it.
            launch {
                list.animateScrollToItem(today)
                scrolled = false
            }
        }
    }
    // Past airings load when their row comes into view: not while it only sits in the content padding next to the
    // closest airing, where the list opens. Today goes first: while a short today is all there is, that row shows
    // without having been scrolled to, and waits for the days that push it out of view.
    val pastMayLoad by rememberUpdatedState(!state.todayLoading && (scrolled || state.later != Airings.Loading))
    LaunchedEffect(list) {
        snapshotFlow { pastMayLoad && list.layoutInfo.visibleItemsInfo.any { it.key == ScheduleRow.Past.key && it.offset + it.size > 0 } }
            .filter { it }
            .collect {
                scrolled = true
                onLoadPast()
            }
    }
    KeepPlace(list, rows, start.takeUnless { scrolled })
    val timeWidth = rememberTimeWidth()
    LazyColumn(
        state = list,
        reverseLayout = state.bottomUp,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        items(rows.size, key = { rows[it].key }, contentType = { rows[it]::class }) { i ->
            when (val row = rows[i]) {
                is ScheduleRow.Day -> DayHeading(row.day)
                is ScheduleRow.Item -> AiringRow(
                    row.airing,
                    timeWidth,
                    past = row.past,
                    relative = state.relative,
                    nowSec = nowSec,
                    lang = state.titleLanguage,
                    muted = row.airing.anime.id in state.muted,
                    onList = state.onList?.let { row.airing.anime.id in it },
                    onOpen = { onOpen(row.airing.anime.id) },
                    onToggleMuted = { onToggleMuted(row.airing.anime.id) },
                )
                ScheduleRow.Past -> PastRow(state.past, pastDaysShown(state, nowSec), onLoadPast)
                ScheduleRow.Now -> NowDivider()
                ScheduleRow.Later -> LaterRow(state.later == Airings.Failed, onLoadLater)
                is ScheduleRow.NothingToday -> QuietText(
                    if (row.loading) "Checking what aired today…" else "Nothing airs today",
                    Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/**
 * Keeps the list where it is when many rows come in before the ones on screen. The list finds its first visible row
 * again by key, but only near its old index: every show's past airings run to hundreds, and it would lose its place.
 * Smaller changes are left to the list, as moving it from here stops a scroll in progress. With an [anchor] (the list
 * hasn't been scrolled yet), it goes to that row instead whenever the rows change.
 */
@Composable
private fun KeepPlace(list: LazyListState, rows: List<ScheduleRow>, anchor: Int?) {
    val shown = remember(list) { arrayOf(emptyList<ScheduleRow>()) }
    // After composition and before the new rows are laid out, so no frame shows them out of place.
    SideEffect {
        val before = shown[0]
        if (before === rows) return@SideEffect
        shown[0] = rows
        val index = list.firstVisibleItemIndex
        if (anchor != null) {
            // Also when the list is at that index already: left alone, it would follow the row that was there.
            if (before != rows) list.requestScrollToItem(anchor)
            return@SideEffect
        }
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
        formats.dayAndDate(day),
        // Only today stands out.
        color = if (day == LocalDate.now(formats.zone)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PastRow(past: Airings, days: Int, onRetry: () -> Unit) {
    // One height for every state, so the rows next to it don't move when the airings come in.
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        when (past) {
            Airings.NotLoaded, Airings.Loading -> CircularProgressIndicator(Modifier.size(32.dp))
            Airings.Failed -> TextButton(onClick = onRetry) { Text("Couldn't load earlier releases. Retry") }
            is Airings.Loaded ->
                if (past.airings.isEmpty()) QuietText("Nothing aired in the last ${dayCount(days)}")
                else LabelledDivider("Earlier · last ${dayCount(days)}", MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun LaterRow(failed: Boolean, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        if (failed) TextButton(onClick = onRetry) { Text("Couldn't load the coming days. Retry") }
        else CircularProgressIndicator(Modifier.size(32.dp))
    }
}

/**
 * How many days back the past airings go: for all shows, a long stretch is cut off at the oldest ones, and every show's
 * airings leave no day empty, so the oldest one tells.
 */
internal fun pastDaysShown(state: ScheduleState, nowSec: Long): Int {
    val oldest = (state.past as? Airings.Loaded)?.airings?.minOfOrNull { it.atEpochSec }
    if (!state.allShows || oldest == null) return state.pastDays
    return ((nowSec - oldest + 86_399) / 86_400).toInt().coerceIn(1, state.pastDays)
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

/** How wide the times' column has to be for the widest one, at any text size and in either clock format. */
@Composable
private fun rememberTimeWidth(): Dp {
    val formats = LocalFormats.current
    val style = MaterialTheme.typography.titleSmall
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(formats, style, density, measurer) {
        val widest = listOf(LocalTime.of(10, 0), LocalTime.of(20, 0)).maxOf { measurer.measure(formats.time(it), style, maxLines = 1).size.width }
        with(density) { widest.toDp() }
    }
}

/** No hold-for-name hint: one per airing in a long list costs more than it tells. */
@Composable
private fun AlertsButton(muted: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (muted) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive,
            contentDescription = if (muted) "Alerts off" else "Alerts on",
            tint = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AiringRow(
    a: Airing,
    timeWidth: Dp,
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
    ShowRow(
        a.anime,
        a.anime.title.preferred(lang),
        Modifier.clickable(onClick = onOpen),
        leading = {
            Text(
                LocalFormats.current.time(a.atEpochSec * 1000),
                style = MaterialTheme.typography.titleSmall,
                color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(end = 12.dp).width(timeWidth),
            )
        },
        // Alerts are about what's still to come.
        button = if (past || onList == false) null else ({ AlertsButton(muted, onToggleMuted) }),
    ) {
        QuietText(
            listOfNotNull(
                "Episode ${a.episode}",
                "expected".takeIf { a.expected },
                "on your list".takeIf { onList == true },
                relativeLabel(a.atEpochSec, nowSec).takeIf { relative },
            ).joinToString(" · "),
        )
    }
}
