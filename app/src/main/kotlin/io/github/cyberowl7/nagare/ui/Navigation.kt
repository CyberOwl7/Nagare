package io.github.cyberowl7.nagare.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import io.github.cyberowl7.nagare.ui.details.DetailsScreen
import io.github.cyberowl7.nagare.ui.home.HomeScreen
import io.github.cyberowl7.nagare.ui.library.LibraryScreen
import io.github.cyberowl7.nagare.ui.search.SearchScreen
import io.github.cyberowl7.nagare.ui.settings.AddonsScreen
import io.github.cyberowl7.nagare.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object SearchRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable data class AddonsRoute(val installUrl: String? = null)

/** [playEpisode] opens the stream picker for that episode right away (from "continue watching"). */
@Serializable data class DetailsRoute(val id: Int, val playEpisode: Int? = null)

private data class Tab(val route: Any, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(HomeRoute, "Home", Icons.Filled.Home),
    Tab(SearchRoute, "Search", Icons.Filled.Search),
    Tab(LibraryRoute, "Library", Icons.AutoMirrored.Filled.LibraryBooks),
    Tab(SettingsRoute, "Settings", Icons.Filled.Settings),
)

@Composable
fun NagareNavHost(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBar = tabs.any { tab -> destination?.hasRoute(tab.route::class) == true }
    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = destination?.hasRoute(tab.route::class) == true,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = HomeRoute, modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
            val openDetails: (Int, Int?) -> Unit = { id, ep -> nav.navigate(DetailsRoute(id, ep)) }
            composable<HomeRoute> {
                HomeScreen(onOpen = openDetails, onAddSources = { nav.navigate(AddonsRoute()) }, onOpenSettings = { nav.navigate(SettingsRoute) })
            }
            composable<SearchRoute> { SearchScreen(onOpen = { openDetails(it, null) }) }
            composable<LibraryRoute> { LibraryScreen(onOpen = { openDetails(it, null) }) }
            composable<SettingsRoute> { SettingsScreen(onOpenAddons = { nav.navigate(AddonsRoute()) }) }
            composable<AddonsRoute> { AddonsScreen(onBack = { nav.popBackStack() }) }
            composable<DetailsRoute> {
                DetailsScreen(onBack = { nav.popBackStack() }, onAddSources = { nav.navigate(AddonsRoute()) })
            }
        }
    }
}
