package io.github.cyberowl7.nagare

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
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Rule
import org.junit.Test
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

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private fun screenshot(name: String) {
        val dir = System.getProperty("nagare.screenshotDir") ?: return
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `main screens render and navigate`() {
        compose.onNodeWithText("Nagare").assertExists()
        // No addons installed yet: the home screen explains how to add one.
        compose.onNodeWithText("Add a stream source").assertExists()
        screenshot("01-home")

        compose.onNodeWithText("Search").performClick()
        compose.onNodeWithText("Search anime").assertExists()
        screenshot("02-search")

        compose.onAllNodesWithText("Library")[0].performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Watching").fetchSemanticsNodes().isNotEmpty() }
        screenshot("03-library")

        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Log in with AniList").assertExists()
        screenshot("04-settings")

        compose.onNodeWithText("0 addon(s) installed").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Addon URL")).fetchSemanticsNodes().isNotEmpty() }
        screenshot("05-addons")
    }
}
