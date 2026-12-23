package io.github.cyberowl7.nagare

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.testing.WorkManagerTestInitHelper
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.launcher.ShowIntents
import io.github.cyberowl7.nagare.ui.DetailsRoute
import io.github.cyberowl7.nagare.ui.HomeRoute
import io.github.cyberowl7.nagare.ui.SourceSetupRoute
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import javax.inject.Inject

/** What an intent from another app can open: [MainActivity] is exported, so any app can start it with any extras. */
// DelicateCoilApi is named in full on purpose, as in AppSmokeTest.
@OptIn(coil3.annotation.DelicateCoilApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityIntentTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)

    /** As in [AppSmokeTest]: images from a fake engine, and no work left waiting for the next test. */
    @get:Rule(order = 1) val fakes = object : ExternalResource() {
        override fun before() {
            WorkManagerTestInitHelper.initializeTestWorkManager(context)
            val engine = FakeImageLoaderEngine.Builder().default(ColorImage(Color.DarkGray.toArgb())).build()
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
        }

        override fun after() {
            runBlocking { withTimeoutOrNull(5_000) { WorkManager.getInstance(context).cancelAllWork().await() } }
        }
    }

    @get:Rule(order = 2) val compose = createEmptyComposeRule()

    @Inject lateinit var settings: SettingsRepository

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var running: ActivityController<MainActivity>? = null

    @After fun close() {
        running?.pause()?.stop()?.destroy()
        running = null
    }

    /** Opens the app with [intent], up to its first screen. */
    private fun open(intent: Intent): NavHostController {
        close()
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).also { running = it }.setup().get()
        compose.waitUntil(15_000) { activity.nav?.currentDestination != null }
        compose.waitForIdle()
        return activity.nav!!
    }

    private fun NavHostController.shows(): DetailsRoute? =
        currentBackStackEntry?.takeIf { it.destination.hasRoute<DetailsRoute>() }?.toRoute<DetailsRoute>()

    private fun plain() = Intent(Intent.ACTION_MAIN).setClass(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    /** As after an earlier launch, whose "add a source" page was closed. */
    private fun sourceSetupSeen() = runBlocking {
        hilt.inject()
        settings.setSourceSetupSeen()
    }

    @Test
    fun `a first launch opens the source setup, and not again once it was closed`() {
        val nav = open(plain())
        compose.waitUntil(15_000) { nav.currentDestination!!.hasRoute<SourceSetupRoute>() }
        compose.waitForIdle()
        compose.runOnUiThread { running!!.get().onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(15_000) { nav.currentDestination!!.hasRoute<HomeRoute>() }
        compose.waitForIdle()
        hilt.inject()
        compose.waitUntil(15_000) { runBlocking { settings.sourceSetupSeen() } }
        val again = open(plain())
        assertThat(again.currentDestination!!.hasRoute<HomeRoute>()).isTrue()
    }

    @Test
    fun `another app can't open a screen through the navigation library's own extras`() {
        sourceSetupSeen()
        val graph = open(plain()).graph
        val details = graph.first { it.hasRoute<DetailsRoute>() }
        // What NavDeepLinkBuilder puts in an intent: the way to a destination, and its arguments. Followed, this would
        // start playing an episode without the token that takes (ShowIntents). Navigation 2.10 refuses it by itself
        // unless Nagare sent it; MainActivity doesn't leave it there to find.
        val episode = Bundle().apply {
            putInt("id", 1)
            putInt("playEpisode", 3)
            putBoolean("chooseSource", false)
        }
        val nav = open(
            plain().putExtra("android-support-nav:controller:deepLinkIds", intArrayOf(graph.id, details.id))
                .putParcelableArrayListExtra("android-support-nav:controller:deepLinkArgs", arrayListOf(Bundle(), episode)),
        )
        assertThat(nav.shows()).isNull()
        assertThat(nav.currentDestination!!.hasRoute<HomeRoute>()).isTrue()
        assertThat(running!!.get().intent.extras).isNull()
    }

    @Test
    fun `another app can open a show, but not start an episode of it`() {
        val nav = open(plain().putExtra(MainActivity.EXTRA_OPEN_ANIME, 1).putExtra(MainActivity.EXTRA_PLAY_EPISODE, 3))
        compose.waitUntil(15_000) { nav.shows() != null }
        assertThat(nav.shows()).isEqualTo(DetailsRoute(1))
    }

    @Test
    fun `a widget's or notification's intent opens its show`() {
        val nav = open(ShowIntents.open(context, 1, null, ShowIntents.FROM_TODAY))
        compose.waitUntil(15_000) { nav.shows() != null }
        assertThat(nav.shows()).isEqualTo(DetailsRoute(1))
    }
}
