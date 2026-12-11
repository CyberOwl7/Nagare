package io.github.cyberowl7.nagare.ui.home

import io.github.cyberowl7.nagare.ui.components.Hint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.HomeTab
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import io.github.cyberowl7.nagare.ui.activity.ActivityScreen
import io.github.cyberowl7.nagare.ui.activity.HistoryActions
import io.github.cyberowl7.nagare.ui.activity.HistoryScreen
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.DismissBack
import io.github.cyberowl7.nagare.ui.components.dismissDrag
import io.github.cyberowl7.nagare.ui.components.rememberDismissDrag
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.timeLeftLabel
import io.github.cyberowl7.nagare.ui.discover.BrowseKind
import io.github.cyberowl7.nagare.ui.discover.DiscoverScreen
import io.github.cyberowl7.nagare.ui.library.LibraryActions
import io.github.cyberowl7.nagare.ui.library.LibraryPage
import io.github.cyberowl7.nagare.ui.library.LibrarySort
import io.github.cyberowl7.nagare.ui.library.LibraryViewModel
import io.github.cyberowl7.nagare.ui.components.SearchField
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.cyberowl7.nagare.ui.library.libraryCounts
import io.github.cyberowl7.nagare.ui.library.libraryStatuses
import io.github.cyberowl7.nagare.ui.select.AnimeSelection
import io.github.cyberowl7.nagare.ui.select.LocalAnimeSelection
import io.github.cyberowl7.nagare.ui.select.ShowActionCard
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The start screen's callbacks into navigation. */
class HomeActions(
    val open: (Int) -> Unit,
    val play: (Int, Int) -> Unit,
    val chooseSource: (Int, Int) -> Unit,
    val browse: (BrowseKind, String?) -> Unit,
    val openSettings: () -> Unit,
    val openSchedule: () -> Unit,
    val addSources: () -> Unit,
    val openAniList: () -> Unit,
)

private enum class ActivityPage { NOW, HISTORY }

/**
 * The start screen (after Ultraviolet's): Discover, Activity and Library as tabs (Activity in the middle), with a
 * floating tab bar of icons (bottom, or top in Settings) that slides away while scrolling down and comes back on scrolling up. One row at the
 * very top holds the tab's name, its pages (Activity: Now and History; Library: its lists) and its actions, so the
 * lists get the rest of the screen. Sideways swipes are split by where they start ([SwipeZones]): the half on the tab
 * bar's side changes tabs, the other the tab's pages; while the bars show, a swipe in their strips always moves pages,
 * even over a row that scrolls sideways ([claimSideSwipes]). Long presses select shows for the action card.
 */
