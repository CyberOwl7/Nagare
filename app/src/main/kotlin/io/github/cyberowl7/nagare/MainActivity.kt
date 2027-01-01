package io.github.cyberowl7.nagare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.ui.AddonsRoute
import io.github.cyberowl7.nagare.ui.AppViewModel
import io.github.cyberowl7.nagare.debug.DebugMode
import io.github.cyberowl7.nagare.launcher.ShowIntents
import io.github.cyberowl7.nagare.update.UpdateChecker
import io.github.cyberowl7.nagare.update.UpdateDialog
import io.github.cyberowl7.nagare.update.UpdateInstaller
import io.github.cyberowl7.nagare.debug.shareDebugFile
import io.github.cyberowl7.nagare.ui.CrashReportDialog
import io.github.cyberowl7.nagare.ui.DetailsRoute
import io.github.cyberowl7.nagare.ui.HomeRoute
import io.github.cyberowl7.nagare.ui.NagareNavHost
import io.github.cyberowl7.nagare.ui.RecoveryDialogs
import io.github.cyberowl7.nagare.ui.SourceSetupRoute
import io.github.cyberowl7.nagare.ui.components.AppFormats
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.LocalSpoilerBlur
import io.github.cyberowl7.nagare.ui.components.ProvideUiSize
import io.github.cyberowl7.nagare.ui.theme.NagareTheme
import io.github.cyberowl7.nagare.ui.theme.isAppInDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var accounts: AccountRepository

    @Inject lateinit var debugMode: DebugMode
    @Inject lateinit var updates: UpdateChecker
    @Inject lateinit var updateInstaller: UpdateInstaller

    @Inject lateinit var autoBackups: AutoBackups

    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    @VisibleForTesting
    internal var nav: NavHostController? = null
        private set
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // Routes from the launch intent, opened once the navigation graph exists.
    private var pendingAddonUrl by mutableStateOf<String?>(null)
    private var pendingDetails by mutableStateOf<DetailsRoute?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Read here, and by nothing else: this activity is exported, so the intent can be any app's, and the navigation
        // library looks in it for a screen to open. It only trusts Nagare's own (since 2.10); this doesn't rely on that.
        val launch = intent
        intent = Intent(launch).apply {
            data = null
            clipData = null
            replaceExtras(null as Bundle?)
        }
        installSplashScreen()
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // Only a fresh launch: after process death, or reopened from Recents, Android hands over the original intent
        // again, which would replay a notification's "play", a login redirect or an addon link.
        if (savedInstanceState == null && launch.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            handleIntent(launch)
        }
        // A new release on GitHub, at most twice a day; shown over whatever screen is up.
        if (savedInstanceState == null) appScope.launch {
            withContext(Dispatchers.IO) { updateInstaller.cleanUp() }
            updates.checkIfDue()
        }
        // The streaming notification (with its Stop button) needs this on Android 13+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && savedInstanceState == null &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val app: AppViewModel = hiltViewModel()
            // Until settings load, draw the default (dark) theme so the first frame doesn't flash.
            val settings by app.settings.collectAsStateWithLifecycle()
            val continueShow by app.continueShow.collectAsStateWithLifecycle()
            val current = settings ?: AppSettings()
            val context = LocalContext.current
            // Again each time the app comes back: the time zone (travel) or the phone's 24-hour switch may have changed.
            var resumes by remember { mutableIntStateOf(0) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
            val formats = remember(current.clockFormat, current.dateStyle, resumes) { AppFormats.from(current, context) }
            val dark = isAppInDarkTheme(current.themeMode)
            LaunchedEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(bars, bars)
            }
            NagareTheme(current) {
                ProvideUiSize(current.uiSize) {
                    CompositionLocalProvider(LocalFormats provides formats, LocalSpoilerBlur provides current.spoilerBlur) {
                        val controller = rememberNavController()
                        nav = controller
                        NagareNavHost(controller, current, continueShow)
                        val update by updates.offer.collectAsStateWithLifecycle()
                        update?.let { UpdateDialog(it, updateInstaller, onDismiss = updates::dismiss) }
                        RecoveryDialogs(autoBackups)
                        var crash by remember { mutableStateOf<String?>(null) }
                        LaunchedEffect(Unit) { crash = withContext(Dispatchers.IO) { CrashLog.pending(context) } }
                        crash?.let { report ->
                            CrashReportDialog(
                                report,
                                onDismiss = {
                                    crash = null
                                    lifecycleScope.launch(Dispatchers.IO) { CrashLog.dismiss(context) }
                                },
                                // With a debug log, Share sends all of it, with this report as the message.
                                onShare = if (current.debugMode) {
                                    { lifecycleScope.launch { shareDebugFile(context, withContext(Dispatchers.IO) { debugMode.export() }, report) } }
                                } else null,
                            )
                        }
                        // Not during this composition: the NavHost sits in the Scaffold's content, composed later,
                        // and navigating before it set the graph crashes.
                        val addonUrl = pendingAddonUrl
                        val details = pendingDetails
                        LaunchedEffect(addonUrl, details) {
                            if (addonUrl == null && details == null) return@LaunchedEffect
                            controller.currentBackStackEntryFlow.first()
                            addonUrl?.let {
                                pendingAddonUrl = null
                                controller.navigate(AddonsRoute(it))
                            }
                            details?.let {
                                pendingDetails = null
                                controller.navigate(it)
                            }
                        }
                        // A first launch: what Nagare needs before anything plays. Not over what a link or a
                        // notification opened; then the next launch shows it.
                        val offerSourceSetup by app.offerSourceSetup.collectAsStateWithLifecycle()
                        LaunchedEffect(offerSourceSetup) {
                            if (!offerSourceSetup) return@LaunchedEffect
                            val entry = controller.currentBackStackEntryFlow.first()
                            if (pendingAddonUrl == null && pendingDetails == null && entry.destination.hasRoute<HomeRoute>()) {
                                controller.navigate(SourceSetupRoute)
                            }
                            app.sourceSetupOffered()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        // From a release notification: open the show, or start the episode.
        val animeId = intent.getIntExtra(EXTRA_OPEN_ANIME, -1)
        if (animeId > 0) {
            // Only Nagare's own widgets, shortcuts and notifications may start an episode: this activity is exported.
            val episode = intent.takeIf { ShowIntents.mayPlay(this, it) }?.getIntExtra(EXTRA_PLAY_EPISODE, -1)?.takeIf { it > 0 }
            val route = DetailsRoute(animeId, episode)
            intent.removeExtra(EXTRA_OPEN_ANIME)
            nav?.navigate(route) ?: run { pendingDetails = route }
        }
        val data = intent.data ?: return
        when (data.scheme) {
            // Not in this activity's scope: turning the phone would stop the login halfway, and its answer works once.
            "nagare" -> appScope.launch(Dispatchers.Main) {
                attempt { accounts.completeExternalLogin(data.toString()) }
                    .onSuccess { Toast.makeText(applicationContext, "Logged in as ${it.name}", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(applicationContext, "AniList login failed: ${it.message}", Toast.LENGTH_LONG).show() }
            }
            "stremio" -> {
                val url = data.toString()
                nav?.navigate(AddonsRoute(url)) ?: run { pendingAddonUrl = url }
            }
        }
        intent.data = null
    }

    companion object {
        const val EXTRA_OPEN_ANIME = "io.github.cyberowl7.nagare.OPEN_ANIME"
        const val EXTRA_PLAY_EPISODE = "io.github.cyberowl7.nagare.PLAY_EPISODE"
    }
}
