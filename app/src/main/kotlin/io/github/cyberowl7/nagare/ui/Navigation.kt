package io.github.cyberowl7.nagare.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.model.UnfinishedShow
import io.github.cyberowl7.nagare.ui.activity.ScheduleScreen
import io.github.cyberowl7.nagare.ui.details.DetailsScreen
import io.github.cyberowl7.nagare.ui.discover.BrowseKind
import io.github.cyberowl7.nagare.ui.discover.BrowseScreen
import io.github.cyberowl7.nagare.ui.downloads.DownloadsScreen
import io.github.cyberowl7.nagare.ui.home.CardFrame
import io.github.cyberowl7.nagare.ui.home.HomeActions
import io.github.cyberowl7.nagare.ui.home.HomeScreen
import io.github.cyberowl7.nagare.ui.home.NavMotion
import io.github.cyberowl7.nagare.ui.home.PullToDismiss
import io.github.cyberowl7.nagare.ui.settings.AddonsScreen
import io.github.cyberowl7.nagare.ui.settings.AniListLoginScreen
import io.github.cyberowl7.nagare.ui.settings.AniListScreen
import io.github.cyberowl7.nagare.ui.settings.NetworksScreen
import io.github.cyberowl7.nagare.ui.settings.SettingsLinks
import io.github.cyberowl7.nagare.ui.settings.SettingsPage
import io.github.cyberowl7.nagare.ui.settings.SettingsPageScreen
import io.github.cyberowl7.nagare.ui.settings.SettingsScreen
import io.github.cyberowl7.nagare.ui.settings.SourceSetupScreen
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object SettingsRoute

/** One of Settings' pages ([page] is a [SettingsPage] name), at one of its sections when a search found it. */
@Serializable data class SettingsPageRoute(val page: String, val section: String? = null)
@Serializable object ScheduleRoute
@Serializable data class AddonsRoute(val installUrl: String? = null)

/** What Nagare needs before anything plays, and adding it: on a first launch, and wherever a source is missing. */
@Serializable object SourceSetupRoute
@Serializable object AniListRoute
@Serializable object NetworksRoute
@Serializable object AniListLoginRoute
@Serializable object DownloadsRoute

/** A full grid of one Discover row ([kind] is a [BrowseKind] name) or of one [genre]. */
@Serializable data class BrowseRoute(val kind: String, val genre: String? = null)

/**
 * [playEpisode] starts that episode right away (from Activity, the floating bar or a notification); with
 * [chooseSource] the stream list opens instead (a long press).
 */
@Serializable data class DetailsRoute(val id: Int, val playEpisode: Int? = null, val chooseSource: Boolean = false)

/**
 * Navigates only from a settled screen. The page that's leaving stays on screen, and clickable, during the transition:
 * a second tap would push the page twice (or start an episode twice), and a second Back could empty the back stack.
 */
private fun NavHostController.go(route: Any, builder: NavOptionsBuilder.() -> Unit = {}) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route, builder)
}

/** True if it went back (false while a transition is still running). */
private fun NavHostController.back(): Boolean =
    currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED && popBackStack()

/**
 * The app's screens. The start screen holds the tabs ([HomeScreen]); everything else comes up from the bottom as a
 * card over it ([NavMotion], [Page]) and goes back down on Back, a back gesture, or when pulled down.
 */