@Composable
fun HomeScreen(settings: AppSettings, continueShow: UnfinishedShow?, actions: HomeActions) {
    val tabs = HomeTab.entries
    val barAtTop = settings.tabBarPosition == TabBarPosition.TOP
    val zones = SwipeZones(inverted = settings.swipeZonesInverted)
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = settings.defaultTab.ordinal) { tabs.size }
    val current = tabs.getOrElse(pager.currentPage) { HomeTab.ACTIVITY }
    val activityPager = rememberPagerState { ActivityPage.entries.size }
    val discoverPager = rememberPagerState { 1 }
    val libraryPager = rememberPagerState { libraryStatuses.size }
    fun pagesOf(tab: HomeTab): PagerState = when (tab) {
        HomeTab.ACTIVITY -> activityPager
        HomeTab.DISCOVER -> discoverPager
        HomeTab.LIBRARY -> libraryPager
    }
    var barVisible by remember { mutableStateOf(true) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    // The Library tab's search box: it looks through the lists on the device.
    var librarySearchOpen by rememberSaveable { mutableStateOf(false) }
    // Text handed from the library's search to Discover's ("Search AniList").
    var discoverSeed by remember { mutableStateOf<String?>(null) }
    val libraryVm: LibraryViewModel = hiltViewModel()
    var editingFeed by rememberSaveable { mutableStateOf(false) }
    var librarySort by rememberSaveable { mutableStateOf(LibrarySort.UPDATED) }
    var dismissedContinue by rememberSaveable { mutableStateOf<Int?>(null) }
    val selection = remember { AnimeSelection() }
    val counts = libraryCounts(libraryVm)

    fun select(tab: HomeTab) {
        barVisible = true
        scope.launch { pager.animateScrollToPage(tab.ordinal) }
    }
    fun selectPage(tab: HomeTab, index: Int) {
        scope.launch { pagesOf(tab).animateScrollToPage(index) }
    }
    /** A tap on the tab bar: another tab, or the current tab's first page when it's already shown. */
    fun selectOrTop(index: Int) {
        val tab = tabs[index]
        if (tab == current && pagesOf(tab).currentPage != 0) selectPage(tab, 0) else select(tab)
    }
    fun openSearch() {
        if (current == HomeTab.LIBRARY) {
            librarySearchOpen = true
            return
        }
        searchOpen = true
        select(HomeTab.DISCOVER)
    }
    fun closeLibrarySearch() {
        librarySearchOpen = false
        libraryVm.onQueryChange("")
    }

    // The action card follows a back gesture (or a swipe) down, then the selection closes.
    val actionDrag = rememberDismissDrag { selection.clear(); true }
    LaunchedEffect(selection.active) { if (selection.active) actionDrag.reset() }
    BackHandler(enabled = current == HomeTab.DISCOVER && searchOpen) { searchOpen = false }
    BackHandler(enabled = pagesOf(current).currentPage != 0) { selectPage(current, 0) }
    BackHandler(enabled = pagesOf(current).currentPage == 0 && current != settings.defaultTab) { select(settings.defaultTab) }
    // After the page handlers, so it comes before them: back closes the library's search, whichever list is showing.
    BackHandler(enabled = current == HomeTab.LIBRARY && (librarySearchOpen || libraryVm.query.isNotBlank())) { closeLibrarySearch() }
    // Composed last, so it comes first: while shows are selected, back only closes the selection.
    DismissBack(actionDrag, enabled = selection.active)

    val hideOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -SCROLL_SLOP) barVisible = false else if (available.y > SCROLL_SLOP) barVisible = true
                return Offset.Zero
            }
        }
    }

    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The heights of the floating bars at the top and the bottom (insets included), measured.
    var topSpace by remember { mutableStateOf(statusTop + HEADER_SPACE + if (barAtTop) TOP_TABS_SPACE else 0.dp) }
    var bottomSpace by remember { mutableStateOf(navBottom + BAR_SPACE) }
    val contentPadding = PaddingValues(
        top = topSpace,
        bottom = if (barAtTop) navBottom + 16.dp else maxOf(bottomSpace, navBottom + BAR_SPACE),
    )
    val continueVisible = settings.floatingContinue && continueShow != null && continueShow.anime.id != dismissedContinue &&
        current != HomeTab.ACTIVITY && !selection.active
    // Bars slide off their edge as a whole: no fading, nothing left half-drawn under the system bars.
    val barShift by animateFloatAsState(if (barVisible) 0f else 1f, Motion.move(), label = "bars")
    val bottomShift = if (selection.active) 0f else barShift

    // Sideways swipes: which pager moves depends on where the finger lands (SwipeZones). Both pagers have their own
    // swiping off; this drives them and settles them on a page when the finger lifts.
    var areaHeight by remember { mutableFloatStateOf(0f) }
    var dragged by remember { mutableStateOf<PagerState?>(null) }
    var dragStart by remember { mutableIntStateOf(0) }
    var settle by remember { mutableStateOf<Job?>(null) }
    val flingVelocity = with(density) { FLING_VELOCITY.toPx() }
    val drag = rememberDraggableState { delta -> dragged?.dispatchRawDelta(-delta) }
    fun startDrag(y: Float) {
        settle?.cancel()
        val inner = pagesOf(current)
        val target = if (inner.pageCount <= 1 || zones.swipesTabs(y, areaHeight, barAtTop)) pager else inner
        dragged = target
        dragStart = target.currentPage
    }
    fun stopDrag(velocity: Float) {
        val target = dragged
        dragged = null
        if (target != null) {
            val page = settlePage(target.currentPage + target.currentPageOffsetFraction, dragStart, velocity, flingVelocity, target.pageCount)
            settle = scope.launch { target.animateScrollToPage(page) }
        }
    }
    // While the bars show, the strips they float in always swipe pages, even over a row that scrolls sideways
    // (Discover's rails would take the swipe otherwise).
    val topReserved = with(density) { topSpace.toPx() }
    val bottomReserved = with(density) { bottomSpace.toPx() }
    fun reserved(y: Float): Boolean = !selection.active && barVisible &&
        (y < topReserved || (y > areaHeight - bottomReserved && (!barAtTop || continueVisible)))

    CompositionLocalProvider(LocalAnimeSelection provides selection) {
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { areaHeight = it.height.toFloat() }
                .claimSideSwipes(::reserved, onStart = { startDrag(it.y) }, onDelta = { dragged?.dispatchRawDelta(-it) }, onStop = ::stopDrag)
                .draggable(
                    drag,
                    Orientation.Horizontal,
                    onDragStarted = { at -> startDrag(at.y) },
                    onDragStopped = { velocity -> stopDrag(velocity) },
                ),
        ) {
            HorizontalPager(
                state = pager,
                key = { tabs[it].name },
                userScrollEnabled = false,
                beyondViewportPageCount = 0,
                modifier = Modifier.fillMaxSize().nestedScroll(hideOnScroll),
            ) { index ->
                val tab = tabs[index]
                HorizontalPager(state = pagesOf(tab), userScrollEnabled = false, modifier = Modifier.fillMaxSize()) { page ->
                    when (tab) {
                        HomeTab.ACTIVITY -> when (ActivityPage.entries[page]) {
                            ActivityPage.NOW -> ActivityScreen(
                                onOpen = actions.open,
                                onPlay = actions.play,
                                onAddSources = actions.addSources,
                                onDiscover = { select(HomeTab.DISCOVER) },
                                onOpenSettings = actions.openSettings,
                                onOpenSchedule = actions.openSchedule,
                                onChooseSource = actions.chooseSource,
                                contentPadding = contentPadding,
                            )
                            ActivityPage.HISTORY -> HistoryScreen(onOpen = actions.open, contentPadding = contentPadding)
                        }
                        HomeTab.DISCOVER -> DiscoverScreen(
                            onOpen = actions.open,
                            onBrowse = actions.browse,
                            searchOpen = searchOpen,
                            seedQuery = discoverSeed,
                            onSeedUsed = { discoverSeed = null },
                            editing = editingFeed,
                            onEditDone = { editingFeed = false },
                            contentPadding = contentPadding,
                        )
                        HomeTab.LIBRARY -> LibraryPage(
                            page = page,
                            sort = librarySort,
                            onOpen = actions.open,
                            onDiscover = { select(HomeTab.DISCOVER) },
                            onOpenAniList = actions.openAniList,
                            contentPadding = contentPadding,
                            onSelectList = { selectPage(HomeTab.LIBRARY, it) },
                            onSearchDiscover = { q ->
                                discoverSeed = q
                                searchOpen = true
                                select(HomeTab.DISCOVER)
                            },
                            vm = libraryVm,
                        )
                    }
                }
            }

            val tabItems = tabs.map { PillItem(it.icon, it.title) }
            // Top: the header row (the tab's name, its pages and its actions), and the tab bar when it's on top.
            val pages = pagesOf(current)
            val pageItems = pageItems(current, counts)
            Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) topSpace = with(density) { it.height.toDp() } }
                    .graphicsLayer { translationY = -barShift * size.height }
                    .statusBarsPadding().padding(horizontal = 12.dp, vertical = HEADER_PAD),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Many pages (Library's lists): they get the room, the name goes.
                    val showName = pageItems.size <= 1 || (pageItems.size <= 2 && maxWidth >= NAME_MIN_WIDTH)
                    Row(
                        Modifier.heightIn(min = HEADER_SPACE - HEADER_PAD * 2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showName) {
                            Text(
                                current.title, style = MaterialTheme.typography.titleLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp).weight(1f, fill = false),
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (pageItems.size > 1) {
                                // More than three pages: icons only (names read out), scrolling sideways if still too wide.
                                val many = pageItems.size > 3
                                PillTabBar(
                                    items = pageItems,
                                    selected = pages.currentPage,
                                    onSelect = { selectPage(current, it) },
                                    position = { pages.currentPage + pages.currentPageOffsetFraction },
                                    compact = true,
                                    showLabels = !many,
                                    modifier = if (many) Modifier.clip(androidx.compose.foundation.shape.CircleShape).horizontalScroll(rememberScrollState()) else Modifier,
                                )
                            }
                        }
                        BarSurface {
                            Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                when (current) {
                                    HomeTab.ACTIVITY -> {
                                        if (ActivityPage.entries.getOrNull(activityPager.currentPage) == ActivityPage.HISTORY) {
                                            HistoryActions(button = { icon, label, onClick -> BarButton(icon, label, onClick) })
                                        }
                                        BarButton(Icons.Outlined.CalendarMonth, "Schedule", actions.openSchedule)
                                    }
                                    HomeTab.DISCOVER -> BarButton(Icons.Filled.Tune, "Customize feed") { editingFeed = true }
                                    HomeTab.LIBRARY -> LibraryActions(librarySort, { librarySort = it }, actions.openAniList, button = { icon, label, onClick -> BarButton(icon, label, onClick) })
                                }
                                if (current == HomeTab.DISCOVER && searchOpen) BarButton(Icons.Filled.Close, "Close search") { searchOpen = false }
                                else if (current == HomeTab.LIBRARY && librarySearchOpen) BarButton(Icons.Filled.Close, "Close search", ::closeLibrarySearch)
                                else BarButton(Icons.Filled.Search, if (current == HomeTab.LIBRARY) "Search your lists" else "Search", ::openSearch)
                                BarButton(Icons.Filled.Settings, "Settings", actions.openSettings)
                            }
                        }
                    }
                }
                if (current == HomeTab.LIBRARY && (librarySearchOpen || libraryVm.query.isNotBlank())) {
                    SearchField(libraryVm.query, libraryVm::onQueryChange, "Search your lists", Modifier.fillMaxWidth())
                }
                if (barAtTop) {
                    SlidingBar(!selection.active, top = true) {
                        PillTabBar(tabItems, pager.currentPage, ::selectOrTop, position = { pager.currentPage + pager.currentPageOffsetFraction }, showLabels = false)
                    }
                }
            }
            // Bottom: the "continue watching" bar and the tab bar, or the action card while shows are selected.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { bottomSpace = with(density) { it.height.toDp() } }
                    .graphicsLayer { translationY = bottomShift * size.height }
                    .navigationBarsPadding().padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SlidingBar(selection.active, top = false) {
                    ShowActionCard(
                        selection.shows,
                        onDone = { selection.clear() },
                        modifier = Modifier.graphicsLayer { translationY = actionDrag.offset }.dismissDrag(actionDrag).padding(horizontal = 12.dp),
                    )
                }
                SlidingBar(continueVisible, top = false) {
                    continueShow?.let { show ->
                        ContinueBar(
                            show, settings.titleLanguage,
                            onOpen = { actions.open(show.anime.id) },
                            onPlay = { actions.play(show.anime.id, show.nextEpisode) },
                            onDismiss = { dismissedContinue = show.anime.id },
                        )
                    }
                }
                if (!barAtTop) {
                    SlidingBar(!selection.active, top = false, Modifier.padding(top = 8.dp)) {
                        PillTabBar(tabItems, pager.currentPage, ::selectOrTop, position = { pager.currentPage + pager.currentPageOffsetFraction }, showLabels = false)
                    }
                }
            }
        }
    }
}

