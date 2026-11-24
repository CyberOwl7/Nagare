package io.github.cyberowl7.nagare.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.ui.activity.ActivityScreen
import io.github.cyberowl7.nagare.ui.details.DetailsScreen
import io.github.cyberowl7.nagare.ui.discover.BrowseKind
import io.github.cyberowl7.nagare.ui.discover.BrowseScreen
import io.github.cyberowl7.nagare.ui.discover.DiscoverScreen
import io.github.cyberowl7.nagare.ui.library.LibraryScreen
import io.github.cyberowl7.nagare.ui.settings.AddonsScreen
import io.github.cyberowl7.nagare.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable object ActivityRoute
@Serializable object DiscoverRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable data class AddonsRoute(val installUrl: String? = null)

/** A full grid of one Discover row ([kind] is a [BrowseKind] name) or of one [genre]. */
@Serializable data class BrowseRoute(val kind: String, val genre: String? = null)

/** [playEpisode] opens the stream picker for that episode right away (from Activity). */
@Serializable data class DetailsRoute(val id: Int, val playEpisode: Int? = null)

private data class Tab(val route: Any, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(ActivityRoute, "Activity", Icons.Outlined.History, Icons.Filled.History),
    Tab(DiscoverRoute, "Discover", Icons.Outlined.Explore, Icons.Filled.Explore),
    Tab(LibraryRoute, "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
)

private fun NavDestination?.isTab(tab: Tab) = this?.hasRoute(tab.route::class) == true

@Composable
fun NagareNavHost(nav: NavHostController, settings: AppSettings) {
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showTabs = tabs.any { destination.isTab(it) }
    val onTop = settings.tabBarPosition == TabBarPosition.TOP
    val selectTab: (Any) -> Unit = { route ->
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    Scaffold(
        topBar = {
            if (showTabs && onTop) {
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
            if (showTabs && !onTop) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEach { tab ->
                        val selected = destination.isTab(tab)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { selectTab(tab.route) },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        // Tab screens sit between the bars; the show page draws its artwork under the status bar itself.
        val top = if (showTabs) padding.calculateTopPadding() else 0.dp
        NavHost(nav, startDestination = ActivityRoute, modifier = Modifier.padding(top = top, bottom = padding.calculateBottomPadding())) {
            val openDetails: (Int) -> Unit = { nav.navigate(DetailsRoute(it)) }
            val openSettings = { nav.navigate(SettingsRoute) }
            composable<ActivityRoute> {
                ActivityScreen(
                    onOpen = openDetails,
                    onPlay = { id, episode -> nav.navigate(DetailsRoute(id, episode)) },
                    onAddSources = { nav.navigate(AddonsRoute()) },
                    onDiscover = { selectTab(DiscoverRoute) },
                    onOpenSettings = openSettings,
                )
            }
            composable<DiscoverRoute> {
                DiscoverScreen(
                    onOpen = openDetails,
                    onBrowse = { kind, genre -> nav.navigate(BrowseRoute(kind.name, genre)) },
                    onOpenSettings = openSettings,
                )
            }
            composable<LibraryRoute> { LibraryScreen(onOpen = openDetails, onDiscover = { selectTab(DiscoverRoute) }, onOpenSettings = openSettings) }
            composable<BrowseRoute> { BrowseScreen(onOpen = openDetails, onBack = { nav.popBackStack() }) }
            composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }, onOpenAddons = { nav.navigate(AddonsRoute()) }) }
            composable<AddonsRoute> { AddonsScreen(onBack = { nav.popBackStack() }) }
            composable<DetailsRoute> {
                DetailsScreen(
                    onBack = { nav.popBackStack() },
                    onAddSources = { nav.navigate(AddonsRoute()) },
                    onOpen = openDetails,
                    // Switching seasons replaces the page instead of stacking one page per season.
                    onSwitchSeason = { id ->
                        nav.navigate(DetailsRoute(id)) { popUpTo<DetailsRoute> { inclusive = true } }
                    },
                )
            }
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
