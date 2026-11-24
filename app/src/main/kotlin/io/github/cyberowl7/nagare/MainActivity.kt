package io.github.cyberowl7.nagare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.cyberowl7.nagare.core.data.repo.AccountRepository
import io.github.cyberowl7.nagare.ui.AddonsRoute
import io.github.cyberowl7.nagare.ui.NagareNavHost
import io.github.cyberowl7.nagare.ui.theme.NagareTheme
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var accounts: AccountRepository

    private var nav: NavHostController? = null
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var pendingAddonUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        // The streaming notification (with its Stop button) needs this on Android 13+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && savedInstanceState == null &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            NagareTheme {
                val controller = rememberNavController()
                nav = controller
                NagareNavHost(controller)
                pendingAddonUrl?.let {
                    pendingAddonUrl = null
                    controller.navigate(AddonsRoute(it))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        when (data.scheme) {
            "nagare" -> lifecycleScope.launch {
                runCatching { accounts.completeLogin(data.toString()) }
                    .onSuccess { Toast.makeText(this@MainActivity, "Logged in as ${it.name}", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this@MainActivity, "AniList login failed: ${it.message}", Toast.LENGTH_LONG).show() }
            }
            "stremio" -> {
                val url = data.toString()
                nav?.navigate(AddonsRoute(url)) ?: run { pendingAddonUrl = url }
            }
        }
        intent.data = null
    }
}