private val HomeTab.title: String
    get() = when (this) {
        HomeTab.ACTIVITY -> "Activity"
        HomeTab.DISCOVER -> "Discover"
        HomeTab.LIBRARY -> "Library"
    }

private val HomeTab.icon
    get() = when (this) {
        HomeTab.ACTIVITY -> Icons.Filled.Home
        HomeTab.DISCOVER -> Icons.Filled.Explore
        HomeTab.LIBRARY -> Icons.Filled.VideoLibrary
    }

private fun pageItems(tab: HomeTab, counts: Map<ListStatus, Int>): List<PillItem> = when (tab) {
    HomeTab.ACTIVITY -> listOf(PillItem(Icons.Filled.PlayCircle, "Now"), PillItem(Icons.Filled.History, "History"))
    HomeTab.DISCOVER -> listOf(PillItem(Icons.Filled.Explore, "Discover"))
    HomeTab.LIBRARY -> libraryStatuses.map { status ->
        val n = counts[status] ?: 0
        PillItem(status.icon, if (n > 0) "${status.label} $n" else status.label)
    }
}

private val ListStatus.icon
    get() = when (this) {
        ListStatus.CURRENT -> Icons.Filled.PlayCircle
        ListStatus.PLANNING -> Icons.Filled.WatchLater
        ListStatus.COMPLETED -> Icons.Filled.CheckCircle
        ListStatus.PAUSED -> Icons.Filled.PauseCircle
        ListStatus.DROPPED -> Icons.Filled.Cancel
        ListStatus.REPEATING -> Icons.Filled.Replay
    }

