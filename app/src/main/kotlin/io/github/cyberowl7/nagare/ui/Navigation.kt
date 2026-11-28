package io.github.cyberowl7.nagare.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import io.github.cyberowl7.nagare.ui.activity.ActivityScreen
import io.github.cyberowl7.nagare.ui.activity.ScheduleScreen
import io.github.cyberowl7.nagare.ui.components.Artwork
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.placeholderColor
import io.github.cyberowl7.nagare.ui.components.timeLeftLabel
import io.github.cyberowl7.nagare.ui.details.DetailsScreen
import io.github.cyberowl7.nagare.ui.discover.BrowseKind
import io.github.cyberowl7.nagare.ui.discover.BrowseScreen
import io.github.cyberowl7.nagare.ui.discover.DiscoverScreen
import io.github.cyberowl7.nagare.ui.library.LibraryScreen
import io.github.cyberowl7.nagare.ui.settings.AddonsScreen
import io.github.cyberowl7.nagare.ui.settings.AniListLoginScreen
import io.github.cyberowl7.nagare.ui.settings.AniListScreen
import io.github.cyberowl7.nagare.ui.settings.NetworksScreen
import io.github.cyberowl7.nagare.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable object ActivityRoute
@Serializable object DiscoverRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable object ScheduleRoute
@Serializable data class AddonsRoute(val installUrl: String? = null)
@Serializable object AniListRoute
@Serializable object NetworksRoute
@Serializable object AniListLoginRoute

/** A full grid of one Discover row ([kind] is a [BrowseKind] name) or of one [genre]. */
@Serializable data class BrowseRoute(val kind: String, val genre: String? = null)

/**
 * [playEpisode] starts that episode right away (from Activity, the floating bar or a notification); with
 * [chooseSource] the stream list opens instead (a long press).
 */
@Serializable data class DetailsRoute(val id: Int, val playEpisode: Int? = null, val chooseSource: Boolean = false)

private data class Tab(val route: Any, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(ActivityRoute, "Activity", Icons.Outlined.History, Icons.Filled.History),
    Tab(DiscoverRoute, "Discover", Icons.Outlined.Explore, Icons.Filled.Explore),
    Tab(LibraryRoute, "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
)

private fun NavDestination?.isTab(tab: Tab) = this?.hasRoute(tab.route::class) == true

/**
 * Navigates only from a settled screen. The page that's leaving stays on screen, and clickable, during the transition:
 * a second tap would push the page twice (or start an episode twice), and a second Back could empty the back stack.
 */
private fun NavHostController.go(route: Any, builder: NavOptionsBuilder.() -> Unit = {}) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route, builder)
}

private fun NavHostController.back() {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) popBackStack()
}