@Composable
fun NagareNavHost(nav: NavHostController, settings: AppSettings, continueShow: UnfinishedShow? = null) {
    val motion = NavMotion
    val play: (Int, Int) -> Unit = { id, episode -> nav.go(DetailsRoute(id, episode)) }
    val openDetails: (Int) -> Unit = { nav.go(DetailsRoute(it)) }
    val openSettings = { nav.go(SettingsRoute) }
    val home = remember(nav) {
        HomeActions(
            open = openDetails,
            play = play,
            chooseSource = { id, episode -> nav.go(DetailsRoute(id, episode, chooseSource = true)) },
            browse = { kind, genre -> nav.go(BrowseRoute(kind.name, genre)) },
            openSettings = openSettings,
            openSchedule = { nav.go(ScheduleRoute) },
            addSources = { nav.go(SourceSetupRoute) },
            openAniList = { nav.go(AniListRoute) },
            openDownloads = { nav.go(DownloadsRoute) },
        )
    }
    val settingsLinks = remember(nav) {
        SettingsLinks(
            addons = { nav.go(AddonsRoute()) },
            schedule = { nav.go(ScheduleRoute) },
            aniList = { nav.go(AniListRoute) },
            networks = { nav.go(NetworksRoute) },
            downloads = { nav.go(DownloadsRoute) },
        )
    }
    // A Surface, not just a background: it also sets the text colour for the screens (as the old Scaffold did).
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    NavHost(
        nav,
        startDestination = HomeRoute,
        modifier = Modifier.fillMaxSize(),
        enterTransition = motion.enter,
        exitTransition = motion.exit,
        popEnterTransition = motion.popEnter,
        popExitTransition = motion.popExit,
        // The back gesture has its own pair (by default a shrink and fade into the centre): the same slides.
        predictivePopEnterTransition = motion.predictivePopEnter,
        predictivePopExitTransition = motion.predictivePopExit,
    ) {
        // Not a card: it never moves (pages come up over it), so it shouldn't round or shadow while covered.
        composable<HomeRoute> { HomeScreen(settings, continueShow, home) }
        composable<BrowseRoute> { Page({ nav.back() }) { BrowseScreen(onOpen = openDetails, onBack = { nav.back() }) } }
        composable<ScheduleRoute> { Page({ nav.back() }) { ScheduleScreen(onOpen = openDetails, onBack = { nav.back() }) } }
        composable<SettingsRoute> {
            Page({ nav.back() }) {
                SettingsScreen(
                    onBack = { nav.back() },
                    onOpen = { page, section -> nav.go(SettingsPageRoute(page.name, section)) },
                    links = settingsLinks,
                    initial = settings,
                )
            }
        }
        composable<SettingsPageRoute> { entry ->
            val route = entry.toRoute<SettingsPageRoute>()
            Page({ nav.back() }) {
                SettingsPageScreen(SettingsPage.valueOf(route.page), route.section, onBack = { nav.back() }, links = settingsLinks, initial = settings)
            }
        }
        composable<DownloadsRoute> { Page({ nav.back() }) { DownloadsScreen(onBack = { nav.back() }, onPlay = play) } }
        composable<NetworksRoute> { Page({ nav.back() }) { NetworksScreen(onBack = { nav.back() }) } }
        composable<AddonsRoute> { Page({ nav.back() }) { AddonsScreen(onBack = { nav.back() }) } }
        composable<SourceSetupRoute> {
            Page({ nav.back() }) {
                SourceSetupScreen(onDone = { nav.back() }, onRestoreBackup = { nav.go(SettingsPageRoute(SettingsPage.BACKUP.name)) })
            }
        }
        composable<AniListRoute> { Page({ nav.back() }) { AniListScreen(onBack = { nav.back() }, onOpenLogin = { nav.go(AniListLoginRoute) }) } }
        composable<AniListLoginRoute> { Page({ nav.back() }) { AniListLoginScreen(onDone = { nav.back() }) } }
        composable<DetailsRoute> {
            // No back arrow: pull the page down (or use Back) to go back.
            Page({ nav.back() }) {
                DetailsScreen(
                    onBack = { nav.back() },
                    onAddSources = { nav.go(SourceSetupRoute) },
                    onOpen = openDetails,
                    onGenre = { nav.go(BrowseRoute(BrowseKind.GENRE.name, it)) },
                    // Switching seasons replaces the page instead of stacking one page per season.
                    onSwitchSeason = { id ->
                        nav.go(DetailsRoute(id)) { popUpTo<DetailsRoute> { inclusive = true } }
                    },
                )
            }
        }
    }
    }
}

/** A page as a card from the bottom over the screen it was opened from; pulled down from its top, it goes back. */
@Composable
private fun AnimatedVisibilityScope.Page(onDismiss: () -> Boolean, content: @Composable () -> Unit) {
    CardFrame { PullToDismiss(onDismiss = onDismiss) { content() } }
}