/** A floating "continue watching" card: the latest show with episodes left, one tap to play. */
@Composable
private fun ContinueBar(show: UnfinishedShow, lang: TitleLanguage, onOpen: () -> Unit, onPlay: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).shadow(6.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpen),
    ) {
        Column {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(
                    show.anime.bannerUrl ?: show.anime.coverUrl,
                    Modifier.height(44.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)),
                    show.anime.placeholderColor(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Continue watching", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(show.anime.title.preferred(lang), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull("Episode ${show.nextEpisode}", timeLeftLabel(show.progress)).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Hint("Play episode ${show.nextEpisode}") {
                    FilledIconButton(onClick = onPlay) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play episode ${show.nextEpisode}") }
                }
                Hint("Hide") {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Hide", modifier = Modifier.size(18.dp))
                    }
                }
            }
            show.progress?.let { WatchProgress(it.fraction) }
        }
    }
}

private val BAR_SPACE = 84.dp
private val HEADER_PAD = 6.dp
private val HEADER_SPACE = 60.dp
private val TOP_TABS_SPACE = 60.dp
/** Narrower than this, the header row leaves out the tab's name when it shows pages. */
private val NAME_MIN_WIDTH = 380.dp
/** A swipe this fast (per second) moves on a page however far it got. */
private val FLING_VELOCITY = 400.dp
private const val SCROLL_SLOP = 6f