@Composable
fun NagareNavHost(nav: NavHostController, settings: AppSettings, continueShow: UnfinishedShow? = null) {
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showTabs = tabs.any { destination.isTab(it) }
    val position = settings.tabBarPosition
    val selectTab: (Any) -> Unit = { route ->
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val play: (Int, Int) -> Unit = { id, episode -> nav.go(DetailsRoute(id, episode)) }
    // Activity lists unfinished shows itself; the floating bar is for the other tabs. Closing it hides that show.
    var dismissedContinue by rememberSaveable { mutableStateOf<Int?>(null) }
    val continueVisible = settings.floatingContinue && continueShow != null && continueShow.anime.id != dismissedContinue &&
        showTabs && !destination.isTab(tabs[0])
    Scaffold(
        topBar = {
            if (showTabs && position == TabBarPosition.TOP) {
                PrimaryTabRow(
                    selectedTabIndex = tabs.indexOfFirst { destination.isTab(it) }.coerceAtLeast(0),
                    modifier = Modifier.statusBarsPadding(),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    tabs.forEach { tab ->
                        val selected = destination.isTab(tab)
                        Tab(
                            selected = selected,
                            onClick = { selectTab(tab.route) },
                            text = { Text(tab.label) },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (showTabs) {
                Column(if (position == TabBarPosition.BOTTOM) Modifier else Modifier.navigationBarsPadding()) {
                    AnimatedVisibility(
                        visible = continueVisible,
                        enter = fadeIn() + slideInVertically { it },
                        exit = fadeOut() + slideOutVertically { it },
                    ) {
                        continueShow?.let { show ->
                            ContinueBar(
                                show,
                                settings.titleLanguage,
                                onOpen = { nav.go(DetailsRoute(show.anime.id)) },
                                onPlay = { play(show.anime.id, show.nextEpisode) },
                                onDismiss = { dismissedContinue = show.anime.id },
                            )
                        }
                    }
                    when (position) {
                        TabBarPosition.BOTTOM -> DockedTabBar(destination, selectTab)
                        TabBarPosition.FLOATING -> FloatingTabBar(destination, selectTab)
                        TabBarPosition.TOP -> Unit
                    }
                }
            }
        },
    ) { padding ->
        // Tab screens sit between the bars; the show page draws its artwork under the status bar itself.
        val top = if (showTabs) padding.calculateTopPadding() else 0.dp
        NavHost(nav, startDestination = ActivityRoute, modifier = Modifier.padding(top = top, bottom = padding.calculateBottomPadding())) {
            val openDetails: (Int) -> Unit = { nav.go(DetailsRoute(it)) }
            val openSettings = { nav.go(SettingsRoute) }
            composable<ActivityRoute> {
                ActivityScreen(
                    onOpen = openDetails,
                    onPlay = play,
                    onChooseSource = { id, episode -> nav.go(DetailsRoute(id, episode, chooseSource = true)) },
                    onAddSources = { nav.go(AddonsRoute()) },
                    onDiscover = { selectTab(DiscoverRoute) },
                    onOpenSettings = openSettings,
                    onOpenSchedule = { nav.go(ScheduleRoute) },
                )
            }
            composable<DiscoverRoute> {
                DiscoverScreen(
                    onOpen = openDetails,
                    onBrowse = { kind, genre -> nav.go(BrowseRoute(kind.name, genre)) },
                    onOpenSettings = openSettings,
                )
            }
            composable<LibraryRoute> {
                LibraryScreen(
                    onOpen = openDetails,
                    onDiscover = { selectTab(DiscoverRoute) },
                    onOpenSettings = openSettings,
                    onOpenAniList = { nav.go(AniListRoute) },
                )
            }
            composable<BrowseRoute> { BrowseScreen(onOpen = openDetails, onBack = { nav.back() }) }
            composable<ScheduleRoute> { ScheduleScreen(onOpen = openDetails, onBack = { nav.back() }) }
            composable<SettingsRoute> {
                SettingsScreen(
                    onBack = { nav.back() },
                    onOpenAddons = { nav.go(AddonsRoute()) },
                    onOpenSchedule = { nav.go(ScheduleRoute) },
                    onOpenAniList = { nav.go(AniListRoute) },
                    onOpenNetworks = { nav.go(NetworksRoute) },
                )
            }
            composable<NetworksRoute> { NetworksScreen(onBack = { nav.back() }) }
            composable<AddonsRoute> { AddonsScreen(onBack = { nav.back() }) }
            composable<AniListRoute> { AniListScreen(onBack = { nav.back() }, onOpenLogin = { nav.go(AniListLoginRoute) }) }
            composable<AniListLoginRoute> { AniListLoginScreen(onDone = { nav.back() }) }
            composable<DetailsRoute> {
                DetailsScreen(
                    onBack = { nav.back() },
                    onAddSources = { nav.go(AddonsRoute()) },
                    onOpen = openDetails,
                    // Switching seasons replaces the page instead of stacking one page per season.
                    onSwitchSeason = { id ->
                        nav.go(DetailsRoute(id)) { popUpTo<DetailsRoute> { inclusive = true } }
                    },
                )
            }
        }
    }
}

@Composable
private fun DockedTabBar(destination: NavDestination?, onSelect: (Any) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        tabs.forEach { tab ->
            val selected = destination.isTab(tab)
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab.route) },
                icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}

/** A rounded tab bar floating above the content, narrower than the screen. */
@Composable
private fun FloatingTabBar(destination: NavDestination?, onSelect: (Any) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Row(Modifier.height(64.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { tab ->
                    val selected = destination.isTab(tab)
                    NavigationBarItem(
                        selected = selected,
                        onClick = { onSelect(tab.route) },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                }
            }
        }
    }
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
                FilledIconButton(onClick = onPlay) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play episode ${show.nextEpisode}") }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Hide", modifier = Modifier.size(18.dp))
                }
            }
            show.progress?.let { WatchProgress(it.fraction) }
        }
    }
}

/** The title row at the top of each tab, with the settings gear and any [actions]. */
@Composable
fun TabHeader(title: String, onOpenSettings: () -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        actions()
        IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
    }
}
