package io.github.cyberowl7.nagare

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.testing.WorkManagerTestInitHelper
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.backup.SafetyCopy
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.di.FakeApis
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/**
 * Launches the real app (real Hilt graph, Room, DataStore; AniList and ani.zip from [FakeApis]) with a seeded watch
 * history, walks through every main screen and saves a screenshot of each to build/screenshots.
 */
// DelicateCoilApi: setUnsafe replaces the app's image loader, which is what this test wants. Named in full on purpose:
// importing it makes Android lint's Kotlin analysis of this file crash.
@OptIn(ExperimentalTestApi::class, coil3.annotation.DelicateCoilApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSmokeTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)

    // Before the activity starts: images come from a fake engine (one colour per show), never from Robolectric's
    // native ImageDecoder, which aborts the JVM when Coil decodes on its threads ("Using JNIEnv in the wrong thread").
    @get:Rule(order = 1) val fakeImages = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            WorkManagerTestInitHelper.initializeTestWorkManager(context)
            val engine = FakeImageLoaderEngine.Builder().apply {
                FakeApis.shows.forEach { show ->
                    val color = android.graphics.Color.parseColor(show.color)
                    intercept({ it is String && it.contains("/${show.id}") }, ColorImage(color))
                }
            }.default(ColorImage(androidx.compose.ui.graphics.Color.DarkGray.toArgb())).build()
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
        }

        // The app queued work that waits for the battery, network and so on. Left waiting, it asks about them after
        // Robolectric is gone, and the test that runs next in this JVM fails for it.
        override fun after() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            runBlocking { withTimeoutOrNull(5_000) { WorkManager.getInstance(context).cancelAllWork().await() } }
        }
    }

    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var safetyCopy: SafetyCopy

    private fun show(id: Int): Anime {
        val s = FakeApis.shows.first { it.id == id }
        return Anime(
            id = id,
            title = AnimeTitle(romaji = s.title),
            coverUrl = "https://img.test/cover/$id.jpg",
            bannerUrl = "https://img.test/banner/$id.jpg",
            status = if (s.airing) AiringStatus.RELEASING else AiringStatus.FINISHED,
            episodes = s.episodes,
            nextAiringEpisode = if (s.airing) FakeApis.AIRED + 1 else null,
            nextAiringAtEpochSec = if (s.airing) System.currentTimeMillis() / 1000 + 2 * 86_400 else null,
        )
    }

    /** Behind on an airing show with a half-watched episode, behind on a finished one, one completed, one planned. */
    @Before fun seed() = runBlocking {
        hilt.inject()
        val minutes = 24 * 60_000L
        (1..5).forEach { library.savePlayback(show(1), it, minutes, minutes, null) }
        library.savePlayback(show(1), 6, minutes * 4 / 10, minutes, null)
        (1..10).forEach { library.savePlayback(show(2), it, minutes, minutes, null) }
        (11..12).forEach { library.savePlayback(show(3), it, minutes, minutes, null) }
        library.setStatus(show(3), ListStatus.COMPLETED)
        library.setStatus(show(4), ListStatus.PLANNING)
        safetyCopy.make()
    }

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 15_000) {
        compose.waitUntil(timeoutMs) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Scrolls the page's list until [text] is on screen (lazy lists only compose what's visible). */
    private fun scrollTo(text: String, substring: Boolean = false, timeoutMs: Long = 15_000) {
        compose.waitUntil(timeoutMs) {
            runCatching { compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring)) }.isSuccess
        }
    }

    private fun screenshot(name: String) {
        val dir = System.getProperty("nagare.screenshotDir") ?: return
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // The tab bar shows icons only: its tabs are found by name (content description).
    private fun tab(label: String) = compose.onAllNodes(hasContentDescription(label)).onFirst().performClick()

    /** A header pill entry: its label shows when there's room, else its icon carries the name. */
    private fun pill(label: String) = (hasText(label, substring = true) or hasContentDescription(label, substring = true)) and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `main screens render and navigate`() {
        try {
            walkThroughScreens()
        } catch (e: Throwable) {
            runCatching { screenshot("failure") } // what was on screen, next to the other screenshots
            throw e
        }
    }

    private fun walkThroughScreens() {
        // A first launch has no source: the page about it comes up, and adding a link there makes it ready.
        waitForText("Nothing plays without a source")
        screenshot("00-source-setup")
        compose.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextInput("https://addon.test/manifest.json")
        compose.onAllNodes(hasText("Add")).onFirst().performClick()
        waitForText("Test Addon works and is added", substring = true)
        screenshot("00-source-setup-added")
        compose.onAllNodes(hasText("Start watching")).onFirst().performScrollTo().performClick()

        // Activity: unfinished shows first, with how far behind; then upcoming and history.
        waitForText("Continue watching")
        waitForText("3 episodes behind")
        waitForText("2 episodes behind")
        waitForText("Episode 6 · ", substring = true)
        screenshot("01-activity")

        // The schedule: library shows' next episodes by day, projected weekly.
        scrollTo("Schedule")
        compose.onAllNodes(hasText("Schedule")).onFirst().performClick()
        waitForText("Episode ${FakeApis.AIRED + 1}")
        waitForText("expected", substring = true)
        screenshot("07-schedule")
        compose.onAllNodes(hasContentDescription("Back")).onFirst().performClick()
        waitForText("Continue watching")

        tab("Discover")
        waitForText("For you")
        waitForText("Skyward Garden Season 2") // the trending hero, once AniList's rows are in
        screenshot("02-discover")
        // Rows fit the width by default, stacked: "Trending now" is further down. Back up, the tab bar shows again.
        scrollTo("Trending now")
        scrollTo("For you")

        tab("Library")
        waitForText("3 new")
        screenshot("03-library")
        // A side swipe in the top half (away from the tab bar) moves to the next list, and the header's pill follows.
        compose.onRoot().performTouchInput { swipe(Offset(width * 0.9f, height * 0.3f), Offset(width * 0.1f, height * 0.3f), 300) }
        compose.waitUntil(5_000) {
            compose.onAllNodes(pill("Planning") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(pill("Watching")).onFirst().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(pill("Watching") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }

        // The show page: hero, seasons from the relation chain, episodes with metadata, recommendations.
        compose.onAllNodes(hasText("Skyward Garden")).onFirst().performClick()
        waitForText("Resume episode 6", substring = true)
        waitForText("Season 2", substring = true)
        screenshot("04-show")
        scrollTo("6. Chapter 6") // ani.zip titles and thumbnails, further down the page
        scrollTo("Quiet Orbit") // "More like this", at the bottom
        screenshot("05-show-more")
        // No back arrow on a show page: Back (or pulling it down) closes it.
        back()

        tab("Activity")
        // Activity's second page: History, Nagare's own record (AniList's needs an account).
        compose.onAllNodes(pill("History")).onFirst().performClick()
        waitForText("Log in to AniList to compare", substring = true)
        screenshot("10-history")
        compose.onAllNodes(pill("Now")).onFirst().performClick()
        compose.onAllNodes(hasContentDescription("Settings")).onFirst().performClick()
        waitForText("Look & feel")
        screenshot("06-settings")
        // Each row opens a page of its own; Back returns to the rows.
        settingsPage("Appearance", "Light or dark")
        settingsPage("Notifications", "When a good stream is up", "08-settings-notifications")
        settingsPage("Storage", "Episode cache limit") {
            // Clearing the episodes, downloads included, asks first. Theirs is the page's first "Clear".
            compose.onAllNodes(hasText("Clear")).onFirst().performScrollTo().performClick()
            waitForText("Clear episodes on disk?")
            screenshot("14-clear-episodes")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Clear episodes on disk?")).fetchSemanticsNodes().isEmpty() }
        }
        settingsPage("Backup and history", "You can go back to one too", "11-settings-backup") {
            compose.onNodeWithText("Automatic copies…").performClick()
            waitForText("Go back to a copy")
            waitForText("4 shows, before a list replaced the library")
            screenshot("12-automatic-copies")
            compose.onNodeWithText("Cancel").performClick()
            // Closed before the page is left.
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Go back to a copy")).fetchSemanticsNodes().isEmpty() }
        }
        settingsPage("About", "Licences")

        // AniList: the ways to log in, importing by user name, and setting up a client.
        scrollTo("Connect AniList")
        compose.onAllNodes(hasText("Connect AniList")).onFirst().performClick()
        waitForText("Import without logging in")
        waitForText("Log in with a token instead")
        waitForText("Your AniList client")
        screenshot("09-anilist")
        // Replacing the library asks first.
        compose.onNodeWithText("AniList user name").performTextInput("someone")
        compose.onNodeWithText("Replace my library").performScrollTo().performClick()
        compose.onNodeWithText("Import").performScrollTo().performClick()
        waitForText("It becomes a copy of someone's list", substring = true)
        screenshot("13-replace-library")
        compose.onNodeWithText("Cancel").performClick()
        compose.onAllNodes(hasContentDescription("Back")).onFirst().performClick()
        // Back on Settings, where it was left.
        waitForText("Connect AniList")
    }

    /** Opens Settings' page [title], waits for [setting] on it, does what's to be done [there], and goes back. */
    private fun settingsPage(title: String, setting: String, shot: String? = null, there: () -> Unit = {}) {
        scrollTo(title)
        compose.onAllNodes(hasText(title)).onFirst().performClick()
        waitForText(setting, substring = true)
        shot?.let(::screenshot)
        there()
        compose.onAllNodes(hasContentDescription("Back")).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(setting, substring = true)).fetchSemanticsNodes().isEmpty() }
        waitForText(title)
    }
}
