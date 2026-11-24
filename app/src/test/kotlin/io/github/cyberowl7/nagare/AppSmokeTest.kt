package io.github.cyberowl7.nagare

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Launches the real app (real Hilt graph, Room, DataStore) and walks through the main screens, saving a
 * screenshot of each to build/screenshots.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSmokeTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)

    // Before the activity starts: images come from a fake engine, never from Robolectric's native ImageDecoder,
    // which aborts the JVM when Coil decodes on its background threads ("Using JNIEnv in the wrong thread").
    @get:Rule(order = 1) val fakeImages = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val engine = FakeImageLoaderEngine.Builder().default(ColorImage(0xFF2A2A35.toInt())).build()
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
        }
    }

    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

    // Screens fill in from Room and DataStore in the background, so wait for their text instead of asserting
    // at once: on a cold, busy JVM (CI) the first frame comes before the data.
    private fun waitForText(text: String, timeoutMs: Long = 15_000) {
        compose.waitUntil(timeoutMs) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun screenshot(name: String) {
        val dir = System.getProperty("nagare.screenshotDir") ?: return
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `main screens render and navigate`() {
        waitForText("Nagare")
        // No addons installed yet: the home screen explains how to add one.
        waitForText("Add a stream source")
        screenshot("01-home")

        compose.onNodeWithText("Search").performClick()
        waitForText("Search anime")
        screenshot("02-search")

        compose.onAllNodesWithText("Library")[0].performClick()
        waitForText("Watching")
        screenshot("03-library")

        compose.onNodeWithText("Settings").performClick()
        waitForText("Log in with AniList")
        screenshot("04-settings")

        waitForText("0 addon(s) installed")
        compose.onNodeWithText("0 addon(s) installed").performClick()
        waitForText("Addon URL")
        screenshot("05-addons")
    }
}
